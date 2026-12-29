import { useEffect, useState } from 'react'
import LineChart, { CHART_TYPES } from '../components/LineChart.jsx'
import RefreshSelect from '../components/RefreshSelect.jsx'

/** Candle sizes the backend accepts; the dropdown sets both the refresh interval and the candle size. */
const TIMEFRAME_OPTIONS_MIN = [1, 5, 15, 30]

const INDICES = [
  { key: 'nifty', title: 'Nifty' },
  { key: 'banknifty', title: 'Bank Nifty' },
  { key: 'sensex', title: 'Sensex' },
]

const fmt = (n) =>
  Number(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

const EMPTY = { contracts: [], expiry: null, error: null, loaded: false }

/** Near-the-money option contracts of the chosen index; reloaded whenever the index changes. */
function useContracts(indexKey) {
  const [state, setState] = useState(EMPTY)

  useEffect(() => {
    const controller = new AbortController()
    // Drop the previous index's strikes right away so they are never offered for the new index.
    setState(EMPTY)
    fetch(`/api/options/${indexKey}/contracts`, { signal: controller.signal })
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json()
      })
      .then((json) => setState({ contracts: json.contracts, expiry: json.expiry, error: null, loaded: true }))
      .catch((err) => {
        if (err.name !== 'AbortError') setState({ ...EMPTY, error: err.message, loaded: true })
      })
    return () => controller.abort()
  }, [indexKey])

  return state
}

export default function TopCharts() {
  const [timeframe, setTimeframe] = useState(5)
  const [indexKey, setIndexKey] = useState(INDICES[0].key)
  // Identifier of the chosen option contract; empty charts the index itself.
  const [contract, setContract] = useState('')
  const [chartType, setChartType] = useState(CHART_TYPES[0].key)
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const options = useContracts(indexKey)

  useEffect(() => {
    const controller = new AbortController()
    const params = new URLSearchParams({ timeframe: String(timeframe) })
    if (contract) params.set('contract', contract)
    // Clear the old series so a switch never briefly shows the previous chart under the new name.
    setData(null)
    setError(null)

    const load = () =>
      fetch(`/api/options/${indexKey}/chart?${params}`, { signal: controller.signal })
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
    const timer = setInterval(load, timeframe * 60 * 1000)
    return () => {
      controller.abort()
      clearInterval(timer)
    }
  }, [indexKey, timeframe, contract])

  const changeIndex = (key) => {
    setIndexKey(key)
    setContract('')
  }

  const title = INDICES.find((i) => i.key === indexKey).title
  const selected = options.contracts.find((c) => c.identifier === contract)
  const calls = options.contracts.filter((c) => c.side === 'CE')
  const puts = options.contracts.filter((c) => c.side === 'PE')
  const strikeOption = (c) => (
    <option key={c.identifier} value={c.identifier}>
      {c.label}
      {c.atm ? ' (ATM)' : ''} · ₹{fmt(c.lastPrice)}
    </option>
  )

  let note = null
  if (!options.loaded) note = 'Loading strikes…'
  else if (options.error) note = `Strikes unavailable: ${options.error}`
  else if (options.contracts.length === 0) note = 'No NSE option chain for this index'
  else if (options.expiry) note = `Expiry ${options.expiry}`

  const closes = data?.closes ?? []
  const first = closes[0]
  const last = closes[closes.length - 1]
  const up = closes.length > 1 && last >= first

  return (
    <main className="page">
      <RefreshSelect value={timeframe} onChange={setTimeframe} options={TIMEFRAME_OPTIONS_MIN} />
      <h1 className="page-title">Top Charts</h1>

      <section className="column chart-card">
        <div className="chart-select">
          <select value={indexKey} onChange={(e) => changeIndex(e.target.value)} aria-label="Index">
            {INDICES.map(({ key, title: t }) => (
              <option key={key} value={key}>
                {t}
              </option>
            ))}
          </select>
          <select
            value={contract}
            onChange={(e) => setContract(e.target.value)}
            disabled={options.contracts.length === 0}
            aria-label="Strike"
          >
            <option value="">{title} index</option>
            {calls.length > 0 && <optgroup label="Calls (CE)">{calls.map(strikeOption)}</optgroup>}
            {puts.length > 0 && <optgroup label="Puts (PE)">{puts.map(strikeOption)}</optgroup>}
          </select>
          <select value={chartType} onChange={(e) => setChartType(e.target.value)} aria-label="Chart type">
            {CHART_TYPES.map(({ key, label }) => (
              <option key={key} value={key}>
                {label}
              </option>
            ))}
          </select>
          {note && <span className="muted small-text">{note}</span>}
        </div>

        {!data && !error && <p className="muted">Loading…</p>}
        {error && <p className="error">Failed to load: {error}</p>}
        {data && closes.length === 0 && (
          <p className="muted">{selected ? 'No trades yet for this contract.' : `No candles available for ${title}.`}</p>
        )}
        {closes.length > 0 && (
          <>
            <div className="spot">
              <span className="spot-price">{fmt(last)}</span>
              {closes.length > 1 && first !== 0 && (
                <span className={up ? 'chg up' : 'chg down'}>
                  {up ? '▲' : '▼'} {fmt(Math.abs(last - first))} ({fmt(Math.abs(((last - first) / first) * 100))}%)
                </span>
              )}
            </div>
            <p className="muted small">
              {title}
              {selected && (
                <span className={selected.side === 'CE' ? 'chg up' : 'chg down'}> {selected.label}</span>
              )}{' '}
              · {selected ? 'Premium' : 'Index'} · {timeframe}-minute candles · High {fmt(Math.max(...closes))} · Low{' '}
              {fmt(Math.min(...closes))}
            </p>
            {chartType === 'candlestick' && !data.candles?.length && (
              <p className="banner warning">
                The server sent no open/high/low data, so this is drawn as a line. Restart the backend to load the
                candlestick support.
              </p>
            )}
            <LineChart values={closes} candles={data.candles} type={chartType} />
          </>
        )}
      </section>
    </main>
  )
}
