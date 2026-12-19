"""
MovieMaker AI sidecar: wraps HuggingFace models behind a tiny HTTP API that the
Spring Boot app calls. Models are loaded lazily on first use and cached.

  POST /sprite  {"prompt": str, "seed": int}             -> image/png
  POST /voice   {"text": str, "voice_preset": str}       -> audio/wav
  GET  /voices                                           -> list of Bark presets
  POST /scenes  {prompt, duration_seconds, sprite_paths, out_path, engine?, seed?} -> render job
  GET  /scenes/{job_id}                                  -> job progress
  POST /scenes/{job_id}/cancel
  GET  /health

Run:  .venv/bin/uvicorn app:app --host 127.0.0.1 --port 8001
"""

import ctypes
import gc
import io
import os
import threading
import wave

# Must be set before torch touches the GPU. Wan 2.2 peaks at ~5.3 of the 5.67 GiB on a 6 GB card, and
# without this the allocator fragments and fails a 28 MB allocation with 170+ MB reserved but unusable.
os.environ.setdefault("PYTORCH_CUDA_ALLOC_CONF", "expandable_segments:True")

import numpy as np
import torch
from fastapi import FastAPI, HTTPException
from fastapi.responses import Response
from pydantic import BaseModel, Field

import video
from PIL import Image
from style import ART_STYLE, STYLE

# The sprite model, per ART_STYLE (see style.py): Realistic Vision 5.1 by default, or the Varo Pixel Art LoRA on SD 1.5.
SPRITE_BASE_MODEL = os.getenv("SPRITE_BASE_MODEL", STYLE.base_model)
SPRITE_LORA = os.getenv("SPRITE_LORA", STYLE.lora)
SPRITE_VAE = os.getenv("SPRITE_VAE", STYLE.vae)
SPRITE_MODEL = " + ".join(m for m in (SPRITE_BASE_MODEL, SPRITE_LORA, SPRITE_VAE) if m)
VOICE_MODEL = os.getenv("VOICE_MODEL", "suno/bark-small")
DEVICE = "cuda" if torch.cuda.is_available() else "cpu"
DTYPE = torch.float16 if DEVICE == "cuda" else torch.float32

# Bark ships 10 English speaker presets; descriptions are approximate.
VOICE_PRESETS = [
    {"id": "v2/en_speaker_0", "label": "Male, calm narrator"},
    {"id": "v2/en_speaker_1", "label": "Male, upbeat"},
    {"id": "v2/en_speaker_2", "label": "Male, warm"},
    {"id": "v2/en_speaker_3", "label": "Male, energetic"},
    {"id": "v2/en_speaker_4", "label": "Female, bright"},
    {"id": "v2/en_speaker_5", "label": "Male, gravelly"},
    {"id": "v2/en_speaker_6", "label": "Male, deep"},
    {"id": "v2/en_speaker_7", "label": "Male, quirky"},
    {"id": "v2/en_speaker_8", "label": "Male, dramatic"},
    {"id": "v2/en_speaker_9", "label": "Female, soft"},
]
VOICE_IDS = {v["id"] for v in VOICE_PRESETS}

SPRITE_STEPS = int(os.getenv("SPRITE_STEPS", str(STYLE.steps)))
SPRITE_GUIDANCE = float(os.getenv("SPRITE_GUIDANCE", str(STYLE.guidance)))
SPRITE_WIDTH = int(os.getenv("SPRITE_WIDTH", str(STYLE.width)))
SPRITE_HEIGHT = int(os.getenv("SPRITE_HEIGHT", str(STYLE.height)))
# Hires fix: the first picture is enlarged by this factor and redrawn at low strength, which sharpens faces, eyes, hands
# and fabric that SD 1.5 leaves mushy at its native size. <= 1 turns it off.
SPRITE_HIRES_SCALE = float(os.getenv("SPRITE_HIRES_SCALE", str(STYLE.hires_scale)))
SPRITE_HIRES_STRENGTH = float(os.getenv("SPRITE_HIRES_STRENGTH", str(STYLE.hires_strength)))
# Cut the character out of its background (rembg), so the sprite is a transparent PNG with clean, soft edges.
SPRITE_CUTOUT = os.getenv("SPRITE_CUTOUT", "1" if STYLE.cutout else "0") != "0"
CUTOUT_MODEL = os.getenv("CUTOUT_MODEL", "isnet-general-use")

