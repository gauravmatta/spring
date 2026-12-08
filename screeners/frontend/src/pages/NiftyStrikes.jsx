import { useEffect, useRef, useState } from 'react'
import RefreshSelect from '../components/RefreshSelect.jsx'

/** Candle sizes Yahoo serves for the pattern check; the backend accepts only these. */
const TIMEFRAME_OPTIONS_MIN = [1, 5, 15, 30]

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
  const [refreshMin, setRefreshMin] = useState(1)
  const [expiry, setExpiry] = useState('')
  const [reload, setReload] = useState(0)
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const [loading, setLoading] = useState(true)
  const [lastUpdated, setLastUpdated] = useState(null)
  // Timeframe the shown data was checked on; lags the dropdown until the new response arrives.
  const [checkedTimeframe, setCheckedTimeframe] = useState(null)
  const atmRef = useRef(null)
  const scrolledForExpiry = useRef(null)

  // The dropdown sets both the refresh interval and the chart the pattern is checked on: with
  // 5 minutes the page reloads every 5 minutes and checks Nifty's 5-minute candles.
  // Fetch now, then again every `refreshMin` minutes. Changing the expiry, the interval or
  // pressing Refresh restarts the cycle. The previous data stays on screen while reloading.
  useEffect(() => {
    const controller = new AbortController()
    const params = new URLSearchParams({ timeframe: String(refreshMin) })
    if (expiry) params.set('expiry', expiry)
    const url = `/api/options/nifty/best?${params}`

    const load = () => {
      setLoading(true)
      fetch(url, { signal: controller.signal })
        .then((res) => {
          if (!res.ok) throw new Error(`HTTP ${res.status}`)
          return res.json()
        })
        .then((json) => {
          setData(json)
          setCheckedTimeframe(refreshMin)
          setError(null)
          setLastUpdated(new Date())
        })
        .catch((err) => {
          if (err.name !== 'AbortError') setError(err.message)
        })
        .finally(() => {
          if (!controller.signal.aborted) setLoading(false)
        })
    }

    load()
    const timer = setInterval(load, refreshMin * 60 * 1000)
    return () => {
      controller.abort()
      clearInterval(timer)
    }
  }, [expiry, refreshMin, reload])

  const strikes = data?.strikes ?? []
  const atmStrike = strikes.length
    ? strikes.reduce((best, s) =>
        Math.abs(s.strike - data.underlyingValue) < Math.abs(best.strike - data.underlyingValue) ? s : best,
      ).strike
    : null
  const chartLabel = `${checkedTimeframe ?? refreshMin}-minute`

  // Scroll the at-the-money strike into view on first load and when the expiry changes (the chain
  // has ~130 rows). Auto-refreshes don't scroll, so the view stays where the user left it.
  useEffect(() => {
    if (data && scrolledForExpiry.current !== data.expiry) {
      atmRef.current?.scrollIntoView({ block: 'center' })
      scrolledForExpiry.current = data.expiry
    }
  }, [data])

  return (
    <main className="page">
      <RefreshSelect value={refreshMin} onChange={setRefreshMin} options={TIMEFRAME_OPTIONS_MIN} />
      <h1 className="page-title">Nifty Strikes</h1>

      <div className="strikes-toolbar">
        {data && (
          <>
            <span>
              Nifty <strong>{fmt(data.underlyingValue)}</strong>
            </span>
            <span className="muted small-text">
              NSE data as of {data.timestamp}
              {lastUpdated && ` · checked ${lastUpdated.toLocaleTimeString('en-IN')}`}
            </span>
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
          <p className="banner info">
            Showing near-the-money contracts whose live {chartLabel} premium chart has an ascending
            continuous triangle pattern. Calls are excluded when Nifty's {chartLabel} chart shows an inverted cup
            and handle, a rounded top or a bearish rectangle, and puts are excluded when it shows a cup and handle.
          </p>

          {strikes.length === 0 && (
            <p className="muted">
              No contract within 10 strikes of the money shows an ascending continuous triangle pattern on its{' '}
              {chartLabel} chart right now.
            </p>
          )}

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
