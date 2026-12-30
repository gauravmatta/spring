import { useRef, useState } from "react";
import { uploadSongList } from "../api.js";
import SongTable from "./SongTable.jsx";

export default function SongListUpload() {
  const inputRef = useRef(null);
  const [file, setFile] = useState(null);
  const [status, setStatus] = useState("idle"); // idle | uploading | done | error
  const [error, setError] = useState("");
  const [result, setResult] = useState(null);

  function chooseFile(event) {
    setFile(event.target.files[0] ?? null);
    setStatus("idle");
    setError("");
    setResult(null);
  }

  async function submit(event) {
    event.preventDefault();
    if (!file) return;
    setStatus("uploading");
    setError("");
    try {
      setResult(await uploadSongList(file));
      setStatus("done");
      setFile(null);
      inputRef.current.value = "";
    } catch (err) {
      setError(err.message);
      setStatus("error");
    }
  }

  return (
    <section className="card">
      <h2>Upload song list</h2>
      <p className="hint">
        A <code>.csv</code> file where each entry is <code>Song-Movie</code>, separated by commas or new lines.
        <br />
        Example: <code>Tum Hi Ho-Aashiqui 2,Chaiyya Chaiyya-Dil Se</code>
      </p>

      <form onSubmit={submit} className="upload-form">
        <label className="file-picker">
          <input ref={inputRef} type="file" accept=".csv,text/csv" onChange={chooseFile} />
          <span>{file ? file.name : "Choose CSV file…"}</span>
        </label>
        <button type="submit" disabled={!file || status === "uploading"}>
          {status === "uploading" ? "Uploading…" : "Upload"}
        </button>
      </form>

      {status === "error" && <p className="message error">{error}</p>}

      {result && (
        <div className="result">
          <p className="message success">
            Uploaded <strong>{result.originalFilename}</strong> — {result.songs.length} song
            {result.songs.length === 1 ? "" : "s"} saved as <code>{result.storedFilename}</code>
          </p>

          <SongTable songs={result.songs} invalidEntries={result.invalidEntries} />
        </div>
      )}
    </section>
  );
}
