"""
Scene video generation for MovieMaker.

Wan 2.2 makes ~5 second clips, so a scene of up to 5 minutes is built from a chain of clips: each
clip starts from the last frame of the previous one, which keeps the characters and set continuous.
The finished clips are joined into one MP4.

Two renderers, chosen with VIDEO_ENGINE:
  wan      Wan-AI/Wan2.2-TI2V-5B-Diffusers image-to-video, 4-bit quantised with CPU offload so it fits
           a 6 GB laptop GPU. Real AI video, but slow (tens of minutes per clip on an RTX 3050).
  preview  No AI: animates the sprites with a little bounce and camera drift. Renders in seconds;
           useful for testing the pipeline and for blocking out scenes before a real render.
"""

import ctypes
import gc
import os
import shutil
import subprocess
import re
import tempfile
import threading
import time
import uuid
import wave
from dataclasses import dataclass, field

import numpy as np
import torch
from PIL import Image, ImageDraw, ImageFilter

import imageio_ffmpeg

from style import STYLE

FFMPEG = imageio_ffmpeg.get_ffmpeg_exe()

VIDEO_ENGINE = os.getenv("VIDEO_ENGINE", "wan")
WAN_MODEL = os.getenv("WAN_MODEL", "Wan-AI/Wan2.2-TI2V-5B-Diffusers")
# Wan 2.2 5B is trained at 1280x704 / 24 fps. 704x384 keeps the 16:9-ish shape and is what fits in 6 GB.
VIDEO_WIDTH = int(os.getenv("VIDEO_WIDTH", "704"))
VIDEO_HEIGHT = int(os.getenv("VIDEO_HEIGHT", "384"))
VIDEO_FPS = int(os.getenv("VIDEO_FPS", "24"))
# Saved videos are upscaled by this factor (Lanczos + light sharpen). 1 = off. 2 turns 704x384 into 1408x768.
VIDEO_UPSCALE = float(os.getenv("VIDEO_UPSCALE", "2"))
# What the characters stand in front of. "ai" paints a pixel-art backdrop of the scene's setting with the sprite model
# before the video starts, so Wan animates a real place instead of a flat colour (which it fills with drifting
# smudges). "plain" uses the flat colour of the sprites' own background, as before.
SCENE_BACKGROUND = os.getenv("SCENE_BACKGROUND", "ai")
# Wan's VAE works in 16 px steps, so its output is soft even when the prompt asks for crisp pixel art, and smooth
# upscaling only makes that softer. With a grid size above 0 the saved video is instead averaged down to blocks of this
# many pixels and enlarged with nearest-neighbour, so every pixel is a hard-edged square. Must divide the video size
# (4 and 8 do for the default 704x384). 0 = off, use the smooth Lanczos upscale instead.
# Default per ART_STYLE: 4 for pixel art, 0 for realistic.
VIDEO_PIXEL_GRID = int(os.getenv("VIDEO_PIXEL_GRID", str(STYLE.pixel_grid)))
# Each clip after the first starts from its predecessor's last frame. With ANCHOR_BLEND between 0 and 1 that frame is
# cross-faded with the original opening frame, but any value in between hands Wan a double exposure (two heads, two
# outlines), which it then animates as real and the characters fall apart. So leave it at 0 (chain), or set it to 1
# to restart every clip from the clean opening frame (no decay, but the scene jumps back at each join).
ANCHOR_BLEND = float(os.getenv("ANCHOR_BLEND", "0"))
# When chaining, pull the last frame's overall brightness and tint back to the opening frame's, because chained Wan
# clips slowly wash out or shift colour. 0 = off, 1 = full correction.
COLOUR_LOCK = float(os.getenv("COLOUR_LOCK", "1"))
# Temporal denoise strength for the saved video: calms the frame-to-frame shimmer. 0 = off.
VIDEO_DENOISE = float(os.getenv("VIDEO_DENOISE", "4"))
# Steadies the saved video. Wan adds small camera shakes and drifting zooms even when the prompt says "fixed camera";
# this tracks the whole picture's motion (ffmpeg vidstab, two passes over the joined scene) and cancels the jitter while
# keeping slow, deliberate moves. It zooms in a few percent to hide the moving edges. Value = smoothing window in
# frames (30 = 1.25 s at 24 fps); 0 = off. On a 13 s test scene it cut whole-picture jumps of 8+ px from 27 to 11.
VIDEO_STABILISE = int(os.getenv("VIDEO_STABILISE", "30"))
# Evens out brightness from frame to frame. Each chained clip starts from a colour-corrected frame (COLOUR_LOCK), so the
# picture brightened or darkened in one step at every clip join; Wan also pulses brightness inside clips. This averages
# brightness over this many frames. 0 = off. On the test scene it removed all 8 visible brightness jumps.
VIDEO_DEFLICKER = int(os.getenv("VIDEO_DEFLICKER", "7"))
# Blends each frame with its neighbours in the saved video (triangle weights: 3 frames = 1-2-1, 5 = 1-2-3-2-1). Evens
# out Wan's 4-frame stutter and its frame-to-frame "boiling" of snow and background detail, but leaves a faint copy of
# every moving edge in the frames either side, which smears pixel art. Value = number of frames blended: 0 = off, 3, 5
# or 7. Default per ART_STYLE: 5 for realistic, 0 for pixel. On a 20 s test scene, 3 cut the stutter (spread between
# the 4 frames of Wan's cycle) from 17.7% to 6.5%; on the background alone, 5 cut the boil by a third and 7 by almost half.
VIDEO_SMOOTH = int(os.getenv("VIDEO_SMOOTH", str(STYLE.smooth)))
# Frames per clip must be 4k+1 for Wan's VAE. 81 frames = 3.33 s at 24 fps. Shorter clips mean the chain restarts from
# the (anchor-blended) last frame sooner, before Wan's drift in a long clip breaks the characters apart.
CLIP_FRAMES = int(os.getenv("CLIP_FRAMES", "81"))
WAN_STEPS = int(os.getenv("WAN_STEPS", "50"))
WAN_GUIDANCE = float(os.getenv("WAN_GUIDANCE", "5.0"))
# Wan's UMT5 text encoder takes ~11 GB of system RAM but is only needed to encode a scene's two prompts, which are then
# cached. With this on (default) it is freed once they are encoded and loaded again from disk for the next new prompt,
# so the long denoising part of a render runs with ~11 GB less RAM. 0 = keep it loaded.
WAN_FREE_TEXT_ENCODER = os.getenv("WAN_FREE_TEXT_ENCODER", "1") != "0"

