import { useCallback, useEffect, useState } from 'react'
import UnderlyingPanel from './components/UnderlyingPanel.jsx'
import History from './components/History.jsx'

const REFRESH_SECONDS = 15

export default function App() {
  const [config, setConfig] = useState(null)
  const [timeframe, setTimeframe] = useState(null)
  const [breakoutCandles, setBreakoutCandles] = useState(null)
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const [tab, setTab] = useState('live')

  useEffect(() => {
    fetch('/api/config')
      .then((r) => r.json())
      .then((c) => {
        setConfig(c)
        setTimeframe(c.defaultTimeframe)
        setBreakoutCandles(c.defaultBreakoutCandles)
      })
      .catch((e) => setError(e.message))
  }, [])

  const load = useCallback(() => {
    if (!timeframe || !breakoutCandles) return
    fetch(`/api/recommendations?timeframe=${timeframe}&breakoutCandles=${breakoutCandles}`)
      .then((r) => {
        if (!r.ok) throw new Error(`HTTP ${r.status}`)
        return r.json()
      })
      .then((d) => {
        setData(d)
        setError(null)
      })
      .catch((e) => setError(e.message))
  }, [timeframe, breakoutCandles])

  useEffect(() => {
    load()
    const id = setInterval(load, REFRESH_SECONDS * 1000)
    return () => clearInterval(id)
  }, [load])

  return (
    <div className="app">
      <header>
        <h1>Index Option Screener</h1>
        <div className="controls">
          {config?.supportedTimeframes.map((tf) => (
            <button
              key={tf}
              className={tf === timeframe ? 'chip active' : 'chip'}
              onClick={() => setTimeframe(tf)}
            >
              {tf}m
            </button>
          ))}
          <span className="muted">Breakout in last</span>
          {config?.breakoutCandleOptions.map((n) => (
            <button
              key={n}
              className={n === breakoutCandles ? 'chip active' : 'chip'}
              onClick={() => setBreakoutCandles(n)}
            >
              {n} {n === 1 ? 'candle' : 'candles'}
            </button>
          ))}
          <button className="chip" onClick={load}>Refresh</button>
        </div>
      </header>

      <div className="banner">
        Index data is live from Yahoo Finance (may be delayed). Yahoo has no NSE/BSE option quotes, so option
        premiums are modeled with Black-Scholes using India VIX; liquidity, spread and open-interest checks cannot
        be applied. Confirm every price with your broker.
      </div>
      {error && <div className="banner error">Backend error: {error}</div>}

      <nav className="tabs">
        <button className={tab === 'live' ? 'tab active' : 'tab'} onClick={() => setTab('live')}>Live</button>
        <button className={tab === 'history' ? 'tab active' : 'tab'} onClick={() => setTab('history')}>History</button>
        {data && tab === 'live' && (
          <span className="muted asof">
            as of {new Date(data.asOf).toLocaleTimeString()} - tick must be within {data.maxStaleCandles} x {data.timeframe}m
            ({data.maxStaleCandles * data.timeframe * 60}s) - refreshes every {REFRESH_SECONDS}s
          </span>
        )}
      </nav>

      {tab === 'live' && data?.scans.map((s) => <UnderlyingPanel key={s.underlying} scan={s} />)}
      {tab === 'live' && !data && !error && <p className="muted">Loading...</p>}
      {tab === 'history' && <History />}

      <footer className="muted">
        Educational tool. Options can lose 100% of premium. Verify lot sizes, expiries and prices with your broker before trading.
      </footer>
    </div>
  )
}
