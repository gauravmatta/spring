import { useEffect, useState } from 'react'
import RefreshSelect from '../components/RefreshSelect.jsx'

/** Candle sizes the backend accepts; the dropdown sets both the refresh interval and the chart checked. */
const TIMEFRAME_OPTIONS_MIN = [1, 5, 15, 30]

/** Minutes before the 15:30 close after which no new entries are suggested. */
const CUTOFF_OPTIONS_MIN = [0, 15, 30, 45, 60]

/** How many of the latest candles the breakout may be on; the backend accepts 1 to 3. */
const BREAKOUT_OPTIONS = [1, 2, 3]

const fmt = (n, digits = 2) =>
  Number(n).toLocaleString('en-IN', { minimumFractionDigits: digits, maximumFractionDigits: digits })

const fmtInt = (n) => Number(n).toLocaleString('en-IN')

const num = (n) => Number(n).toLocaleString('en-IN', { maximumFractionDigits: 2 })

/** The checks every pick passed, with the thresholds the backend actually applied. */
function Rules({ rules: r }) {
  return (
    <details className="rules">
      <summary>What makes a contract buyable</summary>
      <ol>
        <li>
          NSE is open (weekdays 09:15–15:30 IST) and it is not the last {r.cutoffMinutes} minutes of the session.
        </li>
        <li>The contract's latest premium tick is no older than {r.maxTickAgeCandles} candles.</li>
        <li>
          Its premium chart shows an ascending triangle that broke out above resistance{' '}
          {r.breakoutWithinCandles > 1
            ? `on one of the last ${r.breakoutWithinCandles} candles, with every close since still above it`
            : 'on the latest candle'}
          .
        </li>
        <li>
          The close has used at most {num(r.maxMovePct)}% of the move to the target (target = resistance + triangle
          height).
        </li>
        <li>
          Liquid and cheap to trade: volume ≥ {fmtInt(r.minVolume)}, open interest ≥ {fmtInt(r.minOpenInterest)}, a
          bid and an ask, spread ≤ {num(r.maxSpreadPct)}%, premium ≥ ₹{num(r.minPremium)}.
        </li>
        <li>Nifty's own chart agrees: calls are dropped on a bearish pattern, puts on a bullish one.</li>
        <li>Reward:risk ≥ {num(r.minRewardRisk)}, buying at the ask with the stop-loss at the broken resistance.</li>
      </ol>
      <p className="muted small-text">
        Score (0–100) weighs reward:risk {num(r.weightRewardRisk)}%, liquidity {num(r.weightLiquidity)}%, spread{' '}
        {num(r.weightSpread)}% and how little of the move is used {num(r.weightExtension)}%, each relative to the
        other contracts that passed. Not investment advice.
      </p>
    </details>
  )
}

