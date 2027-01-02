import httpx
import pytest
from fastapi.testclient import TestClient

import app as ai

client = TestClient(ai.app)


def test_script_uses_song_and_movie_in_prompt(monkeypatch):
    seen = {}

    def fake_chat(messages):
        seen["messages"] = messages
        return "  Namaste RagMala!  "

    monkeypatch.setattr(ai, "ollama_chat", fake_chat)

    res = client.post("/script", json={"song": "Tujhko", "movie": "Cocktail 2"})

    assert res.status_code == 200
    assert res.json() == {"script": "Namaste RagMala!", "model": ai.OLLAMA_MODEL}
    assert seen["messages"][0]["role"] == "system"
    assert '"Tujhko"' in seen["messages"][1]["content"]
    assert '"Cocktail 2"' in seen["messages"][1]["content"]


@pytest.mark.parametrize("body", [{"song": "", "movie": "X"}, {"song": "X"}, {"song": "  ", "movie": "X"}])
def test_rejects_missing_or_blank_input(body):
    assert client.post("/script", json=body).status_code == 422


def test_empty_model_reply_is_bad_gateway(monkeypatch):
    monkeypatch.setattr(ai, "ollama_chat", lambda messages: "   ")
    assert client.post("/script", json={"song": "A", "movie": "B"}).status_code == 502


def _ollama_replying(monkeypatch, handler):
    transport = httpx.MockTransport(handler)
    real_post = httpx.post
    monkeypatch.setattr(ai.httpx, "post", lambda url, **kw: httpx.Client(transport=transport).post(url, **kw))
    return real_post


def test_ollama_request_shape_and_reply(monkeypatch):
    def handler(request: httpx.Request):
        body = request.read().decode()
        assert request.url.path == "/api/chat"
        assert '"model":"gemma4:12b"' in body.replace(" ", "")
        assert '"stream":false' in body.replace(" ", "")
        return httpx.Response(200, json={"message": {"role": "assistant", "content": "Hello listeners"}})

    _ollama_replying(monkeypatch, handler)
    assert ai.ollama_chat([{"role": "user", "content": "hi"}]) == "Hello listeners"


def test_missing_model_tells_user_to_pull(monkeypatch):
    _ollama_replying(monkeypatch, lambda r: httpx.Response(404, json={"error": "model not found"}))
    with pytest.raises(ai.HTTPException) as e:
        ai.ollama_chat([])
    assert e.value.status_code == 503 and "ollama pull" in e.value.detail


def test_ollama_down_is_service_unavailable(monkeypatch):
    def refuse(request):
        raise httpx.ConnectError("refused")

    _ollama_replying(monkeypatch, refuse)
    with pytest.raises(ai.HTTPException) as e:
        ai.ollama_chat([])
    assert e.value.status_code == 503


def test_segment_prompt_uses_kind_project_and_description(monkeypatch):
    seen = {}

    def fake_chat(messages):
        seen["messages"] = messages
        return "  Welcome to the show!  "

    monkeypatch.setattr(ai, "ollama_chat", fake_chat)

    res = client.post("/segment", json={"kind": "closing", "project": "New Year 2026", "description": "Party hits"})

    assert res.status_code == 200
    assert res.json() == {"script": "Welcome to the show!", "model": ai.OLLAMA_MODEL}
    assert seen["messages"][0]["content"] == ai.SEGMENT_SYSTEM_PROMPT
    assert "CLOSING" in seen["messages"][1]["content"]
    assert '"New Year 2026"' in seen["messages"][1]["content"]
    assert "Party hits" in seen["messages"][1]["content"]


@pytest.mark.parametrize("body", [
    {"kind": "middle", "project": "X", "description": "Y"},
    {"kind": "opening", "project": "X", "description": "  "},
    {"kind": "opening", "project": "X"},
])
def test_segment_rejects_bad_input(body):
    assert client.post("/segment", json=body).status_code == 422
