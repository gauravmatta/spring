import { useCallback, useEffect, useState } from "react";
import { fileUrl, getSongs, listFiles } from "../api.js";
import SongTable from "./SongTable.jsx";

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "medium" });

function formatSize(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function FileContent({ file }) {
  const [content, setContent] = useState(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (file.type !== "SONG_LIST") return;
    let cancelled = false;
    getSongs(file.filename)
      .then((data) => !cancelled && setContent(data))
      .catch((err) => !cancelled && setError(err.message));
    return () => {
      cancelled = true;
    };
  }, [file.filename, file.type]);

  if (file.type === "AUDIO") {
    return <audio controls preload="none" src={fileUrl(file.filename)} />;
  }
  if (error) return <p className="message error">{error}</p>;
  if (!content) return <p className="hint">Loading…</p>;

  return <SongTable songs={content.songs} invalidEntries={content.invalidEntries} />;
}

export default function Library() {
  const [files, setFiles] = useState(null);
  const [error, setError] = useState("");
  const [selected, setSelected] = useState(null);

  const load = useCallback(() => {
    setError("");
    listFiles()
      .then((data) => {
        setFiles(data);
        setSelected((current) => (data.some((f) => f.filename === current) ? current : (data[0]?.filename ?? null)));
      })
      .catch((err) => setError(err.message));
  }, []);

  useEffect(load, [load]);

  const selectedFile = files?.find((f) => f.filename === selected);

  return (
    <section className="card">
      <div className="card-heading">
        <h2>Uploaded files</h2>
        <button type="button" className="secondary" onClick={load}>
          Refresh
        </button>
      </div>

      {error && <p className="message error">{error}</p>}
      {!error && files === null && <p className="hint">Loading…</p>}
      {files?.length === 0 && <p className="hint">Nothing uploaded yet. Use the Upload tab to add a song list.</p>}

      {files?.length > 0 && (
        <div className="library">
          <ul className="file-list">
            {files.map((file) => (
              <li key={file.filename}>
                <button
                  type="button"
                  className={`file-item${file.filename === selected ? " active" : ""}`}
                  onClick={() => setSelected(file.filename)}
                >
                  <span className="file-name">{file.filename}</span>
                  <span className="file-meta">
                    {file.type === "SONG_LIST" ? "Song list" : "Audio"} · {formatSize(file.size)} ·{" "}
                    {dateFormat.format(new Date(file.uploadedAt))}
                  </span>
                </button>
              </li>
            ))}
          </ul>

          {selectedFile && (
            <div className="file-content">
              <h3>{selectedFile.filename}</h3>
              <FileContent key={selectedFile.filename} file={selectedFile} />
            </div>
          )}
        </div>
      )}
    </section>
  );
}
