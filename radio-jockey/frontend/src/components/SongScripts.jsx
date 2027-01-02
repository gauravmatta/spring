/**
 * The radio jockey scripts of a project's songs, in the order the songs play. It sits between the opening
 * and the closing on the Segments tab. Scripts are written and approved on the Songs tab.
 */
export default function SongScripts({ songs, onOpenSong }) {
  return (
    <section className="script-panel" aria-label="Song scripts">
      <h4>Song scripts</h4>

      {songs === null && <p className="hint">Loading…</p>}
      {songs?.length === 0 && <p className="hint">No songs in this project yet. Add some on the Songs tab.</p>}

      {songs?.length > 0 && (
        <ol className="song-scripts">
          {songs.map((song) => (
            <li key={song.id}>
              <div className="song-script-heading">
                <strong>{song.name}</strong> <span className="script-movie">({song.movie})</span>
                <button type="button" className="secondary" onClick={() => onOpenSong(song.id)}>
                  {song.script ? "Edit" : "Write script"}
                </button>
              </div>
              {song.script ? (
                <p className="song-script-text">{song.script}</p>
              ) : (
                <p className="hint">No script yet.</p>
              )}
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
