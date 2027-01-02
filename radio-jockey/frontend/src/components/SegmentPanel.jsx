import { useState } from "react";
import { generateSegment, updateProjectSpeeches } from "../api.js";

const MAX_SPEECH = 5000;

const KINDS = {
  OPENING: { label: "Opening", field: "opening", hint: "what the radio jockey says to start the show" },
  CLOSING: { label: "Closing", field: "closing", hint: "what the radio jockey says to end the show" },
};

/**
 * Generate, review and approve one speech (opening or closing) of a project.
 * The draft is only stored in the project once the user clicks "Approve & save".
 */
export default function SegmentPanel({ project, kind, onUpdated }) {
  const { label, field, hint } = KINDS[kind];
  const saved = project[field] ?? "";
  const [draft, setDraft] = useState(saved);
  const [phase, setPhase] = useState("idle"); // idle | generating | saving
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  async function generate() {
    setPhase("generating");
    setError("");
    setNotice("");
    try {
      const { script } = await generateSegment(project.id, kind);
      setDraft(script);
    } catch (err) {
      setError(err.message);
    }
    setPhase("idle");
  }

  async function approve() {
    setPhase("saving");
    setError("");
    setNotice("");
    try {
      // The endpoint replaces both speeches, so send the other one as it is already saved.
      const opening = kind === "OPENING" ? draft.trim() : (project.opening ?? "");
      const closing = kind === "CLOSING" ? draft.trim() : (project.closing ?? "");
      const updated = await updateProjectSpeeches(project.id, opening, closing);
      setDraft(updated[field] ?? "");
      onUpdated(updated);
      setNotice(`${label} saved.`);
    } catch (err) {
      setError(err.message);
    }
    setPhase("idle");
  }

  const busy = phase !== "idle";
  const hasDraft = draft.trim().length > 0;
  const unsaved = draft.trim() !== saved;
  const hasDescription = Boolean(project.description?.trim());

  return (
    <section className="script-panel" aria-label={`${label} speech`}>
      <h4>{label}</h4>
      <p className="hint">This is {hint}. It is written from the project description.</p>

      {phase === "generating" && (
        <p className="hint" role="status">
          Writing {label.toLowerCase()}… this can take a minute or two.
        </p>
      )}

      <textarea
        value={draft}
        onChange={(e) => {
          setDraft(e.target.value);
          setNotice("");
        }}
        rows={8}
        maxLength={MAX_SPEECH}
        disabled={busy}
        placeholder={`No ${label.toLowerCase()} yet. Generate one with the AI, or type your own.`}
        aria-label={`${label} text`}
      />

      {!hasDescription && (
        <p className="message warning">Add a description to this project before generating a {label.toLowerCase()}.</p>
      )}
      {error && <p className="message error">{error}</p>}
      {notice && <p className="message success">{notice}</p>}

      <div className="script-actions">
        <button type="button" className="secondary" onClick={generate} disabled={busy || !hasDescription}>
          {phase === "generating" ? "Generating…" : hasDraft ? "Regenerate" : `Generate ${label.toLowerCase()}`}
        </button>
        <button type="button" onClick={approve} disabled={busy || !unsaved}>
          {phase === "saving" ? "Saving…" : "Approve & save"}
        </button>
        {saved && !unsaved && <span className="saved-badge">✓ Saved</span>}
      </div>
    </section>
  );
}