app = FastAPI(title="MovieMaker AI")
_gpu_lock = threading.Lock()  # one generation at a time on a 6 GB card
_sprite_pipe = None
_hires_pipe = None  # img2img pipeline sharing the sprite pipeline's weights
_cutout_session = None
_voice = None  # (processor, model)


def _unload_image_models():
    """
    Drops the sprite, cut-out and voice models before a video clip, so Wan has the whole GPU and as much system RAM as
    possible. Wan keeps ~15 GB in RAM (its 10.6 GB text encoder plus the offloaded transformer and VAE). Parking these
    models in RAM instead added ~3 GB on top, and on a 23 GB laptop with no swap the kernel then killed the service in
    the middle of a render. They load again from the disk cache on the next sprite or voice request (~15 s).
    """
    global _sprite_pipe, _hires_pipe, _cutout_session, _voice
    if _sprite_pipe is None and _hires_pipe is None and _cutout_session is None and _voice is None:
        return
    _sprite_pipe = _hires_pipe = _cutout_session = _voice = None
    _free_memory()


def _wake_image_models():
    """Moves the sprite and voice models back onto the GPU, if they were parked for a video render."""
    if _sprite_pipe is not None and _sprite_pipe.unet.device.type != DEVICE:
        _sprite_pipe.to(DEVICE)
    if _voice is not None and _voice[1].device.type != DEVICE:
        _voice[1].to(DEVICE)


def _free_memory():
    """Drops unreferenced tensors, returns cached GPU blocks to the driver and freed heap pages to the OS."""
    gc.collect()
    if DEVICE == "cuda":
        torch.cuda.empty_cache()
    try:  # glibc keeps freed memory for reuse; without this the process's RAM only ever grows
        ctypes.CDLL("libc.so.6").malloc_trim(0)
    except (OSError, AttributeError):
        pass