export default function BuyableNow() {
  const [refreshMin, setRefreshMin] = useState(5)
  const [cutoff, setCutoff] = useState(15)
  const [breakout, setBreakout] = useState(1)
  const [reload, setReload] = useState(0)
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const [loading, setLoading] = useState(true)
  const [lastUpdated, setLastUpdated] = useState(null)

  // Fetch now, then every `refreshMin` minutes. The previous result stays on screen while reloading.
  useEffect(() => {
    const controller = new AbortController()
    const params = new URLSearchParams({
      timeframe: String(refreshMin),
      cutoff: String(cutoff),
      breakout: String(breakout),
    })
    const url = `/api/options/nifty/buyable-now?${params}`

    const load = () => {
      setLoading(true)
      fetch(url, { signal: controller.signal })
        .then((res) => {
          if (!res.ok) throw new Error(`HTTP ${res.status}`)
          return res.json()
        })
        .then((json) => {
          setData(json)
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
  }, [refreshMin, cutoff, breakout, reload])

  const picks = data?.picks ?? []
  const rejections = Object.entries(data?.rejections ?? {})

  return (
    <main className="page">
      <RefreshSelect value={refreshMin} onChange={setRefreshMin} options={TIMEFRAME_OPTIONS_MIN} />
      <h1 className="page-title">Buyable Now</h1>

      <div className="strikes-toolbar">
        {data?.underlyingValue != null && (
          <span>
            Nifty <strong>{fmt(data.underlyingValue)}</strong>
            {data.expiry && <span className="muted small-text"> · expiry {data.expiry}</span>}
          </span>
        )}
        {data && (
          <span className="muted small-text">
            Checked {data.asOf} IST on {data.timeframe}-minute candles
            {lastUpdated && ` · loaded ${lastUpdated.toLocaleTimeString('en-IN')}`}
          </span>
        )}
        <label>
          No entries in last{' '}
          <select value={cutoff} onChange={(e) => setCutoff(Number(e.target.value))}>
            {CUTOFF_OPTIONS_MIN.map((m) => (
              <option key={m} value={m}>
                {m} min
              </option>
            ))}
          </select>
        </label>
        <label>
          Breakout on last{' '}
          <select value={breakout} onChange={(e) => setBreakout(Number(e.target.value))}>
            {BREAKOUT_OPTIONS.map((n) => (
              <option key={n} value={n}>
                {n} {n === 1 ? 'candle' : 'candles'}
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
          <p className={data.marketOpen ? 'banner info' : 'banner warning'}>{data.message}</p>

          {picks.length > 0 && (
            <div className="chain-wrapper">
              <table className="chain picks">
                <thead>
                  <tr>
                    <th className="num">#</th>
                    <th>Contract</th>
                    <th className="num">Entry (ask)</th>
                    <th className="num">Stop-loss</th>
                    <th className="num">Target</th>
                    <th className="num">Reward:risk</th>
                    <th className="num">LTP</th>
                    <th className="num">Spread</th>
                    <th className="num">Move used</th>
                    <th className="num">Volume</th>
                    <th className="num">OI</th>
                    <th className="num">Breakout</th>
                    <th className="num">Last tick</th>
                    <th className="num">Score</th>
                  </tr>
                </thead>
                <tbody>
                  {picks.map((p, i) => (
                    <tr key={p.identifier}>
                      <td className="num">{i + 1}</td>
                      <td>
                        <strong>{fmtInt(p.strike)}</strong>{' '}
                        <span className={p.side === 'CE' ? 'chg up' : 'chg down'}>{p.side}</span>
                      </td>
                      <td className="num">
                        <strong>{fmt(p.entry)}</strong>
                      </td>
                      <td className="num chg down">{fmt(p.stopLoss)}</td>
                      <td className="num chg up">{fmt(p.target)}</td>
                      <td className="num">{fmt(p.rewardRisk)}</td>
                      <td className="num">{fmt(p.lastPrice)}</td>
                      <td className="num">{fmt(p.spreadPct)}%</td>
                      <td className="num">{fmt(p.movePct, 0)}%</td>
                      <td className="num">{fmtInt(p.volume)}</td>
                      <td className="num">{fmtInt(p.openInterest)}</td>
                      <td className="num">
                        {p.breakoutCandlesAgo === 1 ? 'Latest candle' : `${p.breakoutCandlesAgo} candles ago`}
                      </td>
                      <td className="num">{p.lastTickTime}</td>
                      <td className="num">{fmt(p.score, 1)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {data.marketOpen && rejections.length > 0 && (
            <details className="rejections">
              <summary>
                Why the other {data.checked - picks.length} of {data.checked} contracts near the money were dropped
              </summary>
              <ul>
                {rejections.map(([reason, count]) => (
                  <li key={reason}>
                    {reason}: <strong>{count}</strong>
                  </li>
                ))}
              </ul>
            </details>
          )}

          {data.rules && <Rules rules={data.rules} />}
        </>
      )}
    </main>
  )
}
