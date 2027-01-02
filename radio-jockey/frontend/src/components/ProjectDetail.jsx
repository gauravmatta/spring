import { useEffect, useMemo, useState } from "react";
import { addProjectSongs, listProjectSongs, listSongs, updateProjectSpeeches } from "../api.js";
import { searchSongs } from "../songSearch.js";
import ScriptPanel from "./ScriptPanel.jsx";

const MAX_SPEECH = 5000;

/** Edit and save the opening and closing speech of one project. */
function Speeches({ project, onUpdated }) {
  const [opening, setOpening] = useState(project.opening ?? "");
  const [closing, setClosing] = useState(project.closing ?? "");
  const [phase, setPhase] = useState("idle"); // idle | saving | saved | error
  const [error, setError] = useState("");

  const dirty = opening.trim() !== (project.opening ?? "") || closing.trim() !== (project.closing ?? "");

  function edit(setter) {
    return (event) => {
      setter(event.target.value);
      if (phase !== "saving") setPhase("idle");
    };
  }

  async function save(event) {
    event.preventDefault();
    setPhase("saving");
    setError("");
    try {
      const updated = await updateProjectSpeeches(project.id, opening.trim(), closing.trim());
      setOpening(updated.opening ?? "");
      setClosing(updated.closing ?? "");
      onUpdated(updated);
      setPhase("saved");
    } catch (err) {
      setError(err.message);
      setPhase("error");
    }
  }

  return (
    <form onSubmit={save} className="project-form">
      <h3 className="section-title">Opening and closing</h3>
      <label>
        <span>Opening</span>
        <textarea rows={5} value={opening} maxLength={MAX_SPEECH} onChange={edit(setOpening)} />
      </label>
      <label>
        <span>Closing</span>
        <textarea rows={5} value={closing} maxLength={MAX_SPEECH} onChange={edit(setClosing)} />
      </label>
      <div className="form-actions">
        <button type="submit" disabled={!dirty || phase === "saving"}>
          {phase === "saving" ? "Saving…" : "Save speeches"}
        </button>
      </div>
      {phase === "error" && <p className="message error">{error}</p>}
      {phase === "saved" && <p className="message success">Opening and closing saved.</p>}
    </form>
  );
}

