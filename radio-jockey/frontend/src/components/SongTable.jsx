export default function SongTable({ songs, invalidEntries = [], selectedIndex = null, onSelect = null }) {
  return (
    <>
      <table>
        <thead>
          <tr>
            <th>#</th>
            <th>Song</th>
            <th>Movie</th>
          </tr>
        </thead>
        <tbody>
          {songs.map((entry, i) => (
            <tr
              key={i}
              className={onSelect ? `selectable${i === selectedIndex ? " selected" : ""}` : undefined}
              aria-selected={onSelect ? i === selectedIndex : undefined}
              onClick={onSelect ? () => onSelect(i) : undefined}
            >
              <td>{i + 1}</td>
              <td>
                {onSelect ? (
                  <button type="button" className="row-button" onClick={(e) => { e.stopPropagation(); onSelect(i); }}>
                    {entry.song}
                  </button>
                ) : (
                  entry.song
                )}
              </td>
              <td>{entry.movie}</td>
            </tr>
          ))}
        </tbody>
      </table>

      {invalidEntries.length > 0 && (
        <div className="message warning">
          <p>
            {invalidEntries.length} entr{invalidEntries.length === 1 ? "y" : "ies"} skipped (expected{" "}
            <code>Song-Movie</code>):
          </p>
          <ul>
            {invalidEntries.map((entry, i) => (
              <li key={i}>
                <code>{entry}</code>
              </li>
            ))}
          </ul>
        </div>
      )}
    </>
  );
}