CLIP_SECONDS = (CLIP_FRAMES - 1) / VIDEO_FPS

NEGATIVE = (
    "blurry, low quality, worst quality, JPEG artifacts, compression artifacts, distorted, deformed characters, "
    "extra limbs, fused fingers, poorly drawn, ugly, overexposed, text, subtitles, watermark, "
    "static image, still picture, frozen, jittery, flickering, messy background, "
    "extra people, crowd, duplicate characters, two heads, characters merging, morphing, melting, transformation, "
    "objects appearing out of nowhere, ghosting, double exposure, smeared, camera zoom, camera shake, scene cut, "
    + STYLE.video_negative
)


def styled_prompt(prompt: str) -> str:
    """The Wan prompt with the art style's look described in front, so the video matches the sprites."""
    return f"{STYLE.video_hint} {prompt}"


def clips_for(duration_seconds: int) -> int:
    # Python's round() sends halves to the even number (15 s = 4.5 clips -> 4); frontend/src/sceneTiming.js copies this
    return max(1, round(duration_seconds / CLIP_SECONDS))


SCENE_STEP_SECONDS, SCENE_MAX_SECONDS = 5, 300  # the scene length slider's step and maximum


def _length_that_fits(speech_seconds: float) -> str:
    """The advice for dialogue that runs over: the shortest scene length on the slider whose video is long enough."""
    for d in range(SCENE_STEP_SECONDS, SCENE_MAX_SECONDS + 1, SCENE_STEP_SECONDS):
        if clips_for(d) * CLIP_SECONDS >= speech_seconds:
            return f"at least {d} s long"
    return "longer"


# ---------------------------------------------------------------------------------------------
# Opening frame: the chosen sprites standing side by side, which Wan then brings to life
# ---------------------------------------------------------------------------------------------

def _key_background(sprite: Image.Image) -> Image.Image:
    """
    Returns the sprite as RGBA with its background transparent. A sprite that is already cut out (a realistic one) keeps
    its own soft-edged mask; otherwise the plain background is flood-filled in from the corners.
    """
    if sprite.mode == "RGBA" and sprite.getchannel("A").getextrema()[0] < 255:
        return sprite
    rgb = sprite.convert("RGB")
    marker = (255, 0, 255)
    filled = rgb.copy()
    w, h = filled.size
    for corner in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        if filled.getpixel(corner) != marker:
            ImageDraw.floodfill(filled, corner, marker, thresh=90)
    keep = np.asarray(filled).astype(int)
    alpha = (np.abs(keep - np.array(marker)).sum(axis=2) > 0).astype(np.uint8) * 255
    if alpha.mean() < 255 * 0.03:  # keyed away almost everything: the background wasn't plain, keep the sprite whole
        alpha[:] = 255
    else:
        alpha = _drop_stray_blobs(alpha)
    out = rgb.convert("RGBA")
    out.putalpha(Image.fromarray(alpha))
    return out


