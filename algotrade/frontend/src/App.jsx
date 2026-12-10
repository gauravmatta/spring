import { useCallback, useEffect, useState } from 'react'
import UnderlyingPanel from './components/UnderlyingPanel.jsx'
import History from './components/History.jsx'

const REFRESH_SECONDS = 15

export default function App() {
  const [config, setConfig] = useState(null)
  const [timeframe, setTimeframe] = useState(null)
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const [tab, setTab] = useState('live')
  const [ft, setFt] = useState(null)

  useEffect(() => {
    fetch('/api/config')
      .then((r) => r.json())
      .then((c) => {
        setConfig(c)
        setTimeframe(c.defaultTimeframe)
      })
      .catch((e) => setError(e.message))
  }, [])

  const load = useCallback(() => {
    if (!timeframe) return
    fetch(`/api/recommendations?timeframe=${timeframe}`)
      .then((r) => {
        if (!r.ok) throw new Error(`HTTP ${r.status}`)
        return r.json()
      })
      .then((d) => {
        setData(d)
        setError(null)
      })
      .catch((e) => setError(e.message))
  }, [timeframe])

  useEffect(() => {
    if (config?.dataSource !== 'flattrade') return undefined
    const check = () => fetch('/api/flattrade/status').then((r) => r.json()).then(setFt).catch(() => {})
    check()
    const id = setInterval(check, 30000)
    return () => clearInterval(id)
  }, [config])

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
          <button className="chip" onClick={load}>Refresh</button>
        </div>
      </header>

      {data?.dataSource === 'simulated' && (
        <div className="banner">
          Simulated market data - demonstration signals only, not tradable prices.
        </div>
      )}
      {data?.dataSource === 'flattrade' && (
        <div className="banner ok">
          Live exchange quotes via Flattrade (bid/ask, volume, last trade time).
          {ft && !ft.active && (
            <>
              {' '}Not logged in today:{' '}
              {ft.loginUrl ? <a href={ft.loginUrl} target="_blank" rel="noreferrer">log in to Flattrade</a> : ft.error}
            </>
          )}
        </div>
      )}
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
