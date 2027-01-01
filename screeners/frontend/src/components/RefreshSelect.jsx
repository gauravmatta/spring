export const REFRESH_OPTIONS_MIN = [1, 5, 10, 15, 20, 30]

/** "Refresh every N minutes" dropdown (or another caption via `label`), shown top left of a page. */
export default function RefreshSelect({ value, onChange, options = REFRESH_OPTIONS_MIN, label = 'Refresh every' }) {
  return (
    <div className="toolbar">
      <label>
        {label}{' '}
        <select value={value} onChange={(e) => onChange(Number(e.target.value))}>
          {options.map((m) => (
            <option key={m} value={m}>
              {m} {m === 1 ? 'minute' : 'minutes'}
            </option>
          ))}
        </select>
      </label>
    </div>
  )
}
