import { useState } from "react";
import { api } from "../api.js";

export function formatDuration(s) {
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  const r = s % 60;
  return r ? `${m}m ${r}s` : `${m} min`;
}

const STATUS_LABEL = {
  DRAFT: "Not rendered",
  QUEUED: "Queued",
  RENDERING: "Rendering",
  DONE: "Rendered",
  FAILED: "Failed",
  CANCELLED: "Cancelled",
};

function elapsed(from, to) {
  if (!from) return "";
  const secs = Math.max(0, Math.round(((to ? new Date(to) : new Date()) - new Date(from)) / 1000));
  const h = Math.floor(secs / 3600);
  const m = Math.floor((secs % 3600) / 60);
  return h ? `${h}h ${m}m` : m ? `${m}m ${secs % 60}s` : `${secs}s`;
}

export default function SceneCard({ scene: s, characters, onChange, onDeleted, onEdit, editing }) {
  const [error, setError] = useState("");
  const [working, setWorking] = useState(false);
  const active = s.status === "QUEUED" || s.status === "RENDERING";
  const cast = s.characterIds.map((id) => characters.find((c) => c.id === id)).filter(Boolean);
  const pct = s.progressTotal ? Math.round((100 * s.progressDone) / s.progressTotal) : 0;

  const act = async (fn) => {
    setError("");
    setWorking(true);
    try {
      const result = await fn();
      if (result) onChange(result);
    } catch (ex) {
      setError(ex.message);
    } finally {
      setWorking(false);
    }
  };

  const remove = async () => {
    if (!confirm(`Delete scene ${s.sceneIndex}${s.videoUrl ? " and its video" : ""}?`)) return;
    setError("");
    try {
      await api.deleteScene(s.id);
      onDeleted(s.id);
    } catch (ex) {
      setError(ex.message);
    }
  };

  return (
    <article className={`scene-card ${editing ? "editing" : ""}`}>
      <div className="scene-head">
        <span className="scene-index">#{s.sceneIndex}</span>
        <span className="muted small">{formatDuration(s.durationSeconds)}</span>
        <span className={`status status-${s.status.toLowerCase()}`}>{STATUS_LABEL[s.status]}</span>
      </div>
      <p className="scene-desc">{s.description}</p>
      {s.dialogue?.length > 0 && (
        <ul className="scene-dialogue">
          {s.dialogue.map((l, i) => (
            <li key={i}>
              <strong>{characters.find((c) => c.id === l.characterId)?.name ?? "?"}:</strong> {l.text}
            </li>
          ))}
        </ul>
      )}
      <div className="scene-cast">
        {cast.map((c) => (
          <span key={c.id} className="cast-chip" title={c.name}>
            {c.spriteUrl && <img src={c.spriteUrl} alt="" />}
            {c.name}
          </span>
        ))}
      </div>

      {active && (
        <div className="render-progress">
          <div className="bar">
            <span style={{ width: `${Math.max(pct, s.status === "RENDERING" ? 3 : 0)}%` }} />
          </div>
          <p className="muted small">
            {s.statusMessage || STATUS_LABEL[s.status]} · {s.progressDone}/{s.progressTotal} clips
            {s.renderStartedAt && ` · running ${elapsed(s.renderStartedAt)}`}
          </p>
        </div>
      )}

      {s.status === "DONE" && s.videoUrl && (
        <>
          <video className="scene-video" src={s.videoUrl} controls preload="metadata" />
          <p className="muted small">
            Rendered in {elapsed(s.renderStartedAt, s.renderEndedAt)} · saved in the story's scenes folder
          </p>
        </>
      )}
      {(s.status === "FAILED" || s.status === "CANCELLED") && s.statusMessage && (
        <p className={s.status === "FAILED" ? "error" : "muted"}>{s.statusMessage}</p>
      )}

      <div className="row">
        {active ? (
          <button onClick={() => act(() => api.cancelScene(s.id))} disabled={working}>
            Cancel render
          </button>
        ) : (
          // Render uses the saved scene, so while the edit form is open it would ignore unsaved changes (a new
          // length or new lines) and could fail with "the dialogue doesn't fit" for a length you already changed
          <button
            onClick={() => act(() => api.renderScene(s.id))}
            disabled={working || editing}
            title={editing ? "Save or cancel your edit first" : undefined}
          >
            {editing ? "Save the edit to render" : s.status === "DONE" ? "🎬 Render again" : "🎬 Render scene"}
          </button>
        )}
        <button className="link" onClick={onEdit} disabled={active}>
          Edit
        </button>
        <button className="link" onClick={remove}>
          Delete
        </button>
      </div>
      <p className="error" role="alert">
        {error}
      </p>
    </article>
  );
}
