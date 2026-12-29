import { useEffect, useState } from 'react'
import LineChart, { CHART_TYPES, MAX_SIGNAL_LABELS, TREND_COLORS } from '../components/LineChart.jsx'
import RefreshSelect from '../components/RefreshSelect.jsx'
import { ema, signalPanel, TREND_EMA, trendIndicator } from '../utils/trendIndicator.js'
import { tradeLevels } from '../utils/tradeLevels.js'
import { alignInZone, buyingZone, entryRuns, MA_PERIODS, MAX_ENTRY_RUNS, zoneStatus } from '../utils/buyingZone.js'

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

/** How many contract charts are fetched at once while scanning, to stay gentle on NSE. */
const SCAN_PARALLEL = 3

/**
 * Closing prices of every listed contract's premium chart, keyed by contract identifier. Re-scanned on each
 * refresh; the previous index's results are dropped right away. Contracts that fail to load are skipped.
 */
function useContractCloses(indexKey, contracts, timeframe) {
  const [closesById, setClosesById] = useState({})
  const [scanning, setScanning] = useState(false)

  useEffect(() => {
    setClosesById({})
    setScanning(false)
    if (contracts.length === 0) return undefined
    const controller = new AbortController()

    const scan = async () => {
      setScanning(true)
      const queue = [...contracts]
      const worker = async () => {
        while (queue.length && !controller.signal.aborted) {
          const c = queue.shift()
          try {
            const params = new URLSearchParams({ timeframe: String(timeframe), contract: c.identifier })
            const res = await fetch(`/api/options/${indexKey}/chart?${params}`, { signal: controller.signal })
            if (!res.ok) continue
            const json = await res.json()
            if (!controller.signal.aborted) setClosesById((prev) => ({ ...prev, [c.identifier]: json.closes }))
          } catch {
            // Aborted or a failed fetch: leave this contract unmarked.
          }
        }
      }
      await Promise.all(Array.from({ length: SCAN_PARALLEL }, worker))
      if (!controller.signal.aborted) setScanning(false)
    }

    scan()
    const timer = setInterval(scan, timeframe * 60 * 1000)
    return () => {
      controller.abort()
      clearInterval(timer)
    }
  }, [indexKey, contracts, timeframe])

  return { closesById, scanning }
}

/**
 * The index's own candles while an option contract is charted, so the contract's buying zone can be checked against
 * the index at the same times. Null while the index itself is charted.
 */
function useUnderlying(indexKey, timeframe, active) {
  const [underlying, setUnderlying] = useState(null)

  useEffect(() => {
    setUnderlying(null)
    if (!active) return undefined
    const controller = new AbortController()
    const load = () =>
      fetch(`/api/options/${indexKey}/chart?timeframe=${timeframe}`, { signal: controller.signal })
        .then((res) => (res.ok ? res.json() : null))
        .then((json) => json && setUnderlying(json))
        .catch(() => {})
    load()
    const timer = setInterval(load, timeframe * 60 * 1000)
    return () => {
      controller.abort()
      clearInterval(timer)
    }
  }, [indexKey, timeframe, active])

  return underlying
}

