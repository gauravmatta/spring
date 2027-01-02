import { useCallback, useEffect, useRef, useState } from "react";
import { listVoiceSamples, uploadVoiceSample, voiceSampleUrl } from "../api.js";

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "medium" });

function formatSize(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export default function VoiceSamples() {
  const inputRef = useRef(null);
  const [file, setFile] = useState(null);
  const [status, setStatus] = useState("idle"); // idle | uploading | done | error
  const [error, setError] = useState("");
  const [uploaded, setUploaded] = useState(null);
  const [samples, setSamples] = useState(null);
  const [listError, setListError] = useState("");

  const load = useCallback(() => {
    setListError("");
    listVoiceSamples()
      .then(setSamples)
      .catch((err) => setListError(err.message));
  }, []);

  useEffect(load, [load]);

  function chooseFile(event) {
    setFile(event.target.files[0] ?? null);
    setStatus("idle");
    setError("");
    setUploaded(null);
  }

  async function submit(event) {
    event.preventDefault();
    if (!file) return;
    setStatus("uploading");
    setError("");
    try {
      setUploaded(await uploadVoiceSample(file));
      setStatus("done");
      setFile(null);
      inputRef.current.value = "";
      load();
    } catch (err) {
      setError(err.message);
      setStatus("error");
    }
  }

  return (
    <section className="card">
      <h2>Upload voice sample</h2>
      <p className="hint">
        An audio file (<code>.mp3</code>, <code>.wav</code>, <code>.ogg</code>, <code>.flac</code>, <code>.m4a</code>{" "}
        or <code>.aac</code>) with a short sample of the voice.
      </p>

      <form onSubmit={submit} className="upload-form">
        <label className="file-picker">
          <input ref={inputRef} type="file" accept="audio/*,.mp3,.wav,.ogg,.flac,.m4a,.aac" onChange={chooseFile} />
          <span>{file ? file.name : "Choose audio file…"}</span>
        </label>
        <button type="submit" disabled={!file || status === "uploading"}>
          {status === "uploading" ? "Uploading…" : "Upload"}
        </button>
      </form>

      {status === "error" && <p className="message error">{error}</p>}
      {uploaded && (
        <p className="message success">
          Uploaded <strong>{uploaded.filename}</strong> ({formatSize(uploaded.size)})
        </p>
      )}

      <div className="card-heading">
        <h2>Uploaded voice samples</h2>
        <button type="button" className="secondary" onClick={load}>
          Refresh
        </button>
      </div>

      {listError && <p className="message error">{listError}</p>}
      {!listError && samples === null && <p className="hint">Loading…</p>}
      {samples?.length === 0 && <p className="hint">No voice samples uploaded yet.</p>}

      {samples?.length > 0 && (
        <table>
          <thead>
            <tr>
              <th>#</th>
              <th>File</th>
              <th>Size</th>
              <th>Uploaded</th>
              <th>Preview</th>
            </tr>
          </thead>
          <tbody>
            {samples.map((sample, i) => (
              <tr key={sample.filename}>
                <td>{i + 1}</td>
                <td>{sample.filename}</td>
                <td>{formatSize(sample.size)}</td>
                <td>{dateFormat.format(new Date(sample.uploadedAt))}</td>
                <td>
                  <audio controls preload="none" src={voiceSampleUrl(sample.filename)} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}
