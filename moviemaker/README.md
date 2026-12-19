# MovieMaker

Turn actors, their voices and scene scripts into a movie.

Start a story with a unique title and cast funny characters, each with an AI-drawn realistic sprite
and an AI voice. Then describe numbered scenes, choose which sprites appear and how long each runs
(up to 5 minutes), and render them into video with Wan 2.2.

```
React (frontend/) ──> Spring Boot :8080 ──> Postgres   (stories, characters, scenes, file paths)
                            │      └──────> stories/   (sprites, voices, scene videos)
                            └──HTTP──> ai-service :8001 (Python, HuggingFace models on the GPU)
```

| What | HuggingFace model | Speed on RTX 3050 6GB (warm) |
|---|---|---|
| Sprite (512×768 transparent PNG, photorealistic) | [`Realistic Vision 5.1`](https://huggingface.co/SG161222/Realistic_Vision_V5.1_noVAE) + [`sd-vae-ft-mse`](https://huggingface.co/stabilityai/sd-vae-ft-mse), hires-fix pass, background cut out with [rembg](https://github.com/danielgatis/rembg) | ~40 s |
| Voice (24 kHz WAV) | [`suno/bark-small`](https://huggingface.co/suno/bark-small) | ~10 s per short line |
| Scene video (704×384, 24 fps MP4) | [`Wan-AI/Wan2.2-TI2V-5B-Diffusers`](https://huggingface.co/Wan-AI/Wan2.2-TI2V-5B-Diffusers) image-to-video, 4-bit | slow: see below |

The sprite and voice models use about 4.5 GB of VRAM and download ~5 GB into `~/.cache/huggingface` on first use.
Realistic sprites come out better the more you describe: age, build, face, hair and clothes. Style words (photo,
lighting, full body, plain backdrop) are added to every sprite prompt for you.

**Art style.** `ART_STYLE=realistic` (default) draws lifelike characters and backdrops, and the video prompt asks Wan
for live-action film. `ART_STYLE=pixel` brings back the retro look (the [Varo Pixel Art LoRA](https://huggingface.co/VaroDZAKY/Varo_pixel_Art)
on SD 1.5, with the video snapped to a pixel grid). Both are defined in `ai-service/style.py`. Sprites you made earlier keep
their old look until you press new sprite on them; regenerate the whole cast after switching so a scene is consistent.

### Scene videos with Wan 2.2

Wan 2.2's full image-to-video model (I2V-A14B, 126 GB) needs an 80 GB GPU, so this app uses the
smaller **Wan 2.2 TI2V-5B** (34 GB download), which also does image-to-video. To fit a 6 GB laptop GPU it is
quantised to 4-bit and moved between CPU and GPU as it runs, at a reduced 704×384 resolution.

How a scene is rendered:

1. The sprite model paints an empty backdrop of the scene description (the setting, no characters). The
   chosen sprites are placed side by side in front of it, left to right in the order you picked them, each with a soft
   contact shadow. That image is the first frame.
2. Wan animates ~3 s clips from it, prompted with the scene description, each character's name and look, and the art style's hint.
3. Each clip starts from the previous clip's last frame, so a 5-minute scene is a chain of 60 clips.
4. The clips are joined into one MP4 in the story's `scenes/` folder.

**Dialogue.** A scene can have spoken lines (who says what, in order). Before the video starts, each line is
voiced with its speaker's Bark preset, one sentence at a time, and the lines are joined with short pauses. The
audio is added to the MP4 as an AAC track. A scene with no lines is silent. The dialogue has to fit in the
scene's length, otherwise the render fails straight away instead of after hours of video.

**Expect it to be slow.** On an RTX 3050 6GB each 5 s clip takes tens of minutes, so a 5-minute scene can
take a day or more. Renders run in the background one at a time, and you can close the page or cancel.
Long chained scenes drift over time: characters slowly change and the action loses focus. Several short
scenes look better than one long one.

For quick tests and blocking out scenes, set `VIDEO_ENGINE=preview` (no AI, renders in seconds) when
starting Spring Boot or the AI service. It animates the sprites with a simple bounce and camera drift.

## Run

### 1. Database (once)

```bash
sudo -u postgres createdb moviemaker
```

Flyway creates the tables on startup.

### 2. AI service

```bash
cd ai-service
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt   # once
.venv/bin/uvicorn app:app --host 127.0.0.1 --port 8001
```

### 3. Spring Boot app

```bash
DB_PASSWORD='your-postgres-password' mvn spring-boot:run
```

Open <http://localhost:8080>.

### 4. Frontend (React + Vite, in `frontend/`)

During development, run the Vite dev server for hot reload:

```bash
cd frontend
npm install        # once
npm run dev        # http://localhost:5173 — proxies /api and /media to :8080
```

The dev server listens on all network interfaces, so other machines on your network can open
`http://<this-machine-ip>:5173` (find the IP with `hostname -I`). Their API calls go through the
proxy, so only port 5173 needs to be reachable. Hot reload works for them too.

For a release, `npm run build` compiles the app into `src/main/resources/static/`, so Spring Boot serves it at :8080 and a single jar ships both.
Rebuild after changing the frontend.

```
frontend/src/
  api.js                      REST calls to Spring Boot
  gpuQueue.js                 one AI job at a time (the GPU can only do one)
  route.js                    hash routes: #/ studio, #/stories all stories, #/stories/<id> one story
  App.jsx                     page switching, shared story list, AI status
  components/
    TopMenu.jsx               top bar: Studio, Stories dropdown (every story + "View all stories")
    StoriesPage.jsx           all stories as tiles, with search
    StorySidebar.jsx          create a story (unique-title check) and list stories
    StoryView.jsx             a story, its cast and its scenes
    AddCharacterForm.jsx      name, look, voice and signature line
    CharacterCard.jsx         sprite, new sprite, voice picker, speak/play, remove
    VoiceSelect.jsx
    ScenesPanel.jsx           a story's scenes, refreshed while one is rendering
    SceneForm.jsx             index, description, length (5 s - 5 min), sprites in order
    SceneCard.jsx             render / cancel, progress, video player, edit, delete
```

## Configuration (environment variables)

| Variable | Default |
|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/moviemaker` |
| `DB_USER` / `DB_PASSWORD` | `postgres` / `postgres` |
| `MOVIEMAKER_STORAGE` | the folder the app starts in (project root with `mvn spring-boot:run`) |
| `AI_SERVICE_URL` | `http://localhost:8001` |
| `ART_STYLE` (ai-service) | `realistic` or `pixel`. Sets the defaults of everything below that is marked *per style* |
| `SPRITE_BASE_MODEL`, `SPRITE_LORA`, `SPRITE_VAE` (ai-service) | per style: `SG161222/Realistic_Vision_V5.1_noVAE`, none, `stabilityai/sd-vae-ft-mse` (pixel: SD 1.5, `VaroDZAKY/Varo_pixel_Art`, none) |
| `SPRITE_STEPS`, `SPRITE_GUIDANCE`, `SPRITE_WIDTH`, `SPRITE_HEIGHT` (ai-service) | per style: `30`, `5.5`, `512`, `768` (pixel: `40`, `11.0`, `512`, `512`) |
| `SPRITE_HIRES_SCALE`, `SPRITE_HIRES_STRENGTH`, `SPRITE_CUTOUT` (ai-service) | per style: `1.5`, `0.4`, `1` (pixel: off). Hires-fix pass for sharper detail; transparent background. `SPRITE_HIRES_SCALE=0` is ~2x faster |
| `VOICE_MODEL` (ai-service) | `suno/bark-small` |
| `VIDEO_ENGINE` (Spring Boot or ai-service) | `wan` (real AI video) or `preview` (fast, no AI) |
| `WAN_MODEL`, `WAN_STEPS`, `WAN_GUIDANCE` (ai-service) | `Wan-AI/Wan2.2-TI2V-5B-Diffusers`, `50`, `5.0` |
| `VIDEO_WIDTH`, `VIDEO_HEIGHT`, `VIDEO_FPS`, `CLIP_FRAMES` (ai-service) | `704`, `384`, `24`, `81` (frames must be 4k+1) |
| `VIDEO_PIXEL_GRID`, `VIDEO_UPSCALE` (ai-service) | per style: `0` (pixel: `4`, snap the saved video to hard 4 px blocks, enlarged 2x; `0` = smooth Lanczos upscale instead), `2` |
| `SCENE_BACKGROUND` (ai-service) | `ai` (paint a backdrop of the scene description behind the sprites, ~20 s) or `plain` (flat colour) |
| `ANCHOR_BLEND`, `COLOUR_LOCK`, `VIDEO_SMOOTH` (ai-service) | `0` (chain clips; `1` restarts each from the opening frame), `1` (keep colours from drifting), `0` (frame blending off) |

## Backend packages

```
com.moviemaker
  controller/       StoryController, CharacterController, SceneController, MediaController
  service/          StoryService, CharacterService, SceneService (interfaces)
  service/impl/     StoryServiceImpl, CharacterServiceImpl, SceneServiceImpl
  repository/       StoryRepository, StoryCharacterRepository, SceneRepository
  dto/              Story, StoryCharacter, Scene (JPA entities), SceneStatus,
                    CharacterView, SceneView (API responses)
  ai/               AiClient for the Python sidecar
  storage/          MediaStorage (local drive)
  exception/        exception handler and API exceptions
  config/           typed settings
```

## REST API

| Method | Path | Body |
|---|---|---|
| POST | `/api/stories` | `{title, synopsis?}`. Returns 409 if the title is taken (case-insensitive) |
| GET | `/api/stories` | All stories, newest first, each with `characterCount` |
| GET | `/api/stories/{id}` | One story with its characters |
| POST | `/api/stories/{id}/characters` | `{name, description, voicePreset, voiceSampleText}` |
| POST | `/api/characters/{id}/sprite` | `{seed?, description?}`. Omit the seed to get a new random look. A description replaces the character's look (and is saved) before drawing |
| POST | `/api/characters/{id}/voice` | `{voicePreset?, sampleText?}` |
| DELETE | `/api/characters/{id}` | |
| GET | `/api/voices` | The available Bark speaker presets |
| GET | `/api/stories/{id}/scenes` | The story's scenes in index order, with render status |
| POST | `/api/stories/{id}/scenes` | `{sceneIndex, description, durationSeconds (5-300), characterIds}`. 409 if the index is taken |
| PUT | `/api/scenes/{id}` | Same body. Not allowed while the scene is rendering |
| POST | `/api/scenes/{id}/render` | Queues the render (202). Poll `GET /api/scenes/{id}` for `status` and `progressDone/progressTotal` |
| POST | `/api/scenes/{id}/cancel` | Stops a queued or running render |
| DELETE | `/api/scenes/{id}` | Deletes the scene and its video |
| GET | `/media/characters/{id}/sprite` / `voice` | The generated files |
| GET | `/media/scenes/{id}/video` | The scene's MP4 (supports seeking) |

Voice lines can include Bark cues such as `[laughs]`, `[sighs]`, `[gasps]`, `...` and `♪ sung words ♪`.

## Files on disk

```
<project root>/stories/
  The Pickle Heist/
    sprite/
      Gerald.png
      Captain Crumb.png
    voice/
      Gerald.wav
    scenes/
      01 - Gerald sneaks into the bakery at midnight while Captain.mp4
      02 - Captain Crumb chases Gerald out of the bakery.mp4
```

Scene files start with the zero-padded index, so they sort in order, followed by the start of the description.

Folder and file names are the story title and character name, with characters that filesystems reject
(`/ \ : * ? " < > |`) replaced. The `stories/` folder is git-ignored. Renaming a story or character later
won't move its existing files, because Postgres stores the path each file was saved under.

Postgres stores only paths relative to this root, so you can move the folder by changing `MOVIEMAKER_STORAGE`.

## Next phases

- Dialogue lines per scene, voiced with each character's Bark voice and mixed into the scene video
- Join all scenes in index order into `stories/<Story Title>/movie.mp4`
