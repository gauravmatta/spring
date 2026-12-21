"""
The look of sprites, backdrops and scene videos, chosen with ART_STYLE:

  realistic  Realistic Vision 5.1 (photoreal SD 1.5 fine-tune) with the sharper ft-MSE VAE, a hires-fix second pass
             and the background cut away, so characters look like real people (or real-looking creatures) on film.
  pixel      The Varo Pixel Art LoRA on SD 1.5: retro game sprites, and videos snapped to a hard pixel grid.

Every setting below can still be overridden with its own environment variable.
"""

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class ArtStyle:
    name: str
    base_model: str
    lora: str  # "" = none
    vae: str  # "" = the base model's own VAE
    scheduler: str  # "default" or "dpmpp_karras"
    steps: int
    guidance: float
    width: int
    height: int
    hires_scale: float  # second img2img pass at this scale for sharper faces and detail; <= 1 = off
    hires_strength: float
    cutout: bool  # cut the sprite's background away with rembg and save a transparent PNG
    sprite_prompt: str
    sprite_negative: str
    background_prompt: str
    background_negative: str
    video_hint: str  # put in front of every Wan prompt
    video_negative: str  # added to Wan's negative prompt
    pixel_grid: int  # default VIDEO_PIXEL_GRID
    smooth: int = 0  # default VIDEO_SMOOTH: frames blended to hide Wan's stutter and background boil; 0 = off


# CLIP reads only 77 tokens, so the style words that matter most come before the user's description, which can be long.
REALISTIC = ArtStyle(
    name="realistic",
    base_model="SG161222/Realistic_Vision_V5.1_noVAE",
    lora="",
    # The model card recommends this VAE: the bundled one gives washed-out, artefacty detail
    vae="stabilityai/sd-vae-ft-mse",
    scheduler="dpmpp_karras",  # DPM++ 2M Karras, as the model card suggests
    steps=30,
    guidance=5.5,  # the card suggests 3.5-7; higher burns the colours
    width=512,
    height=768,  # portrait, so a standing figure fits head to toe
    hires_scale=1.5,
    hires_strength=0.4,
    cutout=True,
    sprite_prompt=(
        "RAW photo, full body shot, {prompt}, one character only, standing, entire body in frame from head to feet, "
        "plain grey studio background, photorealistic, soft natural light, sharp focus, highly detailed, 8k uhd, dslr"
    ),
    sprite_negative=(
        "deformed iris, deformed pupils, cartoon, anime, drawing, sketch, painting, cgi, 3d render, pixel art, "
        "cropped, out of frame, close up, cut off feet, multiple people, duplicate, text, watermark, blurry, "
        "worst quality, low quality, jpeg artifacts, bad anatomy, bad proportions, extra limbs, mutated hands, "
        "poorly drawn face, disfigured, long neck"
    ),
    # The scene text names the characters and what they do ("X is sitting by the window"), and the model paints that
    # person into the backdrop, which Wan then animates as an extra actor. So the emptiness comes first, where CLIP
    # weighs it most, and the scene text last, where a long one is cut off first (CLIP reads 77 tokens). The negative
    # prompt does most of the work: CLIP handles "no people" in the positive prompt poorly.
    background_prompt=(
        "RAW photo, empty location, no people, nobody in the scene, unoccupied, wide establishing shot, "
        "photorealistic, natural light, {prompt}"
    ),
    background_negative=(
        "people, person, man, woman, lady, old woman, child, crowd, face, body, sitting, seated, figure, silhouette, "
        "character, animal, cartoon, anime, drawing, painting, cgi, 3d render, pixel art, text, watermark, blurry, "
        "worst quality, low quality, jpeg artifacts"
    ),
    # Wan's 4x time compression turns fast moves into jumps and smeared hands, so ask for natural-paced acting, not
    # fast gestures, and keep a locked-off camera (it otherwise walks the actor up to the lens, which reads as a zoom).
    video_hint=(
        "Cinematic live-action film scene, photorealistic, natural lighting, realistic skin, hair and fabric, "
        "sharp focus, shot on a 35mm camera on a tripod, static locked-off wide shot. The actors perform their "
        "actions clearly, with expressive body language and facial expressions, at a natural human pace; "
        "people stay at the same distance from the camera."
    ),
    video_negative=(
        "cartoon, anime, drawing, painting, pixel art, cgi, plastic skin, cutout, sticker, flat lighting, "
        "frozen pose, motionless, mannequin, statue, "
        "flailing arms, motion blur, handheld camera, dolly in, walking towards the camera, close-up"
    ),
    pixel_grid=0,
    smooth=5,  # smears hard pixel edges, but on photoreal footage it only softens the stutter
)

PIXEL = ArtStyle(
    name="pixel",
    base_model="stable-diffusion-v1-5/stable-diffusion-v1-5",
    lora="VaroDZAKY/Varo_pixel_Art",
    vae="",
    scheduler="default",
    steps=40,  # the card suggests 100; 40 looks nearly identical and is ~2.5x faster on a laptop GPU
    guidance=11.0,
    width=512,
    height=512,
    hires_scale=0,
    hires_strength=0,
    cutout=False,  # the plain background is keyed out when the scene is composed
    # "pixelart_style" is the LoRA's trigger word; the rest follows the model card's recommended prompt
    sprite_prompt=(
        "pixelart_style, {prompt}, single funny character, full body, "
        "sharp pixel edges, flat colors, no gradient, plain background"
    ),
    sprite_negative=(
        "blurry, realistic, 3d, gradient, smooth shading, watermark, text, multiple characters, cropped"
    ),
    background_prompt=(
        "pixelart_style, {prompt}, empty scenery, background only, wide side view game level, "
        "sharp pixel edges, flat colors, no gradient"
    ),
    background_negative=(
        "people, person, character, human, face, body, animal, text, watermark, blurry, realistic, 3d, "
        "gradient, smooth shading, cropped"
    ),
    video_hint="2D retro pixel art game scene with flat colours, crisp square pixels and thick black outlines.",
    video_negative="photorealistic, 3d render, smooth shading",
    pixel_grid=4,
)

STYLES = {s.name: s for s in (REALISTIC, PIXEL)}
ART_STYLE = os.getenv("ART_STYLE", "realistic")
if ART_STYLE not in STYLES:
    raise RuntimeError(f"ART_STYLE must be one of {', '.join(STYLES)}, not {ART_STYLE!r}")
STYLE = STYLES[ART_STYLE]
