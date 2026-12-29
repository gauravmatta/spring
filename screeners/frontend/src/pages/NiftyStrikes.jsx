import { useEffect, useRef, useState } from 'react'
import RefreshSelect from '../components/RefreshSelect.jsx'

/** Candle sizes Yahoo serves for the pattern check; the backend accepts only these. */
const TIMEFRAME_OPTIONS_MIN = [1, 5, 15, 30]

/** Bearish Nifty patterns rule out calls; shown on the left. `id` is what the backend's `patterns` param expects. */
const BEARISH_PATTERNS = [
  { id: 'invertedCup', label: 'Inverted cup and handle' },
  { id: 'roundedTop', label: 'Rounded top' },
  { id: 'rectangle', label: 'Bearish rectangle' },
]

/** Bullish Nifty patterns rule out puts; shown on the right. */
const BULLISH_PATTERNS = [
  { id: 'cupAndHandle', label: 'Cup and handle' },
  { id: 'triangleBottom', label: 'Triangle bottom' },
]

const ALL_PATTERN_IDS = [...BEARISH_PATTERNS, ...BULLISH_PATTERNS].map((p) => p.id)

/** A titled list of pattern checkboxes. */
function PatternPanel({ title, hint, patterns, selected, onToggle, className, children }) {
  return (
    <fieldset className={`pattern-panel ${className}`}>
      <legend>{title}</legend>
      <p className="muted small-text">{hint}</p>
      {patterns.map((p) => (
        <label key={p.id} className="pattern-option">
          <input type="checkbox" checked={selected.has(p.id)} onChange={() => onToggle(p.id)} /> {p.label}
        </label>
      ))}
      {children}
    </fieldset>
  )
}

const fmt = (n, digits = 2) =>
  Number(n).toLocaleString('en-IN', { minimumFractionDigits: digits, maximumFractionDigits: digits })

const fmtInt = (n) => Number(n).toLocaleString('en-IN')

/** One cell of a call/put leg; a missing leg (filtered out) shows a dash. */
function LegCell({ leg, render }) {
  return <td className="num">{leg ? render(leg) : <span className="muted">—</span>}</td>
}

function Ltp({ leg }) {
  // NSE reports a last price of 0 for contracts that haven't traded (typically far from the money).
  // Show the bid/ask midpoint when both sides are quoted, otherwise a dash, instead of a misleading 0.
  if (!(leg.lastPrice > 0)) {
    if (leg.bidPrice > 0 && leg.askPrice > 0) {
      return (
        <span className="muted" title="No trade yet: midpoint of bid and ask">
          {fmt((leg.bidPrice + leg.askPrice) / 2)}
        </span>
      )
    }
    return <span className="muted" title="No trade or quote yet">—</span>
  }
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
  // Nifty chart patterns the user wants applied; none until they tick one, so the page opens on the whole chain.
  const [selected, setSelected] = useState(() => new Set())
  // Whether each contract's own premium chart must show an ascending continuous triangle; off by default.
  const [triangle, setTriangle] = useState(false)
  const atmRef = useRef(null)
  const scrolledForExpiry = useRef(null)

  const togglePattern = (id) =>
    setSelected((prev) => {
      const next = new Set(prev)
      if (!next.delete(id)) next.add(id)
      return next
    })
  // Stable string so the fetch effect re-runs only when the selection actually changes.
  const patternsParam = ALL_PATTERN_IDS.filter((id) => selected.has(id)).join(',')

  // The dropdown sets both the refresh interval and the chart the pattern is checked on: with
  // 5 minutes the page reloads every 5 minutes and checks Nifty's 5-minute candles.
  // Fetch now, then again every `refreshMin` minutes. Changing the expiry, the interval or
  // pressing Refresh restarts the cycle. The previous data stays on screen while reloading.
  useEffect(() => {
    const controller = new AbortController()
    // An empty `patterns` value tells the backend to apply none of them.
    const params = new URLSearchParams({
      timeframe: String(refreshMin),
      patterns: patternsParam,
      triangle: String(triangle),
    })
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
  }, [expiry, refreshMin, reload, patternsParam, triangle])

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
      <h1 className="page-title">Strikes</h1>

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
            {triangle
              ? `Showing near-the-money contracts whose live ${chartLabel} premium chart has an ascending continuous triangle pattern.`
              : 'Showing the whole option chain for this expiry.'}{' '}
            Calls are excluded when Nifty's {chartLabel} chart shows a selected bearish pattern, and puts are
            excluded when it shows a selected bullish pattern. Untick a pattern, or the Ascending Continuous Triangle, to stop
            using it.
          </p>

          {strikes.length === 0 && (
            <p className="muted">
              {triangle
                ? `No contract within 10 strikes of the money shows an ascending continuous triangle pattern on its ${chartLabel} chart right now.`
                : 'No contracts are left after the selected Nifty patterns were applied.'}
            </p>
          )}

          <div className="strikes-layout">
          <PatternPanel
            className="pattern-left"
            title="Bearish patterns"
            hint="Rule out calls"
            patterns={BEARISH_PATTERNS}
            selected={selected}
            onToggle={togglePattern}
          />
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
          <PatternPanel
            className="pattern-right"
            title="Bullish patterns"
            hint="Rule out puts"
            patterns={BULLISH_PATTERNS}
            selected={selected}
            onToggle={togglePattern}
          >
            <label className="pattern-option">
              <input type="checkbox" checked={triangle} onChange={(e) => setTriangle(e.target.checked)} /> Ascending
              Continuous Triangle
            </label>
          </PatternPanel>
          </div>
        </>
      )}
    </main>
  )
}