STRAY_BLOB_FRACTION = 0.10  # a separate piece smaller than this share of the biggest one is treated as junk


def _drop_stray_blobs(alpha: np.ndarray) -> np.ndarray:
    """
    Clears small detached specks from a sprite's mask. Sprite generation often leaves stray blobs near the edges
    (for example by the feet); Wan reads them as objects and grows them into coloured clutter over the scene.
    Pieces at least STRAY_BLOB_FRACTION the size of the largest piece (a held item, a floating hat) are kept.
    """
    h, w = alpha.shape
    fg = alpha > 0
    label = np.zeros((h, w), dtype=np.int32)
    sizes = [0]  # sizes[n] = pixel count of component n
    for sy, sx in zip(*np.nonzero(fg)):
        if label[sy, sx]:
            continue
        n = len(sizes)
        label[sy, sx] = n
        stack, count = [(sy, sx)], 0
        while stack:
            y, x = stack.pop()
            count += 1
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    ny, nx = y + dy, x + dx
                    if 0 <= ny < h and 0 <= nx < w and fg[ny, nx] and not label[ny, nx]:
                        label[ny, nx] = n
                        stack.append((ny, nx))
        sizes.append(count)
    if len(sizes) <= 2:
        return alpha
    keep = np.array([s >= STRAY_BLOB_FRACTION * max(sizes) for s in sizes])
    keep[0] = False
    return np.where(keep[label], alpha, 0).astype(np.uint8)


def compose_start_frame(sprites: list[Image.Image], width: int, height: int,
                        background: Image.Image | None = None) -> Image.Image:
    """
    Stands the sprites side by side, left to right, on one shared background so Wan sees a single scene.
    The background is the given backdrop picture, or else a flat fill of the sprites' own background colour.
    """
    keyed = [_trim(_key_background(s)) for s in sprites]
    if background is not None:
        frame = background.convert("RGB").resize((width, height), Image.LANCZOS)
    else:
        frame = Image.new("RGB", (width, height), _average_edge_colour(keyed) if keyed else (200, 200, 200))
    if not keyed:
        return frame
    n = len(keyed)
    slot_w = width // n
    floor = height - int(height * 0.04)
    for i, sprite in enumerate(keyed):
        # Fit the sprite in its slot keeping its proportions: realistic ones are tall portraits, pixel ones square
        scale = min(height * 0.85 / sprite.height, slot_w * 0.95 / sprite.width)
        size = (max(1, round(sprite.width * scale)), max(1, round(sprite.height * scale)))
        # Sprites are ~512 px and rarely a whole multiple of the target, so NEAREST when shrinking gives uneven pixel
        # blocks and shimmering edges that Wan then animates. Shrink with a proper filter; NEAREST only to enlarge.
        s = sprite.resize(size, Image.LANCZOS if scale < 1 else Image.NEAREST)
        x = i * slot_w + (slot_w - size[0]) // 2
        y = floor - size[1]
        if STYLE.cutout:
            _drop_shadow(frame, x, floor, size[0])
        frame.paste(s, (x, y), s)
    return frame


def _trim(sprite: Image.Image) -> Image.Image:
    """Crops the transparent margin away, so the feet stand on the floor line and characters of a scene match in size."""
    box = sprite.getchannel("A").point(lambda a: 255 if a > 16 else 0).getbbox()
    return sprite.crop(box) if box else sprite


