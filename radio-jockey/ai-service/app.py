"""
RagMala AI sidecar: generates radio jockey scripts with a local Ollama model and exposes them over a tiny
HTTP API that the Spring Boot app calls. All AI code (prompts, model calls) lives here.

  POST /script  {"song": str, "movie": str}  -> {"script": str, "model": str}
  POST /segment {"kind": "opening"|"closing", "project": str, "description": str} -> {"script": str, "model": str}
  GET  /health

Run:  .venv/bin/uvicorn app:app --host 127.0.0.1 --port 8001
Needs Ollama running with the model pulled:  ollama pull gemma4:12b
"""

import logging
import os

import httpx
from fastapi import FastAPI, HTTPException
from typing import Literal

from pydantic import BaseModel, Field

from prompts import SEGMENT_SYSTEM_PROMPT, SYSTEM_PROMPT, segment_prompt, user_prompt

OLLAMA_URL = os.getenv("OLLAMA_URL", "http://localhost:11434")
OLLAMA_MODEL = os.getenv("OLLAMA_MODEL", "gemma4:12b")
# A 12B model on a small GPU can take minutes for a full script.
OLLAMA_TIMEOUT_SECONDS = float(os.getenv("OLLAMA_TIMEOUT_SECONDS", "300"))
TEMPERATURE = float(os.getenv("OLLAMA_TEMPERATURE", "0.8"))

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
log = logging.getLogger("ragmala")

app = FastAPI(title="RagMala AI service")


class ScriptRequest(BaseModel):
    song: str = Field(min_length=1, max_length=200)
    movie: str = Field(min_length=1, max_length=200)


class SegmentRequest(BaseModel):
    kind: Literal["opening", "closing"]
    project: str = Field(min_length=1, max_length=200)
    description: str = Field(min_length=1, max_length=2000)


class ScriptResponse(BaseModel):
    script: str
    model: str


def ollama_chat(messages: list[dict]) -> str:
    """Sends a chat to Ollama and returns the reply text. Raises HTTPException on failure."""
    log.info("[EXTERNAL] POST %s (model %s)", f"{OLLAMA_URL}/api/chat", OLLAMA_MODEL)
    try:
        res = httpx.post(
            f"{OLLAMA_URL}/api/chat",
            json={
                "model": OLLAMA_MODEL,
                "messages": messages,
                "stream": False,
                "options": {"temperature": TEMPERATURE},
            },
            timeout=OLLAMA_TIMEOUT_SECONDS,
        )
    except httpx.ConnectError as e:
        raise HTTPException(503, f"Ollama is not reachable at {OLLAMA_URL}. Is it running?") from e
    except httpx.TimeoutException as e:
        raise HTTPException(504, f"Ollama did not answer within {OLLAMA_TIMEOUT_SECONDS:.0f}s") from e

    if res.status_code == 404:
        raise HTTPException(503, f"Model '{OLLAMA_MODEL}' is not available. Run: ollama pull {OLLAMA_MODEL}")
    if res.status_code != 200:
        raise HTTPException(502, f"Ollama returned HTTP {res.status_code}: {res.text[:200]}")
    return res.json().get("message", {}).get("content", "")


@app.post("/script", response_model=ScriptResponse)
def create_script(req: ScriptRequest) -> ScriptResponse:
    song, movie = req.song.strip(), req.movie.strip()
    if not song or not movie:
        raise HTTPException(422, "song and movie must not be blank")

    script = ollama_chat([
        {"role": "system", "content": SYSTEM_PROMPT},
        {"role": "user", "content": user_prompt(song, movie)},
    ]).strip()
    if not script:
        raise HTTPException(502, "The model returned an empty script")
    return ScriptResponse(script=script, model=OLLAMA_MODEL)


@app.post("/segment", response_model=ScriptResponse)
def create_segment(req: SegmentRequest) -> ScriptResponse:
    project, description = req.project.strip(), req.description.strip()
    if not project or not description:
        raise HTTPException(422, "project and description must not be blank")

    script = ollama_chat([
        {"role": "system", "content": SEGMENT_SYSTEM_PROMPT},
        {"role": "user", "content": segment_prompt(req.kind, project, description)},
    ]).strip()
    if not script:
        raise HTTPException(502, "The model returned an empty script")
    return ScriptResponse(script=script, model=OLLAMA_MODEL)


@app.get("/health")
def health() -> dict:
    return {"status": "ok", "model": OLLAMA_MODEL}
