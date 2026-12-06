import { useEffect, useRef, useState } from 'react'

const fmt = (n, digits = 2) =>
  Number(n).toLocaleString('en-IN', { minimumFractionDigits: digits, maximumFractionDigits: digits })

const fmtInt = (n) => Number(n).toLocaleString('en-IN')

/** One cell of a call/put leg; a missing leg (filtered out) shows a dash. */
function LegCell({ leg, render }) {
  return <td className="num">{leg ? render(leg) : <span className="muted">—</span>}</td>
}

function Ltp({ leg }) {
  const up = leg.change >= 0
  return (
    <>
      {fmt(leg.lastPrice)}{' '}
      <span className={up ? 'chg up small-chg' : 'chg down small-chg'}>
        ({up ? '+' : ''}
        {fmt(leg.changePercent)}%)
      </span>
    </>
  )
}

export default function NiftyStrikes() {
  const [expiry, setExpiry] = useState('')
  const [reload, setReload] = useState(0)
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const [loading, setLoading] = useState(true)
  const atmRef = useRef(null)

  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setError(null)

    const url = expiry
      ? `/api/options/nifty/best?expiry=${encodeURIComponent(expiry)}`
      : '/api/options/nifty/best'

    fetch(url, { signal: controller.signal })
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json()
      })
      .then(setData)
      .catch((err) => {
        if (err.name !== 'AbortError') setError(err.message)
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })

    return () => controller.abort()
  }, [expiry, reload])

  const strikes = data?.strikes ?? []
  const atmStrike = strikes.length
    ? strikes.reduce((best, s) =>
        Math.abs(s.strike - data.underlyingValue) < Math.abs(best.strike - data.underlyingValue) ? s : best,
      ).strike
    : null
  const callsRemoved = strikes.length > 0 && strikes.every((s) => s.call === null)

  // Scroll the at-the-money strike into view when new data arrives (the chain has ~130 rows).
  useEffect(() => {
    atmRef.current?.scrollIntoView({ block: 'center' })
  }, [data])

  return (
    <main className="page">
      <h1 className="page-title">Nifty Strikes</h1>

      <div className="strikes-toolbar">
        {data && (
          <>
            <span>
              Nifty <strong>{fmt(data.underlyingValue)}</strong>
            </span>
            <span className="muted small-text">As of {data.timestamp}</span>
          </>
        )}
        <label>
          Expiry{' '}
          <select
            value={expiry || data?.expiry || ''}
            onChange={(e) => setExpiry(e.target.value)}
            disabled={!data}
          >
            {(data?.expiryDates ?? []).map((d) => (
              <option key={d} value={d}>
                {d}
              </option>
            ))}
          </select>
        </label>
        <button type="button" onClick={() => setReload((n) => n + 1)} disabled={loading}>
          {loading ? 'Loading…' : 'Refresh'}
        </button>
      </div>

      {error && <p className="error">Failed to load: {error}</p>}
      {!data && !error && <p className="muted">Loading…</p>}

      {data && (
        <>
          <p className={callsRemoved ? 'banner warning' : 'banner info'}>
            {callsRemoved
              ? 'Inverted cup and handle detected on Nifty — calls removed, showing puts only.'
              : 'No inverted cup and handle on Nifty — showing full chain.'}
          </p>

          <div className="chain-wrapper">
            <table className="chain">
              <thead>
                <tr>
                  <th className="num">CE OI</th>
                  <th className="num">CE Chg OI</th>
                  <th className="num">CE IV</th>
                  <th className="num">CE LTP</th>
                  <th className="strike">Strike</th>
                  <th className="num">PE LTP</th>
                  <th className="num">PE IV</th>
                  <th className="num">PE Chg OI</th>
                  <th className="num">PE OI</th>
                </tr>
              </thead>
              <tbody>
                {strikes.map((s) => {
                  const atm = s.strike === atmStrike
                  return (
                    <tr key={s.strike} className={atm ? 'atm' : ''} ref={atm ? atmRef : null}>
                      <LegCell leg={s.call} render={(l) => fmtInt(l.openInterest)} />
                      <LegCell leg={s.call} render={(l) => fmtInt(l.changeInOpenInterest)} />
                      <LegCell leg={s.call} render={(l) => fmt(l.impliedVolatility)} />
                      <LegCell leg={s.call} render={(l) => <Ltp leg={l} />} />
                      <td className="strike">{fmtInt(s.strike)}</td>
                      <LegCell leg={s.put} render={(l) => <Ltp leg={l} />} />
                      <LegCell leg={s.put} render={(l) => fmt(l.impliedVolatility)} />
                      <LegCell leg={s.put} render={(l) => fmtInt(l.changeInOpenInterest)} />
                      <LegCell leg={s.put} render={(l) => fmtInt(l.openInterest)} />
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        </>
      )}
    </main>
  )
}
