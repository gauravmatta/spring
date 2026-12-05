import { useState } from 'react'
import OptionsColumn from '../components/OptionsColumn.jsx'

const INDICES = [
  { key: 'nifty', title: 'Nifty' },
  { key: 'banknifty', title: 'Bank Nifty' },
  { key: 'sensex', title: 'Sensex' },
]

const REFRESH_OPTIONS_MIN = [1, 5, 10, 15, 20, 30]

export default function Market() {
  const [refreshMin, setRefreshMin] = useState(1)

  return (
    <main className="page">
      <div className="toolbar">
        <label>
          Refresh every{' '}
          <select value={refreshMin} onChange={(e) => setRefreshMin(Number(e.target.value))}>
            {REFRESH_OPTIONS_MIN.map((m) => (
              <option key={m} value={m}>
                {m} {m === 1 ? 'minute' : 'minutes'}
              </option>
            ))}
          </select>
        </label>
      </div>
      <h1 className="page-title">Options</h1>
      <div className="columns">
        {INDICES.map(({ key, title }) => (
          <OptionsColumn key={key} indexKey={key} title={title} refreshMs={refreshMin * 60 * 1000} />
        ))}
      </div>
    </main>
  )
}