export default function TopCharts() {
  const [timeframe, setTimeframe] = useState(5)
  const [indexKey, setIndexKey] = useState(INDICES[0].key)
  // Identifier of the chosen option contract; empty charts the index itself.
  const [contract, setContract] = useState('')
  const [chartType, setChartType] = useState(CHART_TYPES[0].key)
  // Moving-average period of the buying zone; 0 hides it.
  const [maPeriod, setMaPeriod] = useState(20)
  // Trend + QQE indicator with its signal panel.
  const [showTrend, setShowTrend] = useState(true)
  // Plain 11 EMA overlay, independent of the trend indicator.
  const [showEma, setShowEma] = useState(false)
  // Stop loss and 3 targets: 'auto' follows the trend, or a fixed long/short side; 'off' hides them.
  const [levelsMode, setLevelsMode] = useState('auto')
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
      {inZoneNow.has(c.identifier) ? '● ' : ''}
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
  const zone = maPeriod > 0 && closes.length > 0 ? buyingZone(closes, maPeriod) : null
  const status = zone ? zoneStatus(zone, closes[closes.length - 1]) : null

  // Entry points need the strike and the index to agree: the premium in its buying zone while the index is in its
  // own zone in the direction that helps that side (rising for calls, falling for puts). On the index chart the
  // index's own zone is enough.
  const underlying = useUnderlying(indexKey, timeframe, Boolean(contract) && maPeriod > 0)
  const niftyDirection = selected?.side === 'PE' ? 'down' : 'up'
  let gate = null
  let gateReady = !contract
  const candleTimes = data?.candles?.map((c) => c.time)
  // Candles from a backend that predates candle times can't be matched to the index's candles.
  const hasTimes =
    Boolean(candleTimes?.length) &&
    candleTimes.every(Number.isFinite) &&
    Boolean(underlying?.candles?.length) &&
    underlying.candles.every((c) => Number.isFinite(c.time))
  const timesMissing = Boolean(contract) && Boolean(data?.candles?.length) && !candleTimes.every(Number.isFinite)
  if (zone && contract && hasTimes && candleTimes.length === closes.length) {
    const uZone = buyingZone(underlying.closes, maPeriod, niftyDirection)
    gate = alignInZone(candleTimes, underlying.candles.map((c) => c.time), uZone)
    gateReady = true
  }
  const allRuns = zone && gateReady && !timesMissing ? entryRuns(zone, gate) : []
  const runs = allRuns.slice(-MAX_ENTRY_RUNS)
  const entryNow = runs.length > 0 && runs[runs.length - 1][1] === closes.length - 1
  const lastRun = runs[runs.length - 1]
  const entryRange =
    lastRun && zone
      ? [Math.min(...zone.slice(lastRun[0], lastRun[1] + 1).map((z) => z.lower)),
         Math.max(...zone.slice(lastRun[0], lastRun[1] + 1).map((z) => z.upper))]
      : null
  const priceText = (v) => `${selected ? '₹' : ''}${fmt(v)}`
  const entryText = timesMissing
    ? 'cannot be matched to the index yet: restart the backend so candles carry their times.'
    : !gateReady
    ? `checking ${title} at the same candle times…`
    : entryNow
      ? `entry zone is open now, ${priceText(entryRange[0])}–${priceText(entryRange[1])}.`
      : runs.length
        ? `none open now. The last one was ${priceText(entryRange[0])}–${priceText(entryRange[1])}.`
        : 'none in this window.'
  const uLast = underlying?.closes?.length
    ? buyingZone(underlying.closes, maPeriod, niftyDirection).at(-1)
    : null
  const indexNowText = uLast?.inZone
    ? `${title} is in its zone now.`
    : uLast?.trending
      ? `${title} trend agrees, but its price is outside the zone.`
      : `${title}'s average is not ${niftyDirection === 'up' ? 'rising' : 'falling'}.`
  const { closesById, scanning } = useContractCloses(indexKey, options.contracts, timeframe)
  // Contracts whose latest candle is inside the buying zone right now.
  const inZoneNow = new Set()
  let scanned = 0
  if (maPeriod > 0) {
    for (const c of options.contracts) {
      const cl = closesById[c.identifier]
      if (!cl) continue
      scanned += 1
      const z = buyingZone(cl, maPeriod)
      if (z[z.length - 1]?.inZone) inZoneNow.add(c.identifier)
    }
  }
  const zoneContracts = options.contracts.filter((c) => inZoneNow.has(c.identifier))
  const indicator = showTrend && closes.length > 1 ? trendIndicator(closes) : null
  const emaLine = showEma && closes.length > 1 ? ema(closes, TREND_EMA) : null
  // Buying an option is always long the premium. On the index chart 'auto' follows the trend indicator's state,
  // going short only on a confirmed bearish trend.
  const autoDirection = selected
    ? 'long'
    : (indicator ?? (closes.length > 1 ? trendIndicator(closes) : null))?.state.at(-1) === 'bear'
      ? 'short'
      : 'long'
  // Buying a call or a put profits when its premium rises, so a contract is never planned as a short. A 'short'
  // choice made on the index therefore falls back to auto (long) as soon as a contract is picked.
  const effectiveLevelsMode = selected && levelsMode === 'short' ? 'auto' : levelsMode
  const levelDirection = effectiveLevelsMode === 'auto' ? autoDirection : effectiveLevelsMode
  const levels = effectiveLevelsMode !== 'off' && closes.length > 2 ? tradeLevels(closes, data?.candles, levelDirection, 0.05) : null
  const panel = indicator ? signalPanel(indicator, closes, selected ? selected.side : 'index') : null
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
          <select value={maPeriod} onChange={(e) => setMaPeriod(Number(e.target.value))} aria-label="Buying zone">
            <option value={0}>Buying zone: off</option>
            {MA_PERIODS.map((p) => (
              <option key={p} value={p}>
                Buying zone: {p} MA
              </option>
            ))}
          </select>
          <select value={showTrend ? 'on' : 'off'} onChange={(e) => setShowTrend(e.target.value === 'on')} aria-label="Indicator">
            <option value="on">Indicator: Trend + QQE</option>
            <option value="off">Indicator: off</option>
          </select>
          <select value={showEma ? 'on' : 'off'} onChange={(e) => setShowEma(e.target.value === 'on')} aria-label="EMA">
            <option value="off">EMA: off</option>
            <option value="on">EMA: {TREND_EMA}</option>
          </select>
          <select value={effectiveLevelsMode} onChange={(e) => setLevelsMode(e.target.value)} aria-label="Stop loss and targets">
            <option value="auto">SL + targets: auto</option>
            <option value="long">SL + targets: long</option>
            <option value="short" disabled={Boolean(selected)}>
              SL + targets: short{selected ? ' (index only)' : ''}
            </option>
            <option value="off">SL + targets: off</option>
          </select>
          {note && <span className="muted small-text">{note}</span>}
        </div>

        {maPeriod > 0 && options.contracts.length > 0 && (
          <div className="zone-strikes">
            <span className="small-text">
              <strong>In buying zone now ({maPeriod} MA):</strong>
            </span>
            {zoneContracts.map((c) => (
              <button
                key={c.identifier}
                type="button"
                className={`zone-chip ${c.side === 'CE' ? 'up' : 'down'}${c.identifier === contract ? ' active' : ''}`}
                onClick={() => setContract(c.identifier)}
                title={`Chart ${c.label} premium`}
              >
                {c.label}
                {c.atm ? ' (ATM)' : ''} · ₹{fmt(c.lastPrice)}
              </button>
            ))}
            {zoneContracts.length === 0 && (
              <span className="muted small-text">
                {scanning && scanned === 0
                  ? 'scanning strikes…'
                  : `none of ${scanned} strikes checked${scanning ? ' so far' : ''}`}
              </span>
            )}
            {zoneContracts.length > 0 && scanning && (
              <span className="muted small-text">
                scanning… {scanned}/{options.contracts.length}
              </span>
            )}
          </div>
        )}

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
            <LineChart values={closes} candles={data.candles} type={chartType} zone={zone} entries={runs} indicator={indicator} emaLine={emaLine} emaPeriod={TREND_EMA} levels={levels} viewKey={`${indexKey}|${contract}|${timeframe}`} />
            {levels && (
              <div className="signal-panel">
                <div className="signal-row">
                  <span className="signal-key">Trade plan</span>
                  <strong className={levels.direction === 'long' ? 'chg up' : 'chg down'}>
                    {levels.direction === 'long' ? (selected ? `Buy ${selected.label}` : 'Long') : 'Short'}
                  </strong>
                  <span className="muted small-text">
                    {effectiveLevelsMode === 'auto'
                      ? selected
                        ? 'Option buying is always long the premium.'
                        : `Auto: ${levels.direction === 'short' ? 'trend is bearish' : 'trend is not bearish'}.`
                      : 'Side chosen manually.'}
                  </span>
                </div>
                <table className="levels-table">
                  <thead>
                    <tr>
                      <th>Level</th>
                      <th>Price</th>
                      <th>From entry</th>
                      <th>Reward:risk</th>
                    </tr>
                  </thead>
                  <tbody>
                    {levels.targets
                      .slice()
                      .reverse()
                      .map((t) => (
                        <tr key={t.label}>
                          <td className="chg up">{t.label}</td>
                          <td>{fmt(t.price)}</td>
                          <td className="chg up">
                            {fmt(t.price - levels.entry)} ({t.pct >= 0 ? '+' : ''}
                            {fmt(t.pct)}%)
                          </td>
                          <td>{t.multiple}:1</td>
                        </tr>
                      ))}
                    <tr>
                      <td>
                        <strong>Entry</strong>
                      </td>
                      <td>
                        <strong>{fmt(levels.entry)}</strong>
                      </td>
                      <td>—</td>
                      <td>—</td>
                    </tr>
                    <tr>
                      <td className="chg down">Stop loss</td>
                      <td>{fmt(levels.stop)}</td>
                      <td className="chg down">
                        {fmt(levels.stop - levels.entry)} ({levels.direction === 'long' ? '-' : '+'}
                        {fmt(levels.riskPct)}%)
                      </td>
                      <td>—</td>
                    </tr>
                  </tbody>
                </table>
                <p className="muted small-text">
                  Entry is the latest close. The stop sits beyond the swing {levels.direction === 'long' ? 'low' : 'high'} of the last 10
                  candles, kept between 1 and 3 average candle ranges away; targets are 1, 2 and 3 times that risk. Levels
                  move with every new candle. A rule of thumb, not investment advice.
                </p>
              </div>
            )}
            {showTrend && (
              <div className="signal-panel">
                {panel ? (
                  <>
                    <div className="signal-row">
                      <span className="signal-key">Trend</span>
                      <span className="signal-badge" style={{ background: TREND_COLORS[panel.state] }}>
                        {panel.stateLabel}
                      </span>
                      {panel.pending && <span className="muted small-text">{panel.pending}</span>}
                    </div>
                    <div className="signal-row">
                      <span className="signal-key">Buyers</span>
                      <span>{panel.buyers}</span>
                    </div>
                    <div className="signal-row">
                      <span className="signal-key">Momentum</span>
                      <span>
                        {panel.momentum == null
                          ? 'warming up'
                          : panel.momentum === 'bull'
                            ? 'Bullish (both QQE engines + Bollinger)'
                            : panel.momentum === 'bear'
                              ? 'Bearish (both QQE engines + Bollinger)'
                              : 'Neutral (filters disagree)'}
                      </span>
                    </div>
                    <div className="signal-row">
                      <span className="signal-key">Signal</span>
                      <span>
                        {panel.active
                          ? `${panel.active.type === 'buy' ? 'BUY' : 'SELL'} fired this move; no repeats until the trend resets.`
                          : 'No signal live.'}
                      </span>
                    </div>
                    <div className="signal-row">
                      <span className="signal-key">Action</span>
                      <strong>{panel.action}</strong>
                    </div>
                  </>
                ) : (
                  <span className="muted small-text">Trend indicator needs about 80 candles of history.</span>
                )}
                <p className="muted small-text">
                  Line: 11 EMA coloured by RSI (green bullish, blue recovery, red bearish), switching only after 2
                  confirming bars. Signals need the trend and both QQE engines plus the Bollinger filter to agree,
                  once per move.
                  {indicator && indicator.signals.length > MAX_SIGNAL_LABELS &&
                    ` Only the latest ${MAX_SIGNAL_LABELS} of ${indicator.signals.length} signals are labelled.`}{' '}
                  A rule of thumb, not investment advice.
                </p>
              </div>
            )}
            {zone && (
              <p className={entryNow ? 'banner info' : 'small-text'}>
                <strong>Entry points:</strong> {entryText}{' '}
                <span className="muted">
                  {selected
                    ? `Orange boxes mark candles where the ${selected.label} premium was in its ${maPeriod} MA buying zone while ${title} was in its own zone on a ${niftyDirection === 'up' ? 'rising' : 'falling'} average.`
                    : `Orange boxes mark runs of candles that closed in the ${maPeriod} MA buying zone.`}
                  {allRuns.length > runs.length && ` Only the latest ${MAX_ENTRY_RUNS} of ${allRuns.length} are drawn.`}
                </span>
                {selected && uLast && (
                  <span className="muted"> {indexNowText}</span>
                )}
              </p>
            )}
            {zone && (
              <p className={status.inZone ? 'banner info' : 'muted small-text'}>
                <strong>Buying zone ({maPeriod} MA):</strong> {status.text}
                <span className="muted small-text">
                  {' '}
                  The shaded band is the {maPeriod}-candle average ± half a standard deviation, shown only while the
                  average is rising. Blue columns and dots mark candles that closed inside it. A rule of thumb, not investment advice.
                </span>
              </p>
            )}
          </>
        )}
      </section>
    </main>
  )
}
