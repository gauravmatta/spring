import { useEffect, useRef, useState } from "react";
import { generateScript, getSavedScript, saveScript } from "../api.js";

/**
 * Generate, review and approve a radio jockey script for one song.
 * Nothing is written to disk until the user clicks "Approve & save".
 */
export default function ScriptPanel({ projectSongId, song, movie, onSaved }) {
  const [saved, setSaved] = useState(null); // script already on disk, or null
  const [draft, setDraft] = useState(""); // text in the editor
  const [phase, setPhase] = useState("loading"); // loading | idle | generating | saving
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const panelRef = useRef(null);

  // The song list can be long, so bring the panel into view when a song is picked.
  useEffect(() => {
    panelRef.current?.scrollIntoView({ behavior: "smooth", block: "nearest" });
  }, []);

  useEffect(() => {
    let cancelled = false;
    getSavedScript(projectSongId)
      .then((script) => {
        if (cancelled) return;
        setSaved(script);
        setDraft(script ?? "");
        setPhase("idle");
      })
      .catch((err) => {
        if (cancelled) return;
        setError(err.message);
        setPhase("idle");
      });
    return () => {
      cancelled = true;
    };
  }, [projectSongId]);

  async function generate() {
    setPhase("generating");
    setError("");
    setNotice("");
    try {
      const { script } = await generateScript(song, movie);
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
      await saveScript(projectSongId, draft);
      setSaved(draft.trim());
      setDraft(draft.trim());
      onSaved?.(projectSongId, draft.trim());
      setNotice("Script saved.");
    } catch (err) {
      setError(err.message);
    }
    setPhase("idle");
  }

  const busy = phase !== "idle";
  const hasDraft = draft.trim().length > 0;
  const unsaved = hasDraft && draft.trim() !== saved;

  return (
    <section ref={panelRef} className="script-panel" aria-label={`Radio jockey script for ${song}`}>
      <h4>
        Radio Jockey script: {song} <span className="script-movie">({movie})</span>
      </h4>

      {phase === "loading" && <p className="hint">Checking for a saved script…</p>}

      {phase !== "loading" && !hasDraft && phase !== "generating" && (
        <p className="hint">No script yet. Generate one with the AI, then edit and approve it.</p>
      )}

      {phase === "generating" && (
        <p className="hint" role="status">
          Writing script… this can take a minute or two.
        </p>
      )}

      {phase !== "loading" && (hasDraft || phase === "generating") && (
        <textarea
          value={draft}
          onChange={(e) => {
            setDraft(e.target.value);
            setNotice("");
          }}
          rows={10}
          maxLength={5000}
          disabled={busy}
          aria-label="Script text"
        />
      )}

      {error && <p className="message error">{error}</p>}
      {notice && <p className="message success">{notice}</p>}

      <div className="script-actions">
        <button type="button" className="secondary" onClick={generate} disabled={busy}>
          {phase === "generating" ? "Generating…" : hasDraft ? "Regenerate" : "Generate script"}
        </button>
        <button type="button" onClick={approve} disabled={busy || !unsaved}>
          {phase === "saving" ? "Saving…" : "Approve & save"}
        </button>
        {saved && !unsaved && <span className="saved-badge">✓ Saved</span>}
      </div>
    </section>
  );
}
