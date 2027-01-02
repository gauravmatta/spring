import { useEffect, useState } from "react";
import { listVoiceSamples, updateProjectVoice, voiceSampleUrl } from "../api.js";

/**
 * Pick the one voice used to generate the project's episode. Choosing a voice replaces the earlier
 * one; nothing is stored until the user clicks "Save voice".
 */
export default function VoicePanel({ project, onUpdated }) {
  const saved = project.voice ?? "";
  const [samples, setSamples] = useState(null);
  const [choice, setChoice] = useState(saved);
  const [phase, setPhase] = useState("idle"); // idle | saving
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    let cancelled = false;
    listVoiceSamples()
      .then((data) => !cancelled && setSamples(data))
      .catch((err) => !cancelled && setError(`Could not load the voice samples: ${err.message}`));
    return () => {
      cancelled = true;
    };
  }, []);

  async function save() {
    setPhase("saving");
    setError("");
    setNotice("");
    try {
      const updated = await updateProjectVoice(project.id, choice);
      setChoice(updated.voice ?? "");
      onUpdated(updated);
      setNotice(updated.voice ? `Voice set to ${updated.voice}.` : "Voice cleared.");
    } catch (err) {
      setError(err.message);
    }
    setPhase("idle");
  }

  const unsaved = choice !== saved;
  // A saved voice whose file has since been removed would otherwise be invisible.
  const missing = saved && samples && !samples.some((s) => s.filename === saved);

  return (
    <section className="script-panel" aria-label="Episode voice">
      <h4>Voice</h4>
      <p className="hint">Choose the voice used to generate this project&apos;s episode. Only one voice can be selected.</p>

      {samples === null && !error && <p className="hint">Loading…</p>}
      {samples?.length === 0 && (
        <p className="hint">No voice samples yet. Upload one in the Voices tab first.</p>
      )}
      {missing && (
        <p className="message warning">
          The saved voice <code>{saved}</code> is no longer in the voice samples folder. Pick another one.
        </p>
      )}

      {samples?.length > 0 && (
        <table className="voice-table">
          <thead>
            <tr>
              <th aria-label="Selected" />
              <th>Voice</th>
              <th>Preview</th>
            </tr>
          </thead>
          <tbody>
            {samples.map((sample) => (
              <tr key={sample.filename} className={sample.filename === choice ? "selected" : undefined}>
                <td>
                  <input
                    type="radio"
                    name={`voice-${project.id}`}
                    aria-label={`Use ${sample.filename}`}
                    checked={sample.filename === choice}
                    disabled={phase === "saving"}
                    onChange={() => {
                      setChoice(sample.filename);
                      setNotice("");
                    }}
                  />
                </td>
                <td>{sample.filename}</td>
                <td>
                  <audio controls preload="none" src={voiceSampleUrl(sample.filename)} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {error && <p className="message error">{error}</p>}
      {notice && <p className="message success">{notice}</p>}

      <div className="script-actions">
        <button type="button" onClick={save} disabled={phase === "saving" || !unsaved}>
          {phase === "saving" ? "Saving…" : "Save voice"}
        </button>
        {choice && (
          <button
            type="button"
            className="secondary"
            disabled={phase === "saving"}
            onClick={() => {
              setChoice("");
              setNotice("");
            }}
          >
            Clear selection
          </button>
        )}
        {saved && !unsaved && <span className="saved-badge">✓ Saved</span>}
      </div>
    </section>
  );
}