def _rss_mb() -> int | None:
    """This process's resident system RAM, in MB."""
    try:
        with open("/proc/self/status") as f:
            return next(int(line.split()[1]) // 1024 for line in f if line.startswith("VmRSS"))
    except (OSError, StopIteration):
        return None


def _wake_sprite_model_only():
    """
    Puts the sprite model on the GPU and the voice model in system RAM. A sprite never needs the voice model, and the
    hires pass needs the room: Bark's weights and SD's together left too little for a 768x1152 redraw on a 6 GB card.
    """
    if _voice is not None and _voice[1].device.type == "cuda":
        _voice[1].to("cpu")
    _free_memory()
    if _sprite_pipe is not None and _sprite_pipe.unet.device.type != DEVICE:
        _sprite_pipe.to(DEVICE)


def _synthesize(text: str, voice_preset: str):
    """Speaks one piece of text. The caller must hold the GPU lock."""
    processor, model = _load_voice()
    _wake_image_models()
    inputs = processor(text, voice_preset=voice_preset, return_tensors="pt").to(DEVICE)
    with torch.inference_mode():
        audio = model.generate(**inputs, do_sample=True)
    return audio.cpu().float().numpy().squeeze(), model.generation_config.sample_rate


def _draw(prompt: str, negative: str, seed: int, width: int, height: int) -> Image.Image:
    """
    Draws one picture with the sprite model, then (if SPRITE_HIRES_SCALE > 1) redraws it larger at low strength for
    detail. The caller must hold the GPU lock.
    """
    pipe = _load_sprite_pipe()
    try:
        return _draw_once(pipe, prompt, negative, seed, width, height)
    except torch.OutOfMemoryError:
        # Something else (a parked model coming back, a fragmented cache) held the room: clear up and try once more
        _free_memory()
        return _draw_once(pipe, prompt, negative, seed, width, height)
    finally:
        _free_memory()


def _draw_once(pipe, prompt: str, negative: str, seed: int, width: int, height: int) -> Image.Image:
    _wake_sprite_model_only()
    generator = torch.Generator(device=DEVICE).manual_seed(seed)
    with torch.inference_mode():
        image = pipe(
            prompt=prompt,
            negative_prompt=negative,
            num_inference_steps=SPRITE_STEPS,
            guidance_scale=SPRITE_GUIDANCE,
            width=width,
            height=height,
            generator=generator,
        ).images[0]
        if SPRITE_HIRES_SCALE > 1:
            size = tuple(int(v * SPRITE_HIRES_SCALE) // 8 * 8 for v in image.size)
            image = _hires()(
                prompt=prompt,
                negative_prompt=negative,
                image=image.resize(size, Image.LANCZOS),
                strength=SPRITE_HIRES_STRENGTH,
                num_inference_steps=SPRITE_STEPS,
                guidance_scale=SPRITE_GUIDANCE,
                generator=generator,
            ).images[0]
    return image


def _paint_background(prompt: str, seed: int, width: int, height: int):
    """Paints an empty backdrop of the scene's setting, in the art style. The caller must hold the GPU lock."""
    image = _draw(STYLE.background_prompt.format(prompt=prompt), STYLE.background_negative, seed, width, height)
    return image.resize((width, height), Image.LANCZOS)


def _cut_out(image: Image.Image) -> Image.Image:
    """Returns the character as RGBA with everything around it transparent. Runs on the CPU, so it needs no GPU lock."""
    global _cutout_session
    from rembg import new_session, remove

    if _cutout_session is None:
        _cutout_session = new_session(CUTOUT_MODEL, providers=["CPUExecutionProvider"])
    return remove(image, session=_cutout_session, post_process_mask=True)


_scenes = video.SceneQueue(_gpu_lock, release_gpu=_unload_image_models, synthesize=_synthesize,
                           paint_background=_paint_background)


def _load_sprite_pipe():
    global _sprite_pipe
    if _sprite_pipe is None:
        from diffusers import AutoencoderKL, DPMSolverMultistepScheduler, StableDiffusionPipeline

        extra = {}
        if SPRITE_VAE:
            extra["vae"] = AutoencoderKL.from_pretrained(SPRITE_VAE, torch_dtype=DTYPE)
        kwargs = dict(torch_dtype=DTYPE, safety_checker=None, requires_safety_checker=False, **extra)
        try:  # half-precision weights are a smaller download, but not every model publishes them
            pipe = StableDiffusionPipeline.from_pretrained(
                SPRITE_BASE_MODEL, variant="fp16" if DTYPE == torch.float16 else None, **kwargs)
        except (OSError, ValueError):
            pipe = StableDiffusionPipeline.from_pretrained(SPRITE_BASE_MODEL, **kwargs)
        if STYLE.scheduler == "dpmpp_karras":
            pipe.scheduler = DPMSolverMultistepScheduler.from_config(
                pipe.scheduler.config, algorithm_type="dpmsolver++", use_karras_sigmas=True)
        if SPRITE_LORA:
            _attach_lora(pipe)
        # The hires pass decodes up to 768x1152; decoding in tiles keeps that inside a 6 GB card
        pipe.vae.enable_tiling()
        _sprite_pipe = pipe.to(DEVICE)
    return _sprite_pipe


def _hires():
    global _hires_pipe
    if _hires_pipe is None:
        from diffusers import StableDiffusionImg2ImgPipeline

        # from_pipe shares the weights, and casts them in place to its dtype, which defaults to float32. Without
        # passing ours, the first hires pass doubles the sprite model's GPU memory and the next request runs out.
        _hires_pipe = StableDiffusionImg2ImgPipeline.from_pipe(_load_sprite_pipe(), torch_dtype=DTYPE)
    return _hires_pipe


def _attach_lora(pipe):
    """
    The Varo LoRA is a raw PEFT adapter for the UNet (keys "base_model.model.*"). diffusers'
    load_lora_weights() can't map that layout and silently loads nothing, so use PEFT directly
    as the model card does, then merge it into the weights so inference has no adapter overhead.
    """
    from peft import PeftModel

    peft_unet = PeftModel.from_pretrained(pipe.unet, SPRITE_LORA)
    applied = sum(1 for n, _ in peft_unet.named_parameters() if "lora_" in n)
    if applied == 0:
        raise RuntimeError(f"LoRA {SPRITE_LORA} matched no UNet layers")
    pipe.unet = peft_unet.merge_and_unload()
    pipe.unet.eval()
    print(f"Merged LoRA {SPRITE_LORA} into UNet ({applied} LoRA tensors)")


def _load_voice():
    global _voice
    if _voice is None:
        from transformers import AutoProcessor, BarkModel

        processor = AutoProcessor.from_pretrained(VOICE_MODEL)
        model = BarkModel.from_pretrained(VOICE_MODEL, torch_dtype=DTYPE).to(DEVICE)
        _voice = (processor, model)
    return _voice


class SpriteRequest(BaseModel):
    prompt: str = Field(min_length=1, max_length=1000)
    seed: int = 0


class VoiceRequest(BaseModel):
    text: str = Field(min_length=1, max_length=500)
    voice_preset: str = "v2/en_speaker_7"


@app.get("/health")
def health():
    return {
        "status": "ok",
        "device": DEVICE,
        "gpu": torch.cuda.get_device_name(0) if DEVICE == "cuda" else None,
        "art_style": ART_STYLE,
        "gpu_allocated_mb": round(torch.cuda.memory_allocated() / 2**20) if DEVICE == "cuda" else None,
        "gpu_reserved_mb": round(torch.cuda.memory_reserved() / 2**20) if DEVICE == "cuda" else None,
        "ram_mb": _rss_mb(),
        "sprite_model": SPRITE_MODEL,
        "voice_model": VOICE_MODEL,
        "sprite_loaded": _sprite_pipe is not None,
        "voice_loaded": _voice is not None,
        "video_engine": video.VIDEO_ENGINE,
        "video_model": video.RENDERERS[video.VIDEO_ENGINE].model,
        "video_clip_seconds": video.CLIP_SECONDS,
    }


@app.get("/voices")
def voices():
    return VOICE_PRESETS


@app.post("/sprite")
def sprite(req: SpriteRequest):
    with _gpu_lock:
        image = _draw(STYLE.sprite_prompt.format(prompt=req.prompt), STYLE.sprite_negative, req.seed,
                      SPRITE_WIDTH, SPRITE_HEIGHT)
    if SPRITE_CUTOUT:
        image = _cut_out(image)
    buf = io.BytesIO()
    image.save(buf, format="PNG")
    return Response(content=buf.getvalue(), media_type="image/png")


@app.post("/voice")
def voice(req: VoiceRequest):
    if req.voice_preset not in VOICE_IDS:
        raise HTTPException(400, f"Unknown voice preset {req.voice_preset!r}")
    with _gpu_lock:
        samples, rate = _synthesize(req.text, req.voice_preset)
    return Response(content=_to_wav(samples, rate), media_type="audio/wav")


class DialogueLine(BaseModel):
    voice_preset: str
    text: str = Field(min_length=1, max_length=500)


class SceneRequest(BaseModel):
    prompt: str = Field(min_length=1, max_length=4000)
    duration_seconds: int = Field(ge=5, le=300)
    sprite_paths: list[str] = Field(min_length=1, max_length=8)
    out_path: str = Field(min_length=1)
    engine: str | None = None
    seed: int = 0
    dialogue: list[DialogueLine] = Field(default_factory=list, max_length=30)
    background_prompt: str | None = Field(default=None, max_length=4000)  # the setting to paint behind the sprites


@app.post("/scenes", status_code=202)
def submit_scene(req: SceneRequest):
    engine = req.engine or video.VIDEO_ENGINE
    if engine not in video.RENDERERS:
        raise HTTPException(400, f"Unknown video engine {engine!r}")
    missing = [p for p in req.sprite_paths if not os.path.isfile(p)]
    if missing:
        raise HTTPException(400, f"Sprite file not found: {missing[0]}")
    if not os.path.isabs(req.out_path) or not req.out_path.endswith(".mp4"):
        raise HTTPException(400, "out_path must be an absolute .mp4 path")
    bad = [d.voice_preset for d in req.dialogue if d.voice_preset not in VOICE_IDS]
    if bad:
        raise HTTPException(400, f"Unknown voice preset {bad[0]!r}")
    job = _scenes.submit(req.prompt, req.duration_seconds, req.sprite_paths, req.out_path, engine, req.seed,
                         [d.model_dump() for d in req.dialogue], req.background_prompt)
    return job.view()


@app.get("/scenes/{job_id}")
def scene_status(job_id: str):
    job = _scenes.get(job_id)
    if job is None:
        raise HTTPException(404, "Unknown render job (the AI service may have restarted)")
    return job.view()


@app.post("/scenes/{job_id}/cancel")
def cancel_scene(job_id: str):
    job = _scenes.cancel(job_id)
    if job is None:
        raise HTTPException(404, "Unknown render job")
    return job.view()


def _to_wav(samples: np.ndarray, rate: int) -> bytes:
    pcm = (np.clip(samples, -1.0, 1.0) * 32767).astype(np.int16)
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(pcm.tobytes())
    return buf.getvalue()
