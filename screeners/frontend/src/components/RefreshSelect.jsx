export const REFRESH_OPTIONS_MIN = [1, 5, 10, 15, 20, 30]

/** "Refresh every N minutes" dropdown, shown top left of a page. */
export default function RefreshSelect({ value, onChange }) {
  return (
    <div className="toolbar">
      <label>
        Refresh every{' '}
        <select value={value} onChange={(e) => onChange(Number(e.target.value))}>
          {REFRESH_OPTIONS_MIN.map((m) => (
            <option key={m} value={m}>
              {m} {m === 1 ? 'minute' : 'minutes'}
            </option>
          ))}
        </select>
      </label>
    </div>
  )
}