def _drop_shadow(frame: Image.Image, x: int, floor: int, w: int):
    """A soft contact shadow under a character's feet, so a cut-out figure stands on the ground instead of floating."""
    shadow = Image.new("L", frame.size, 0)
    ImageDraw.Draw(shadow).ellipse((x + w * 0.12, floor - w * 0.05, x + w * 0.88, floor + w * 0.05), fill=110)
    shadow = shadow.filter(ImageFilter.GaussianBlur(max(2, w // 18)))
    frame.paste(Image.new("RGB", frame.size, (0, 0, 0)), (0, 0), shadow)


def _average_edge_colour(images: list[Image.Image]) -> tuple[int, int, int]:
    px = []
    for im in images:
        a = np.asarray(im.convert("RGB").resize((64, 64)))
        px.append(np.concatenate([a[0], a[-1], a[:, 0], a[:, -1]]))
    return tuple(int(c) for c in np.concatenate(px).mean(axis=0))


# ---------------------------------------------------------------------------------------------
# Renderers. Each yields clips as lists of PIL frames.
# ---------------------------------------------------------------------------------------------

def _move_tensors(obj, device):
    """Moves every tensor inside a (possibly nested) output object to the device, in place."""
    if isinstance(obj, torch.Tensor):
        return obj.to(device)
    if isinstance(obj, tuple):
        return tuple(_move_tensors(o, device) for o in obj)
    if isinstance(obj, list):
        return [_move_tensors(o, device) for o in obj]
    if isinstance(obj, dict):
        for k in list(obj.keys()):
            obj[k] = _move_tensors(obj[k], device)
        return obj
    if hasattr(obj, "__dict__"):
        for k, v in list(vars(obj).items()):
            setattr(obj, k, _move_tensors(v, device))
    return obj


def _wrap_on_demand(module, method_names, output_device):
    """
    Makes each named method run with the module on the GPU, then returns the module to system RAM.
    Tensors in the result are moved to output_device, because the next step expects them there
    (encoder latents go to the GPU for the video model; decoded frames go to the CPU for saving).
    """
    gpu = "cuda" if torch.cuda.is_available() else "cpu"
    for name in method_names:
        original = getattr(module, name)

        def wrapped(*args, __original=original, **kwargs):
            module.to(gpu)
            try:
                result = __original(*args, **kwargs)
            finally:
                module.to("cpu")
                torch.cuda.empty_cache()
            return _move_tensors(result, output_device)

        setattr(module, name, wrapped)


class WanRenderer:
    name = "wan"
    model = WAN_MODEL

    def __init__(self):
        self._pipe = None
        self._text_encoder = None
        self._embed_cache: dict[str, torch.Tensor] = {}

    def loaded(self) -> bool:
        return self._pipe is not None

    def _load(self):
        if self._pipe is not None:
            return self._pipe
        from diffusers import AutoencoderKLWan, BitsAndBytesConfig, WanImageToVideoPipeline, WanTransformer3DModel

        # 4-bit NF4 shrinks the 5B transformer from ~10 GB to ~3 GB, so it fits beside activations in 6 GB
        quant = BitsAndBytesConfig(load_in_4bit=True, bnb_4bit_quant_type="nf4",
                                   bnb_4bit_compute_dtype=torch.bfloat16)
        transformer = WanTransformer3DModel.from_pretrained(
            WAN_MODEL, subfolder="transformer", quantization_config=quant, torch_dtype=torch.bfloat16)
        vae = AutoencoderKLWan.from_pretrained(WAN_MODEL, subfolder="vae", torch_dtype=torch.float32)
        pipe = WanImageToVideoPipeline.from_pretrained(
            WAN_MODEL, transformer=transformer, vae=vae, torch_dtype=torch.bfloat16)
        # The UMT5 text encoder is 10.6 GB, bigger than the whole GPU, so it stays on the CPU and is only
        # used to turn the prompt into embeddings once per clip. Detach it from the pipeline so model
        # offloading never tries to move it to the GPU.
        self._text_encoder = pipe.text_encoder.to("cpu").eval()
        pipe.text_encoder = None  # see _encoder(), which reloads it if it was freed
        # Transformer and VAE take turns on the GPU
        pipe.enable_model_cpu_offload()
        pipe.vae.enable_tiling()
        # Model offloading only reacts to forward(), but the pipeline calls vae.encode() and vae.decode(),
        # so the VAE would stay on the GPU beside the transformer. Move it in and out around those calls.
        gpu = "cuda" if torch.cuda.is_available() else "cpu"
        _wrap_on_demand(pipe.vae, ("encode",), gpu)
        _wrap_on_demand(pipe.vae, ("decode",), "cpu")
        self._pipe = pipe
        return pipe

    def _embed(self, text: str) -> torch.Tensor:
        """
        Encodes a prompt on the CPU the same way the pipeline would: cleaned text, 226 tokens, padding
        zeroed. Cached, because every clip of a scene uses the same prompt and CPU encoding takes a while.
        """
        if text in self._embed_cache:
            return self._embed_cache[text]
        from diffusers.pipelines.wan.pipeline_wan_i2v import prompt_clean

        tok = self._pipe.tokenizer(prompt_clean(text), padding="max_length", max_length=226, truncation=True,
                                   add_special_tokens=True, return_attention_mask=True, return_tensors="pt")
        with torch.inference_mode():
            hidden = self._encoder()(tok.input_ids, tok.attention_mask).last_hidden_state
            hidden[:, int(tok.attention_mask.sum()):] = 0  # inside inference_mode: the tensor is read-only outside it
            embeds = hidden.to(torch.bfloat16)
        if len(self._embed_cache) > 16:
            self._embed_cache.clear()
        self._embed_cache[text] = embeds
        return embeds

    def _encoder(self):
        if self._text_encoder is None:
            from transformers import UMT5EncoderModel

            self._text_encoder = UMT5EncoderModel.from_pretrained(
                WAN_MODEL, subfolder="text_encoder", torch_dtype=torch.bfloat16).to("cpu").eval()
        return self._text_encoder

    def _free_encoder(self):
        if WAN_FREE_TEXT_ENCODER and self._text_encoder is not None:
            self._text_encoder = None
            gc.collect()
            try:  # hand the freed pages back to the OS, or the process keeps them
                ctypes.CDLL("libc.so.6").malloc_trim(0)
            except (OSError, AttributeError):
                pass

    def clip(self, start: Image.Image, prompt: str, seed: int, should_stop) -> list[Image.Image]:
        pipe = self._load()
        generator = torch.Generator(device="cpu").manual_seed(seed)

        def on_step(_pipe, step, _t, kwargs):
            if should_stop():
                _pipe._interrupt = True
            return kwargs

        # Encoded on the CPU; the pipeline only casts supplied embeddings, so put them on the GPU here
        gpu = pipe._execution_device
        prompt_embeds = self._embed(styled_prompt(prompt)).to(gpu)
        negative_embeds = self._embed(NEGATIVE).to(gpu)
        self._free_encoder()  # both prompts are cached now; denoising doesn't need it
        with torch.inference_mode():
            out = pipe(
                image=start,
                prompt_embeds=prompt_embeds,
                negative_prompt_embeds=negative_embeds,
                height=VIDEO_HEIGHT,
                width=VIDEO_WIDTH,
                num_frames=CLIP_FRAMES,
                num_inference_steps=WAN_STEPS,
                guidance_scale=WAN_GUIDANCE,
                generator=generator,
                callback_on_step_end=on_step,
                output_type="pil",
            )
        torch.cuda.empty_cache()
        return out.frames[0]


class PreviewRenderer:
    """Animates the opening frame without AI: sprites bob in turn while the camera slowly drifts."""
    name = "preview"
    model = "sprite animation (no AI)"

    def loaded(self) -> bool:
        return True

    def clip(self, start: Image.Image, prompt: str, seed: int, should_stop) -> list[Image.Image]:
        rng = np.random.default_rng(seed)
        start = start.copy()
        # Label only the frame the clip starts from, so chained clips don't stack labels on top of each other
        if not getattr(start, "_labelled", False):
            ImageDraw.Draw(start).text((8, start.height - 14), "preview render", fill=(0, 0, 0))
        w, h = start.size
        drift = rng.uniform(-0.04, 0.04, size=2)
        frames = []
        for f in range(CLIP_FRAMES):
            t = f / (CLIP_FRAMES - 1)
            zoom = 1.0 + 0.06 * np.sin(np.pi * t)
            cw, ch = w / zoom, h / zoom
            cx = w / 2 + drift[0] * w * t
            cy = h / 2 + drift[1] * h * t
            box = (cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2)
            frame = start.crop(tuple(int(v) for v in box)).resize((w, h), Image.NEAREST)
            bob = int(6 * abs(np.sin(2 * np.pi * 2 * t)))
            frame = frame.transform(frame.size, Image.AFFINE, (1, 0, 0, 0, 1, -bob), fillcolor=start.getpixel((0, 0)))
            frames.append(frame)
        for f in frames:
            f._labelled = True
        time.sleep(0.2)  # keep progress visible in the UI
        return frames


RENDERERS = {"wan": WanRenderer, "preview": PreviewRenderer}


# ---------------------------------------------------------------------------------------------
# Job queue: one scene renders at a time; others wait. Progress is polled by Spring Boot.
# ---------------------------------------------------------------------------------------------

@dataclass
class Job:
    id: str
    prompt: str
    duration_seconds: int
    sprite_paths: list[str]
    out_path: str
    engine: str
    seed: int
    dialogue: list = field(default_factory=list)  # [{"voice_preset": str, "text": str}], spoken in order
    background_prompt: str | None = None  # the setting to paint behind the sprites; None = flat colour
    status: str = "QUEUED"  # QUEUED, RENDERING, DONE, FAILED, CANCELLED
    clips_total: int = 0
    clips_done: int = 0
    message: str = "Waiting for the GPU"
    started_at: float | None = None
    ended_at: float | None = None
    cancel: threading.Event = field(default_factory=threading.Event)

    def view(self):
        return {
            "id": self.id, "status": self.status, "clips_done": self.clips_done, "clips_total": self.clips_total,
            "message": self.message, "engine": self.engine, "out_path": self.out_path,
            "started_at": self.started_at, "ended_at": self.ended_at,
        }


class SceneQueue:
    def __init__(self, gpu_lock: threading.Lock, release_gpu=None, synthesize=None, paint_background=None):
        self._gpu_lock = gpu_lock
        # paint_background(prompt, seed, width, height) -> PIL image; called under the GPU lock
        self._paint_background = paint_background
        # synthesize(text, voice_preset) -> (float samples, sample rate); called under the GPU lock
        self._synthesize = synthesize
        # Called under the GPU lock before each clip: frees GPU memory held by other models (sprite, voice)
        self._release_gpu = release_gpu
        self._jobs: dict[str, Job] = {}
        self._order: list[str] = []
        self._cv = threading.Condition()
        self._renderers: dict[str, object] = {}
        threading.Thread(target=self._worker, name="scene-renderer", daemon=True).start()

    def renderer(self, engine: str):
        if engine not in self._renderers:
            self._renderers[engine] = RENDERERS[engine]()
        return self._renderers[engine]

    def submit(self, prompt, duration_seconds, sprite_paths, out_path, engine, seed, dialogue=None,
               background_prompt=None) -> Job:
        job = Job(id=uuid.uuid4().hex, prompt=prompt, duration_seconds=duration_seconds,
                  sprite_paths=sprite_paths, out_path=out_path, engine=engine, seed=seed,
                  dialogue=dialogue or [], background_prompt=background_prompt,
                  clips_total=clips_for(duration_seconds))
        with self._cv:
            self._jobs[job.id] = job
            self._order.append(job.id)
            self._cv.notify()
        return job

    def get(self, job_id) -> Job | None:
        return self._jobs.get(job_id)

    def cancel(self, job_id) -> Job | None:
        job = self._jobs.get(job_id)
        if job and job.status in ("QUEUED", "RENDERING"):
            job.cancel.set()
            if job.status == "QUEUED":
                job.status, job.message, job.ended_at = "CANCELLED", "Cancelled", time.time()
        return job

    def _worker(self):
        while True:
            with self._cv:
                while not self._order:
                    self._cv.wait()
                job = self._jobs[self._order.pop(0)]
            if job.status != "QUEUED":
                continue
            try:
                self._run(job)
            except Exception as e:  # report the failure to Spring Boot instead of killing the worker
                job.status, job.message, job.ended_at = "FAILED", f"{type(e).__name__}: {e}"[:1500], time.time()
                torch.cuda.empty_cache()

    def _record_dialogue(self, job: Job, workdir: str) -> str | None:
        """Voices every line in order into one WAV. Returns its path, or None if the job was cancelled."""
        if self._synthesize is None:
            raise RuntimeError("This AI service has no voice support")
        video_seconds = job.clips_total * CLIP_SECONDS
        pieces, rate = [], None
        for n, line in enumerate(job.dialogue, 1):
            if job.cancel.is_set():
                job.status, job.message, job.ended_at = "CANCELLED", "Cancelled", time.time()
                return None
            job.message = f"Recording voice line {n} of {len(job.dialogue)}"
            for sentence in split_sentences(line["text"]):
                with self._gpu_lock:
                    samples, rate = self._synthesize(sentence, line["voice_preset"])
                pieces += [samples, np.zeros(int(rate * SENTENCE_GAP), dtype=np.float32)]
            pieces.append(np.zeros(int(rate * LINE_GAP), dtype=np.float32))
        audio = np.concatenate(pieces)
        seconds = len(audio) / rate
        if seconds > video_seconds:
            # One decimal place: whole seconds can print "13 s" for both sides (13.6 vs 13.3) and read as a bug
            raise RuntimeError(
                f"The dialogue takes {seconds:.1f} s to speak but the scene is saved as {job.duration_seconds} s, "
                f"which renders {video_seconds:.1f} s of video. "
                f"Shorten the lines or make the scene {_length_that_fits(seconds)}.")
        path = os.path.join(workdir, "dialogue.wav")
        _write_wav(audio, rate, path)
        return path

    def _run(self, job: Job):
        job.status, job.started_at = "RENDERING", time.time()
        renderer = self.renderer(job.engine)
        sprites = [Image.open(p) for p in job.sprite_paths]
        backdrop = None
        if job.background_prompt and SCENE_BACKGROUND == "ai" and self._paint_background:
            job.message = "Painting the backdrop"
            with self._gpu_lock:
                backdrop = self._paint_background(job.background_prompt, job.seed, VIDEO_WIDTH, VIDEO_HEIGHT)
            if job.cancel.is_set():
                job.status, job.message, job.ended_at = "CANCELLED", "Cancelled", time.time()
                return
        frame = compose_start_frame(sprites, VIDEO_WIDTH, VIDEO_HEIGHT, backdrop)
        anchor = frame
        workdir = tempfile.mkdtemp(prefix="scene-")
        try:
            audio_path = None
            if job.dialogue:
                # Voices are quick next to the video model, so a line that can't fit fails the job up front
                # instead of after hours of rendering.
                job.message = "Recording the voices"
                audio_path = self._record_dialogue(job, workdir)
                if audio_path is None:
                    return  # cancelled
            clip_files = []
            for i in range(job.clips_total):
                if job.cancel.is_set():
                    job.status, job.message, job.ended_at = "CANCELLED", "Cancelled", time.time()
                    return
                job.message = f"Rendering clip {i + 1} of {job.clips_total}"
                if i == 0 and not renderer.loaded():
                    job.message = "Loading the video model (first render can take a few minutes)"
                with self._gpu_lock:
                    if self._release_gpu:
                        self._release_gpu()
                    frames = renderer.clip(frame, job.prompt, job.seed + i, job.cancel.is_set)
                if job.cancel.is_set():
                    job.status, job.message, job.ended_at = "CANCELLED", "Cancelled", time.time()
                    return
                # Drop the first frame of every clip after the first: it repeats the previous clip's last frame
                part = os.path.join(workdir, f"clip{i:03d}.mp4")
                _write_mp4(frames if i == 0 else frames[1:], part)
                clip_files.append(part)
                frame = _next_start(frames[-1], anchor)
                job.clips_done = i + 1
            job.message = "Joining clips"
            _concat(clip_files, job.out_path, audio_path)
            job.status, job.message, job.ended_at = "DONE", None, time.time()
        finally:
            shutil.rmtree(workdir, ignore_errors=True)


def _next_start(last: Image.Image, anchor: Image.Image) -> Image.Image:
    """The frame the next clip starts from: the previous clip's last frame, or the opening frame (see ANCHOR_BLEND)."""
    last = last.convert("RGB")
    if ANCHOR_BLEND >= 1:
        return anchor
    if ANCHOR_BLEND > 0:
        return Image.blend(last, anchor, ANCHOR_BLEND)
    return _match_colours(last, anchor, COLOUR_LOCK) if COLOUR_LOCK > 0 else last


def _match_colours(frame: Image.Image, reference: Image.Image, strength: float) -> Image.Image:
    """
    Moves each colour channel's mean (brightness and tint) to the reference's, and its spread part of the way, so
    colour drift can't build up over chained clips. The spread change is capped: the scene may have gained detail
    since the opening frame, and matching it fully would flatten that.
    """
    f = np.asarray(frame, dtype=np.float32)
    r = np.asarray(reference.convert("RGB"), dtype=np.float32)
    fm, rm = f.mean(axis=(0, 1)), r.mean(axis=(0, 1))
    scale = np.clip(r.std(axis=(0, 1)) / (f.std(axis=(0, 1)) + 1e-3), 0.9, 1.1)
    corrected = (f - fm) * scale + rm
    out = f + strength * (corrected - f)
    return Image.fromarray(np.clip(out + 0.5, 0, 255).astype(np.uint8))


# Pauses so lines don't run together
SENTENCE_GAP = 0.2
LINE_GAP = 0.6


def split_sentences(text: str) -> list[str]:
    """Bark loses the plot after ~13 s of speech, so long lines are voiced a sentence at a time."""
    parts = [p.strip() for p in re.split(r"(?<=[.!?…])\s+", text.strip())]
    return [p for p in parts if p] or [text.strip()]


def _write_wav(samples: np.ndarray, rate: int, path: str):
    pcm = (np.clip(samples, -1.0, 1.0) * 32767).astype(np.int16)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(pcm.tobytes())


def _output_filter(w: int, h: int, transforms: str | None = None) -> list[str]:
    """
    Stabilising (with the motion found by _detect_shake), deflicker, frame smoothing, temporal denoise, then either a
    pixel-grid snap (VIDEO_PIXEL_GRID) or a Lanczos upscale with a light sharpen. Run once over the joined scene, so
    clip joins are smoothed too. Applied only to the saved video, never fed back to Wan.
    """
    chain = []
    if transforms:
        # optzoom=1 zooms just enough that the shifted picture never shows empty borders
        chain.append(f"vidstabtransform=input={transforms}:smoothing={VIDEO_STABILISE}:optzoom=1:interpol=bicubic")
    if VIDEO_DEFLICKER > 1:
        chain.append(f"deflicker=size={VIDEO_DEFLICKER}:mode=pm")
    if VIDEO_SMOOTH > 1:
        n = VIDEO_SMOOTH if VIDEO_SMOOTH % 2 else VIDEO_SMOOTH + 1  # odd, so the blend is centred on the frame
        half = n // 2
        weights = " ".join(str(half + 1 - abs(i - half)) for i in range(n))  # 1 2 3 2 1
        chain.append(f"tmix=frames={n}:weights={weights}")
    if VIDEO_DENOISE > 0:
        chain.append(f"hqdn3d=0:0:{VIDEO_DENOISE}:{VIDEO_DENOISE}")  # temporal only, so pixel edges stay crisp
    if VIDEO_PIXEL_GRID > 1:
        g = VIDEO_PIXEL_GRID
        factor = max(1, round(g * max(VIDEO_UPSCALE, 1)))  # whole number, so every block ends up the same size
        chain += [f"scale={w // g}:{h // g}:flags=area", f"scale={(w // g) * factor}:{(h // g) * factor}:flags=neighbor"]
    elif VIDEO_UPSCALE > 1:
        ow, oh = (int(round(w * VIDEO_UPSCALE / 2)) * 2, int(round(h * VIDEO_UPSCALE / 2)) * 2)  # even sizes for yuv420p
        # accurate_rnd + full_chroma_int avoid the chroma bleed and rounding banding of the default scaler
        chain += [f"scale={ow}:{oh}:flags=lanczos+accurate_rnd+full_chroma_int", "unsharp=5:5:0.8:5:5:0.0"]
    return ["-vf", ",".join(chain)] if chain else []


# Players assume BT.709 for HD video. Convert with that matrix and say so, otherwise ffmpeg converts with BT.601 and
# leaves the file untagged, which shifts every colour a little (greens and reds most).
_COLOUR_TAGS = ["-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv"]
# libx264 only writes the primaries and transfer tags when told directly
_X264_COLOUR = "colorprim=bt709:transfer=bt709:colormatrix=bt709"


def _write_mp4(frames: list[Image.Image], path: str):
    """Saves one clip at native size and near-lossless quality; filtering happens once, when the clips are joined."""
    w, h = frames[0].size
    proc = subprocess.Popen(
        [FFMPEG, "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{w}x{h}",
         "-r", str(VIDEO_FPS), "-i", "-",
         "-vf", "scale=out_color_matrix=bt709:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv444p",
         "-c:v", "libx264", "-preset", "fast", "-crf", "8", *_COLOUR_TAGS, "-x264-params", _X264_COLOUR, path],
        stdin=subprocess.PIPE)
    for f in frames:
        proc.stdin.write(np.asarray(f.convert("RGB"), dtype=np.uint8).tobytes())
    proc.stdin.close()
    if proc.wait() != 0:
        raise RuntimeError("ffmpeg failed to encode a clip")


def _detect_shake(listing: str, workdir: str) -> str | None:
    """
    First vidstab pass: measures the camera motion of the joined scene and writes it to a file for the second pass.
    Returns the file's path, or None if stabilising is off or this ffmpeg build can't do it (the video is then saved
    unsteadied rather than failing a render that took hours).
    """
    if VIDEO_STABILISE <= 0:
        return None
    # The path goes inside a filter argument, where ':' and quotes are special, so keep it free of the story's name
    transforms = os.path.join(workdir, "shake.trf")
    cmd = [FFMPEG, "-y", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", listing,
           "-vf", f"vidstabdetect=shakiness=6:accuracy=15:result={transforms}", "-f", "null", "-"]
    try:
        subprocess.run(cmd, check=True)
    except subprocess.CalledProcessError:
        return None
    return transforms if os.path.isfile(transforms) else None


def _concat(parts: list[str], out_path: str, audio_path: str | None = None):
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    workdir = os.path.dirname(parts[0])
    listing = os.path.join(workdir, "parts.txt")
    tmp = out_path + ".part.mp4"
    with open(listing, "w") as f:
        for p in parts:
            f.write(f"file '{p}'\n")
    transforms = _detect_shake(listing, workdir)
    cmd = [FFMPEG, "-y", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", listing]
    if audio_path:
        cmd += ["-i", audio_path, "-map", "0:v", "-map", "1:a"]
    # Filter the whole scene in one pass so the smoothing reaches across clip joins
    cmd += [*_output_filter(VIDEO_WIDTH, VIDEO_HEIGHT, transforms),
            "-c:v", "libx264", "-preset", "slower", "-profile:v", "high", "-pix_fmt", "yuv420p", "-crf", "14",
            # aq-mode 3 keeps bits in flat and dark areas, where banding and blocking show most
            "-x264-params", f"aq-mode=3:aq-strength=0.9:deblock=-1,-1:ref=5:bframes=5:{_X264_COLOUR}", *_COLOUR_TAGS]
    if audio_path:
        # Encode the voices to AAC and pad them with silence to the video's length
        cmd += ["-c:a", "aac", "-b:a", "128k", "-af", "apad", "-shortest"]
    try:
        subprocess.run(cmd + ["-movflags", "+faststart", tmp], check=True)
        os.replace(tmp, out_path)  # never leave a half-written video at the final path
    finally:
        for p in (listing, tmp):
            if os.path.exists(p):
                os.remove(p)
