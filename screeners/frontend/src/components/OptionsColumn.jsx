import { useEffect, useState } from 'react'

const fmt = (n) =>
  Number(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

export default function OptionsColumn({ indexKey, title, refreshMs }) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    const controller = new AbortController()

    const load = () =>
      fetch(`/api/options/${indexKey}`, { signal: controller.signal })
        .then((res) => {
          if (!res.ok) throw new Error(`HTTP ${res.status}`)
          return res.json()
        })
        .then((json) => {
          setData(json)
          setError(null)
        })
        .catch((err) => {
          if (err.name !== 'AbortError') setError(err.message)
        })

    load()
    const timer = setInterval(load, refreshMs)
    return () => {
      controller.abort()
      clearInterval(timer)
    }
  }, [indexKey, refreshMs])

  const up = data && data.change >= 0

  return (
    <section className="column">
      <h2 className="column-title">{title}</h2>
      {!data && !error && <p className="muted">Loading…</p>}
      {error && <p className="error">Failed to load: {error}</p>}
      {data && (
        <>
          <div className="spot">
            <span className="spot-price">{fmt(data.spot)}</span>
            <span className={up ? 'chg up' : 'chg down'}>
              {up ? '▲' : '▼'} {fmt(Math.abs(data.change))} ({fmt(Math.abs(data.changePercent))}%)
            </span>
          </div>
          <p className="muted small">
            {data.dayOpen > 0 && <>Open {fmt(data.dayOpen)} · </>}High {fmt(data.dayHigh)} · Low {fmt(data.dayLow)}
          </p>
          <table>
            <thead>
              <tr>
                <th>Strike</th>
                <th>CE LTP</th>
                <th>PE LTP</th>
              </tr>
            </thead>
            <tbody>
              {data.strikes.map((s) => (
                <tr key={s.strike} className={s.atm ? 'atm' : ''}>
                  <td>
                    {s.strike}
                    {s.atm && ' (ATM)'}
                  </td>
                  <td className={s.ceLtp == null ? 'muted' : ''}>{s.ceLtp == null ? '—' : fmt(s.ceLtp)}</td>
                  <td className={s.peLtp == null ? 'muted' : ''}>{s.peLtp == null ? '—' : fmt(s.peLtp)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </section>
  )
}
