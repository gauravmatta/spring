import { useEffect, useRef, useState } from "react";
import { api } from "../api.js";
import { enqueueGpu } from "../gpuQueue.js";
import VoiceSelect from "./VoiceSelect.jsx";

export default function CharacterCard({ character: c, voices, autoGenerate, onChange, onDeleted }) {
  const [voicePreset, setVoicePreset] = useState(c.voicePreset ?? "v2/en_speaker_7");
  const [line, setLine] = useState(c.voiceSampleText ?? "");
  const [look, setLook] = useState(c.description ?? ""); // what the sprite should look like; saved when a sprite is drawn
  const [busy, setBusy] = useState(null); // null | "sprite" | "voice"
  const [queued, setQueued] = useState(new Set());
  const [error, setError] = useState("");
  const audioRef = useRef(null);
  const playAfterLoad = useRef(false);

  const run = async (kind, job) => {
    setError("");
    setQueued((q) => new Set(q).add(kind));
    try {
      const updated = await enqueueGpu(async () => {
        setQueued((q) => {
          const next = new Set(q);
          next.delete(kind);
          return next;
        });
        setBusy(kind);
        try {
          return await job();
        } finally {
          setBusy(null);
        }
      });
      onChange(updated);
      return updated;
    } catch (ex) {
      setError(ex.message);
    }
  };

  const newSprite = () => run("sprite", () => api.generateSprite(c.id, look.trim()));
  const speak = () => {
    playAfterLoad.current = true;
    return run("voice", () => api.generateVoice(c.id, voicePreset, line));
  };

  // Freshly added with "generate right away": queue sprite then voice, once
  const started = useRef(false);
  useEffect(() => {
    if (autoGenerate && !started.current) {
      started.current = true;
      newSprite();
      run("voice", () => api.generateVoice(c.id, voicePreset, line));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [autoGenerate]);

  // Auto-play a take the user explicitly asked for
  useEffect(() => {
    if (c.voiceUrl && playAfterLoad.current && audioRef.current) {
      playAfterLoad.current = false;
      audioRef.current.play().catch(() => {});
    }
  }, [c.voiceUrl]);

  const remove = async () => {
    if (!confirm(`Remove ${c.name} from this story?`)) return;
    try {
      await api.deleteCharacter(c.id);
      onDeleted(c.id);
    } catch (ex) {
      setError(ex.message);
    }
  };

  const label = (kind, idle, working) =>
    busy === kind ? working : queued.has(kind) ? "Waiting for GPU…" : idle;

  return (
    <article className="card">
      <div className={`sprite ${busy === "sprite" ? "busy" : ""}`}>
        {c.spriteUrl ? (
          <img src={c.spriteUrl} alt={`${c.name} sprite`} />
        ) : (
          <span className="placeholder">No sprite yet</span>
        )}
      </div>
      <div className="card-body">
        <h3>{c.name}</h3>
        <label className="look-box">
          <span className="muted">Look (age, build, face, hair, clothes)</span>
          <textarea
            value={look}
            onChange={(e) => setLook(e.target.value)}
            rows={4}
            maxLength={2000}
            placeholder="a young woman with long black hair, pale skin, red lips, a white dress and a red ribbon"
          />
        </label>

        <div className="row">
          <button onClick={newSprite} disabled={busy === "sprite" || queued.has("sprite") || !look.trim()}>
            {label("sprite", "🎨 New sprite", "Drawing…")}
          </button>
          {c.spriteSeed != null && <span className="seed muted">seed {c.spriteSeed}</span>}
        </div>

        <div className="voice-box">
          <VoiceSelect voices={voices} value={voicePreset} onChange={(e) => setVoicePreset(e.target.value)} />
          <input value={line} onChange={(e) => setLine(e.target.value)} maxLength={500} />
          <button onClick={speak} disabled={busy === "voice" || queued.has("voice") || !line.trim()}>
            {label("voice", "🎙️ Speak", "Recording…")}
          </button>
          {c.voiceUrl && <audio ref={audioRef} src={c.voiceUrl} controls className="voice-audio" />}
        </div>

        <p className="error" role="alert">{error}</p>
        <button className="link" onClick={remove} disabled={busy !== null}>
          Remove character
        </button>
      </div>
    </article>
  );
}
