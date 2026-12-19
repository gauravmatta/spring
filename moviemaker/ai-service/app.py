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

# Varo Pixel Art LoRA: retro RPG sprite style on top of Stable Diffusion 1.5.
# https://huggingface.co/VaroDZAKY/Varo_pixel_Art
SPRITE_BASE_MODEL = os.getenv("SPRITE_BASE_MODEL", "stable-diffusion-v1-5/stable-diffusion-v1-5")
SPRITE_LORA = os.getenv("SPRITE_LORA", "VaroDZAKY/Varo_pixel_Art")
SPRITE_MODEL = f"{SPRITE_BASE_MODEL} + {SPRITE_LORA}"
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

# "pixelart_style" is the LoRA's trigger word; the rest follows the model card's recommended prompt.
SPRITE_STYLE = (
    "pixelart_style, {prompt}, single funny character, full body, "
    "sharp pixel edges, flat colors, no gradient, plain background"
)
SPRITE_NEGATIVE = (
    "blurry, realistic, 3d, gradient, smooth shading, watermark, text, "
    "multiple characters, cropped"
)
# Scene backdrops use the same model: the setting only, with the characters left out (they are added as sprites).
BACKGROUND_STYLE = (
    "pixelart_style, {prompt}, empty scenery, background only, wide side view game level, "
    "sharp pixel edges, flat colors, no gradient"
)
BACKGROUND_NEGATIVE = (
    "people, person, character, human, face, body, animal, text, watermark, blurry, realistic, 3d, "
    "gradient, smooth shading, cropped"
)
# The card suggests 100 steps; 40 looks nearly identical and is ~2.5x faster on a laptop GPU.
SPRITE_STEPS = int(os.getenv("SPRITE_STEPS", "40"))
SPRITE_GUIDANCE = float(os.getenv("SPRITE_GUIDANCE", "11.0"))

app = FastAPI(title="MovieMaker AI")
_gpu_lock = threading.Lock()  # one generation at a time on a 6 GB card
_sprite_pipe = None
_voice = None  # (processor, model)


def _park_image_models():
    """
    Moves the sprite and voice models out of GPU memory so a video render has the whole card.
    They stay in system RAM and come back on the next sprite or voice request.
    """
    if _sprite_pipe is not None and _sprite_pipe.unet.device.type == "cuda":
        _sprite_pipe.to("cpu")
    if _voice is not None and _voice[1].device.type == "cuda":
        _voice[1].to("cpu")
    if DEVICE == "cuda":
        torch.cuda.empty_cache()


def _wake_image_models():
    """Moves the sprite and voice models back onto the GPU, if they were parked for a video render."""
    if _sprite_pipe is not None and _sprite_pipe.unet.device.type != DEVICE:
        _sprite_pipe.to(DEVICE)
    if _voice is not None and _voice[1].device.type != DEVICE:
        _voice[1].to(DEVICE)


def _synthesize(text: str, voice_preset: str):
    """Speaks one piece of text. The caller must hold the GPU lock."""
    processor, model = _load_voice()
    _wake_image_models()
    inputs = processor(text, voice_preset=voice_preset, return_tensors="pt").to(DEVICE)
    with torch.inference_mode():
        audio = model.generate(**inputs, do_sample=True)
    return audio.cpu().float().numpy().squeeze(), model.generation_config.sample_rate


def _paint_background(prompt: str, seed: int, width: int, height: int):
    """Paints an empty pixel-art backdrop of the scene's setting. The caller must hold the GPU lock."""
    pipe = _load_sprite_pipe()
    _wake_image_models()
    generator = torch.Generator(device=DEVICE).manual_seed(seed)
    with torch.inference_mode():
        return pipe(
            prompt=BACKGROUND_STYLE.format(prompt=prompt),
            negative_prompt=BACKGROUND_NEGATIVE,
            num_inference_steps=SPRITE_STEPS,
            guidance_scale=SPRITE_GUIDANCE,
            width=width,
            height=height,
            generator=generator,
        ).images[0]


_scenes = video.SceneQueue(_gpu_lock, release_gpu=_park_image_models, synthesize=_synthesize,
                           paint_background=_paint_background)


def _load_sprite_pipe():
    global _sprite_pipe
    if _sprite_pipe is None:
        from diffusers import StableDiffusionPipeline

        pipe = StableDiffusionPipeline.from_pretrained(
            SPRITE_BASE_MODEL,
            torch_dtype=DTYPE,
            variant="fp16" if DTYPE == torch.float16 else None,
            safety_checker=None,
            requires_safety_checker=False,
        )
        _attach_lora(pipe)
        _sprite_pipe = pipe.to(DEVICE)
    return _sprite_pipe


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
        pipe = _load_sprite_pipe()
        _wake_image_models()
        generator = torch.Generator(device=DEVICE).manual_seed(req.seed)
        with torch.inference_mode():
            image = pipe(
                prompt=SPRITE_STYLE.format(prompt=req.prompt),
                negative_prompt=SPRITE_NEGATIVE,
                num_inference_steps=SPRITE_STEPS,
                guidance_scale=SPRITE_GUIDANCE,
                width=512,
                height=512,
                generator=generator,
            ).images[0]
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