export default function ProjectDetail({ project, onBack, onUpdated }) {
  const [projectSongs, setProjectSongs] = useState(null);
  const [allSongs, setAllSongs] = useState(null);
  const [error, setError] = useState("");
  const [songsError, setSongsError] = useState("");
  const [selected, setSelected] = useState(() => new Set());
  const [filter, setFilter] = useState("");
  const [adding, setAdding] = useState(false);
  const [scriptFor, setScriptFor] = useState(null); // project_songs id whose script is open

  useEffect(() => {
    let cancelled = false;
    // loaded separately so a failure in one list does not hide the other
    listProjectSongs(project.id)
      .then((data) => !cancelled && setProjectSongs(data))
      .catch((err) => !cancelled && setError(`Could not load the project's songs: ${err.message}`));
    listSongs()
      .then((data) => !cancelled && setAllSongs(data))
      .catch((err) => !cancelled && setSongsError(`Could not load the song list: ${err.message}`));
    return () => {
      cancelled = true;
    };
  }, [project.id]);

  const inProject = useMemo(() => new Set((projectSongs ?? []).map((s) => s.songId)), [projectSongs]);

  const notInProject = useMemo(() => (allSongs ?? []).filter((s) => !inProject.has(s.id)), [allSongs, inProject]);
  const available = useMemo(() => searchSongs(notInProject, filter), [notInProject, filter]);

  const scriptSong = (projectSongs ?? []).find((s) => s.id === scriptFor) ?? null;

  const chosen = available.filter((s) => selected.has(s.id));

  function toggle(id) {
    setSelected((current) => {
      const next = new Set(current);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  function toggleAll() {
    setSelected((current) => {
      const next = new Set(current);
      const allChosen = available.length > 0 && available.every((s) => next.has(s.id));
      available.forEach((s) => (allChosen ? next.delete(s.id) : next.add(s.id)));
      return next;
    });
  }

  async function addSelected() {
    if (chosen.length === 0) return;
    setAdding(true);
    setError("");
    try {
      setProjectSongs(await addProjectSongs(project.id, chosen.map((s) => s.id)));
      setSelected(new Set());
    } catch (err) {
      setError(err.message);
    } finally {
      setAdding(false);
    }
  }

  const allChosen = available.length > 0 && available.every((s) => selected.has(s.id));

  return (
    <>
      <section className="card">
        <div className="card-heading">
          <h2>{project.name}</h2>
          <button type="button" className="secondary" onClick={onBack}>
            ← All projects
          </button>
        </div>
        {project.description && <p className="project-description">{project.description}</p>}
        {error && <p className="message error">{error}</p>}

        <Speeches project={project} onUpdated={onUpdated} />

        <h3 className="section-title">Songs in this project</h3>
        {projectSongs === null && !error && <p className="hint">Loading…</p>}
        {projectSongs?.length === 0 && <p className="hint">No songs yet. Add some from the table below.</p>}
        {projectSongs?.length > 0 && (
          <>
            <p className="hint">Select a song to write its Radio Jockey script.</p>
            <table className="song-table">
              <thead>
                <tr>
                  <th>#</th>
                  <th>Song</th>
                  <th>Movie</th>
                </tr>
              </thead>
              <tbody>
                {projectSongs.map((song, i) => (
                  <tr
                    key={song.id}
                    className={`selectable${song.id === scriptFor ? " selected" : ""}`}
                    aria-selected={song.id === scriptFor}
                    onClick={() => setScriptFor(song.id)}
                  >
                    <td>{i + 1}</td>
                    <td>
                      <button
                        type="button"
                        className="row-button"
                        onClick={(e) => {
                          e.stopPropagation();
                          setScriptFor(song.id);
                        }}
                      >
                        {song.name}
                      </button>
                    </td>
                    <td>{song.movie}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>
        )}
        {scriptSong && (
          <ScriptPanel key={scriptSong.id} projectSongId={scriptSong.id} song={scriptSong.name} movie={scriptSong.movie} />
        )}
      </section>

      <section className="card">
        <h2>Add songs</h2>
        <p className="hint">Songs from all your uploaded lists. Tick the ones to add to this project.</p>

        {songsError && <p className="message error">{songsError}</p>}
        {!songsError && allSongs === null && <p className="hint">Loading…</p>}
        {allSongs?.length === 0 && <p className="hint">No songs stored yet. Upload a song list first.</p>}

        {allSongs?.length > 0 && (
          <>
            <div className="song-picker-controls">
              <input
                type="search"
                placeholder="Search songs by name or movie…"
                aria-label="Search songs"
                value={filter}
                onChange={(e) => setFilter(e.target.value)}
              />
              <button type="button" disabled={chosen.length === 0 || adding} onClick={addSelected}>
                {adding ? "Adding…" : `Add selected (${chosen.length})`}
              </button>
            </div>
            <p className="hint">
              {filter.trim()
                ? `${available.length} of ${notInProject.length} songs match “${filter.trim()}”.`
                : `${notInProject.length} songs available.`}
            </p>

            {available.length === 0 ? (
              <p className="hint">{filter.trim() ? "No songs match your search." : "Every stored song is already in this project."}</p>
            ) : (
              <table className="song-table">
                <thead>
                  <tr>
                    <th>
                      <input type="checkbox" aria-label="Select all shown songs" checked={allChosen} onChange={toggleAll} />
                    </th>
                    <th>Song</th>
                    <th>Movie</th>
                  </tr>
                </thead>
                <tbody>
                  {available.map((song) => (
                    <tr key={song.id}>
                      <td>
                        <input
                          type="checkbox"
                          aria-label={`Select ${song.name}`}
                          checked={selected.has(song.id)}
                          onChange={() => toggle(song.id)}
                        />
                      </td>
                      <td>{song.name}</td>
                      <td>{song.movie}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </>
        )}
      </section>
    </>
  );
}
