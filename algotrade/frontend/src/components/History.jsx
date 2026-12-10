import { useEffect, useState } from 'react'

const fmt = (n) => Number(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

export default function History() {
  const [rows, setRows] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    fetch('/api/recommendations/history')
      .then((r) => r.json())
      .then(setRows)
      .catch((e) => setError(e.message))
  }, [])

  if (error) return <div className="banner error">{error}</div>
  if (!rows) return <p className="muted">Loading...</p>
  if (rows.length === 0) return <p className="muted">No recommendations recorded yet.</p>

  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th>Time</th><th>Contract</th><th>TF</th><th>Buy</th><th>Max</th><th>SL</th><th>Target</th><th>R:R</th><th>Score</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.id}>
              <td>{new Date(r.generatedAt).toLocaleString()}</td>
              <td>{r.underlying} {r.strike} {r.optionType}{r.modeled ? ' (modeled)' : ''}</td>
              <td>{r.timeframeMinutes}m</td>
              <td>{fmt(r.entryPrice)}</td>
              <td>{fmt(r.maxBuyPrice)}</td>
              <td>{fmt(r.stopLoss)}</td>
              <td>{fmt(r.target)}</td>
              <td>{fmt(r.rewardRisk)}</td>
              <td>{Math.round(r.score)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
