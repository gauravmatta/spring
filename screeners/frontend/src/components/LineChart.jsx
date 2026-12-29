import { useEffect, useId, useRef, useState } from 'react'

const PAD = { top: 10, right: 76, bottom: 26, left: 8 }

/** Chart types; candlestick also needs each candle's open, high and low (`candles`). */
export const CHART_TYPES = [
  { key: 'line', label: 'Line' },
  { key: 'candlestick', label: 'Candlestick' },
  { key: 'area', label: 'Area' },
  { key: 'step', label: 'Step' },
  { key: 'bar', label: 'Bar' },
  { key: 'dots', label: 'Dots' },
]

/** Only the latest signals get a BUY/SELL label; a month of candles would otherwise be a wall of labels. */
export const MAX_SIGNAL_LABELS = 8

/** Trend-line colours by state: green bullish, blue recovery, red bearish. */
export const TREND_COLORS = { bull: '#1a8f4c', recovery: '#1f6fd6', bear: '#d23f3f' }

const UP = '#1a8f4c'
const DOWN = '#d23f3f'
const PRICE_GRID_LINES = 6
const TIME_LABELS = 6

/** The chart can't be zoomed in past this many candles on screen. */
const MIN_VISIBLE = 12

/** How much the + and - buttons change the number of visible candles. */
const ZOOM_STEP = 1.6

const fmt = (n) =>
  Number(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

/** Candle start time in IST; with `withDate` the day and month are included. */
const fmtTime = (sec, withDate) =>
  new Date(sec * 1000).toLocaleString('en-IN', {
    timeZone: 'Asia/Kolkata',
    ...(withDate ? { day: '2-digit', month: 'short' } : {}),
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  })

const istDay = (sec) => new Date(sec * 1000).toLocaleDateString('en-IN', { timeZone: 'Asia/Kolkata' })

/**
 * Dependency-free SVG price chart that fills its container, with a crosshair: hovering shows the price at the
 * cursor on the price axis, the candle's time on the time axis, and that candle's values above the chart.
 */
/** Colour of the plain EMA overlay; distinct from the trend line's green/blue/red and the MA's dashed blue. */
export const EMA_COLOR = '#8e44ad'

export default function LineChart({
  values,
  candles,
  type = 'line',
  zone = null,
  entries = null,
  indicator = null,
  emaLine = null,
  emaPeriod = 11,
  levels = null,
  viewKey = '',
}) {
  const wrapRef = useRef(null)
  const [width, setWidth] = useState(640)
  // Hovered candle index and the cursor's height inside the chart; null when the cursor is outside it.
  const [hover, setHover] = useState(null)
  // Zoom window as { span, fromEnd }: how many candles are shown and how far the right edge sits from the latest
  // candle. Counting from the end keeps the view where it is when a new candle arrives. null shows everything.
  const [view, setView] = useState(null)

  // A different chart (index, strike, candle size) starts fully zoomed out.
  useEffect(() => {
    setView(null)
  }, [viewKey])

  const n = values?.length ?? 0
  const full = Math.max(1, n - 1)
  const minSpan = Math.min(MIN_VISIBLE, full)
  let lo = 0
  let hi = full
  if (view && n >= 2) {
    const span = Math.min(full, Math.max(minSpan, view.span))
    hi = Math.min(full, Math.max(span, full - view.fromEnd))
    lo = hi - span
  }
  /** Show candles lo..hi (float indices); the width is limited to [minSpan, everything] and the edges to the data. */
  const setWindow = (nlo, nhi) => {
    const span = Math.min(full, Math.max(minSpan, nhi - nlo))
    if (span >= full - 1e-6) return setView(null)
    const right = Math.min(full, Math.max(span, nhi))
    return setView({ span, fromEnd: full - right })
  }

  useEffect(() => {
    const el = wrapRef.current
    if (!el || typeof ResizeObserver === 'undefined') return undefined
    const ro = new ResizeObserver(([entry]) => setWidth(Math.max(280, Math.round(entry.contentRect.width))))
    ro.observe(el)
    return () => ro.disconnect()
  }, [])

  return (
    <div ref={wrapRef} className="chart-wrap">
      {!values || values.length < 2 ? (
        <p className="muted">Not enough candles to draw a chart.</p>
      ) : (
        <Chart
          width={width}
          values={values}
          candles={candles}
          type={type}
          zone={zone}
          entries={entries}
          indicator={indicator}
          emaLine={emaLine}
          emaPeriod={emaPeriod}
          levels={levels}
          hover={hover}
          setHover={setHover}
          lo={lo}
          hi={hi}
          full={full}
          minSpan={minSpan}
          zoomed={view != null}
          setWindow={setWindow}
        />
      )}
    </div>
  )
}

function Chart({
  width: W,
  values,
  candles,
  type,
  zone,
  entries,
  indicator,
  emaLine,
  emaPeriod,
  levels,
  hover,
  setHover,
  lo,
  hi,
  full,
  minSpan,
  zoomed,
  setWindow,
}) {
  const H = Math.round(Math.min(440, Math.max(280, W * 0.52)))
  const n = values.length
  const clipId = `clip${useId().replace(/[^a-zA-Z0-9]/g, '')}`
  const svgRef = useRef(null)
  const live = useRef({})
  const pointers = useRef(new Map())
  const drag = useRef(null)
  const pinch = useRef(null)
  const [dragging, setDragging] = useState(false)
  const pinned = hi >= full - 1e-6

  /** Change the number of visible candles by `factor`, keeping the candle at `frac` (0 left .. 1 right) in place. */
  const zoomBy = (factor, frac) => {
    const span = hi - lo
    const nspan = Math.min(full, Math.max(minSpan, span * factor))
    const anchor = lo + frac * span
    const nlo = anchor - frac * nspan
    setWindow(nlo, nlo + nspan)
  }
  live.current = { W, lo, hi, zoomBy }

  // React's onWheel is passive and can't stop the page from scrolling, so the wheel listener is added by hand.
  useEffect(() => {
    const el = svgRef.current
    if (!el) return undefined
    const onWheel = (e) => {
      const L = live.current
      e.preventDefault()
      const rect = el.getBoundingClientRect()
      const px = ((e.clientX - rect.left) * L.W) / rect.width
      const frac = Math.min(1, Math.max(0, (px - PAD.left) / (L.W - PAD.left - PAD.right)))
      L.zoomBy(Math.exp(e.deltaY * (e.deltaMode === 1 ? 0.05 : 0.0015)), frac)
    }
    el.addEventListener('wheel', onWheel, { passive: false })
    return () => el.removeEventListener('wheel', onWheel)
  }, [])
  const bars = candles?.length === n ? candles : null
  const ohlc = type === 'candlestick' ? bars : null
  const times = bars && bars.every((c) => Number.isFinite(c.time)) ? bars.map((c) => c.time) : null
  // Only the candles on screen decide the price scale and whether the time labels need dates.
  const iLo = Math.max(0, Math.floor(lo))
  const iHi = Math.min(n - 1, Math.ceil(hi))
  const multiDay = times ? istDay(times[iLo]) !== istDay(times[iHi]) : false

  // Candlesticks span each candle's full high–low range, so scale the axis to that rather than to closes.
  // A little headroom keeps the extremes off the frame, as trading charts do.
  // Trade levels (stop and targets) stretch the scale so every one of them is on the chart.
  // Once zoomed in, the scale fits what is on screen, so levels outside it are pinned to the edge with an arrow.
  const levelPrices = levels && !zoomed ? [levels.stop, ...levels.targets.map((t) => t.price)] : []
  const visBars = ohlc ? ohlc.slice(iLo, iHi + 1) : null
  const visVals = values.slice(iLo, iHi + 1)
  const rawMin = Math.min(visBars ? Math.min(...visBars.map((c) => c.low)) : Math.min(...visVals), ...levelPrices)
  const rawMax = Math.max(visBars ? Math.max(...visBars.map((c) => c.high)) : Math.max(...visVals), ...levelPrices)
  const headroom = (rawMax - rawMin || Math.abs(rawMax) * 0.01 || 1) * 0.06
  const min = rawMin - headroom
  const max = rawMax + headroom
  const span = max - min
  const innerW = W - PAD.left - PAD.right
  const innerH = H - PAD.top - PAD.bottom
  const baseline = H - PAD.bottom
  const plotRight = W - PAD.right
  const x = (i) => PAD.left + ((i - lo) / (hi - lo)) * innerW
  const y = (v) => PAD.top + (1 - (v - min) / span) * innerH
  const yc = (v) => Math.min(baseline, Math.max(PAD.top, y(v)))
  const priceAt = (py) => min + (1 - (py - PAD.top) / innerH) * span

  const lastClose = values[n - 1]
  const color = lastClose >= values[0] ? UP : DOWN
  const pts = values.map((v, i) => [x(i), y(v)])
  const join = (arr) => arr.map(([px, py]) => `${px.toFixed(1)},${py.toFixed(1)}`).join(' ')

  // Step: hold each close until the next candle, then jump.
  const stepPts = pts.flatMap(([px, py], i) => (i === 0 ? [[px, py]] : [[px, pts[i - 1][1]], [px, py]]))
  const slot = innerW / (hi - lo)
  const barW = Math.max(1, Math.min(40, slot * 0.7))

  let marks
  switch (type) {
    case 'area':
      marks = (
        <>
          <polygon points={`${PAD.left},${baseline} ${join(pts)} ${pts[n - 1][0].toFixed(1)},${baseline}`} fill={color} opacity="0.2" />
          <polyline points={join(pts)} fill="none" stroke={color} strokeWidth="1.8" strokeLinejoin="round" />
        </>
      )
      break
    case 'step':
      marks = <polyline points={join(stepPts)} fill="none" stroke={color} strokeWidth="1.8" strokeLinejoin="round" />
      break
    case 'bar':
      marks = pts.map(([px, py], i) => (
        <rect key={i} x={px - barW / 2} y={py} width={barW} height={Math.max(1, baseline - py)} fill={color} opacity="0.85" />
      ))
      break
    case 'candlestick':
      marks = ohlc
        ? ohlc.map((c, i) => {
            const fill = c.close >= c.open ? UP : DOWN
            const top = y(Math.max(c.open, c.close))
            const bodyH = Math.max(1, Math.abs(y(c.open) - y(c.close)))
            return (
              <g key={i}>
                <line x1={pts[i][0]} x2={pts[i][0]} y1={y(c.high)} y2={y(c.low)} stroke={fill} strokeWidth="1" />
                <rect x={pts[i][0] - barW / 2} y={top} width={barW} height={bodyH} fill={fill} />
              </g>
            )
          })
        : <polyline points={join(pts)} fill="none" stroke={color} strokeWidth="1.8" strokeLinejoin="round" />
      break
    case 'dots':
      marks = pts.map(([px, py], i) => <circle key={i} cx={px} cy={py} r={hi - lo > 150 ? 1.5 : 2.5} fill={color} />)
      break
    default:
      marks = (
        <>
          <polygon points={`${PAD.left},${baseline} ${join(pts)} ${pts[n - 1][0].toFixed(1)},${baseline}`} fill={color} opacity="0.08" />
          <polyline points={join(pts)} fill="none" stroke={color} strokeWidth="1.8" strokeLinejoin="round" />
        </>
      )
  }

  // Buying zone: shade the band while the moving average trends the right way, draw the average, tick candles in it.
  const bandRuns = []
  let run = []
  zone?.forEach((z, i) => {
    if (z?.trending) run.push(i)
    else if (run.length) {
      bandRuns.push(run)
      run = []
    }
  })
  if (run.length) bandRuns.push(run)
  const maPts = zone ? zone.map((z, i) => (z ? [x(i), yc(z.ma)] : null)).filter(Boolean) : []
  const overlay = zone && (
    <>
      {bandRuns.map((r) => {
        const top = r.map((i) => `${x(i).toFixed(1)},${yc(zone[i].upper).toFixed(1)}`)
        const bottom = r.map((i) => `${x(i).toFixed(1)},${yc(zone[i].lower).toFixed(1)}`).reverse()
        return (
          <polygon
            key={r[0]}
            points={[...top, ...bottom].join(' ')}
            fill="#2f7de1"
            opacity="0.22"
            stroke={r.length === 1 ? '#2f7de1' : 'none'}
          />
        )
      })}
      {maPts.length > 1 && (
        <polyline points={join(maPts)} fill="none" stroke="#2f7de1" strokeWidth="1.5" strokeDasharray="5 3" />
      )}
      {zone.map((z, i) =>
        z?.inZone ? (
          <rect key={i} x={x(i) - Math.max(1, slot / 2)} y={PAD.top} width={Math.max(2, slot)} height={innerH} fill="#2f7de1" opacity="0.12" />
        ) : null,
      )}
      {zone.map((z, i) => (z?.inZone ? <circle key={`d${i}`} cx={x(i)} cy={baseline - 3} r="2.5" fill="#2f7de1" /> : null))}
    </>
  )

  // Entry points: one rectangle per run of entry candles, spanning those candles and their price range.
  const half = Math.max(2, slot / 2)
  const entryBoxes = (entries ?? []).map(([a, b]) => {
    let lo = Infinity
    let hi = -Infinity
    for (let i = a; i <= b; i++) {
      lo = Math.min(lo, ohlc ? ohlc[i].low : values[i], zone?.[i]?.lower ?? Infinity)
      hi = Math.max(hi, ohlc ? ohlc[i].high : values[i], zone?.[i]?.upper ?? -Infinity)
    }
    const top = yc(hi) - 3
    const bottom = yc(lo) + 3
    return { a, x: x(a) - half, y: top, w: x(b) - x(a) + half * 2, h: Math.max(6, bottom - top) }
  })
  const entryLayer = entryBoxes.map((r, k) => (
    <g key={`e${r.a}`}>
      <rect x={r.x} y={r.y} width={r.w} height={r.h} rx="2" fill="#f5a623" fillOpacity="0.18" stroke="#d98a00" strokeWidth="1.5" />
      {k === entryBoxes.length - 1 && (
        <text x={r.x} y={Math.max(PAD.top + 9, r.y - 3)} className="chart-entry-label">
          Entry
        </text>
      )}
    </g>
  ))

  // Trend indicator: the EMA drawn in segments coloured by confirmed trend state, plus one label per signal.
  const trendSegs = []
  if (indicator) {
    for (let i = 1; i < n; i++) {
      const a = indicator.ema[i - 1]
      const b = indicator.ema[i]
      const st = indicator.state[i]
      if (a == null || b == null || st == null) continue
      const last = trendSegs[trendSegs.length - 1]
      if (last && last.state === st && last.end === i - 1) {
        last.pts.push([x(i), yc(b)])
        last.end = i
      } else trendSegs.push({ state: st, end: i, pts: [[x(i - 1), yc(a)], [x(i), yc(b)]] })
    }
  }
  const trendLayer = indicator && (
    <>
      {trendSegs.map((sg, k) => (
        <polyline key={k} points={join(sg.pts)} fill="none" stroke={TREND_COLORS[sg.state]} strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" />
      ))}
      {indicator.signals.slice(-MAX_SIGNAL_LABELS).map((sg) => {
        const buy = sg.type === 'buy'
        const px = x(sg.index)
        const py = yc(values[sg.index])
        const col = buy ? TREND_COLORS.bull : TREND_COLORS.bear
        const ty = buy ? Math.min(baseline - 12, py + 16) : Math.max(PAD.top + 12, py - 16)
        return (
          <g key={`s${sg.index}`}>
            <polygon
              points={buy ? `${px},${ty - 9} ${px - 5},${ty} ${px + 5},${ty}` : `${px},${ty + 9} ${px - 5},${ty} ${px + 5},${ty}`}
              fill={col}
            />
            <text x={px} y={buy ? ty + 11 : ty - 3} textAnchor="middle" className="chart-signal-label" fill={col}>
              {buy ? 'BUY' : 'SELL'}
            </text>
          </g>
        )
      })}
    </>
  )

  // Plain EMA overlay: one solid line, broken only where the EMA has no value yet.
  const emaPaths = []
  if (emaLine) {
    let cur = []
    emaLine.forEach((v, i) => {
      if (v == null) {
        if (cur.length > 1) emaPaths.push(cur)
        cur = []
      } else cur.push([x(i), yc(v)])
    })
    if (cur.length > 1) emaPaths.push(cur)
  }
  const emaLayer = emaPaths.map((p, k) => (
    <polyline key={`ema${k}`} points={join(p)} fill="none" stroke={EMA_COLOR} strokeWidth="1.8" strokeLinejoin="round" />
  ))

  // Trade levels: shaded risk (entry to stop) and reward (entry to T3) boxes, then a line per level. Levels can sit
  // only a few pixels apart, so their labels are spread out vertically and kept readable.
  const LEVEL_LABEL_H = 12
  const levelItems = levels
    ? [
        { key: 'SL', text: `SL ${fmt(levels.stop)}`, price: levels.stop, col: DOWN },
        { key: 'Entry', text: `Entry ${fmt(levels.entry)}`, price: levels.entry, col: '#1c2530' },
        ...levels.targets.map((t) => ({ key: t.label, text: `${t.label} ${fmt(t.price)}`, price: t.price, col: UP })),
      ]
    : []
  const labelYs = new Map()
  if (levels) {
    const sorted = levelItems
      .map((l) => ({ ...l, ly: Math.min(baseline - 3, Math.max(PAD.top + 10, y(l.price))) }))
      .sort((a, b) => a.ly - b.ly)
    for (let i = 1; i < sorted.length; i++) sorted[i].ly = Math.max(sorted[i].ly, sorted[i - 1].ly + LEVEL_LABEL_H)
    const overflow = sorted[sorted.length - 1].ly - (baseline - 2)
    if (overflow > 0) {
      sorted.forEach((l) => (l.ly -= overflow))
      for (let i = sorted.length - 2; i >= 0; i--) sorted[i].ly = Math.min(sorted[i].ly, sorted[i + 1].ly - LEVEL_LABEL_H)
    }
    sorted.forEach((l) => labelYs.set(l.key, l.ly))
  }
  const levelLayer = levels && (
    <>
      <rect x={PAD.left} y={Math.min(y(levels.entry), y(levels.stop))} width={innerW} height={Math.abs(y(levels.stop) - y(levels.entry))} fill={DOWN} opacity="0.1" />
      <rect x={PAD.left} y={Math.min(y(levels.entry), y(levels.targets[2].price))} width={innerW} height={Math.abs(y(levels.targets[2].price) - y(levels.entry))} fill={UP} opacity="0.07" />
      {levelItems.map((l) => (
        <g key={l.key}>
          <line
            x1={PAD.left}
            x2={plotRight}
            y1={y(l.price)}
            y2={y(l.price)}
            stroke={l.col}
            strokeWidth={l.key === 'Entry' ? 1 : 1.4}
            strokeDasharray={l.key === 'Entry' ? '6 3' : '7 3'}
          />
          {/* Labels are right-aligned inside the plot, beside the latest candles, with a thin leader to their line. */}
          {y(l.price) >= PAD.top && y(l.price) <= baseline && (
            <line x1={plotRight - 96} x2={plotRight - 92} y1={y(l.price)} y2={labelYs.get(l.key) - 4} stroke={l.col} strokeWidth="1" opacity="0.6" />
          )}
          <text x={plotRight - 4} y={labelYs.get(l.key)} textAnchor="end" className="chart-level-label" fill={l.col}>
            {l.text}
            {y(l.price) < PAD.top ? ' ▲' : y(l.price) > baseline ? ' ▼' : ''}
          </text>
        </g>
      ))}
    </>
  )

  // Axes: evenly spaced price levels on the right, candle times along the bottom.
  const priceLevels = Array.from({ length: PRICE_GRID_LINES }, (_, k) => rawMin + ((rawMax - rawMin) * k) / (PRICE_GRID_LINES - 1))
  const timeIdx = Array.from({ length: TIME_LABELS }, (_, k) =>
    Math.min(n - 1, Math.max(0, Math.round(lo + ((hi - lo) * (k + 0.5)) / TIME_LABELS))),
  )
  const timeLabel = (i, withDate = multiDay) => (times ? fmtTime(times[i], withDate) : `#${i + 1}`)

  // Pointer handling: hovering moves the crosshair, dragging pans, two fingers pinch-zoom.
  const toChart = (e) => {
    const rect = svgRef.current.getBoundingClientRect()
    return { px: ((e.clientX - rect.left) * W) / rect.width, py: ((e.clientY - rect.top) * H) / rect.height, rect }
  }
  const inPlot = (px, py) => px >= PAD.left && px <= plotRight && py >= PAD.top && py <= baseline
  const pointerDown = (e) => {
    if (e.pointerType === 'mouse' && e.button !== 0) return
    const { px, py } = toChart(e)
    if (!inPlot(px, py)) return
    svgRef.current.setPointerCapture?.(e.pointerId)
    pointers.current.set(e.pointerId, e.clientX)
    if (pointers.current.size === 1) drag.current = { startX: e.clientX, lo, hi, moved: false }
    else if (pointers.current.size === 2) {
      const [a, b] = [...pointers.current.values()]
      const rect = svgRef.current.getBoundingClientRect()
      const midPx = (((a + b) / 2 - rect.left) * W) / rect.width
      pinch.current = {
        dist: Math.max(1, Math.abs(a - b)),
        lo,
        hi,
        frac: Math.min(1, Math.max(0, (midPx - PAD.left) / innerW)),
      }
      drag.current = null
    }
  }
  const pointerMove = (e) => {
    const { px, py, rect } = toChart(e)
    if (pointers.current.has(e.pointerId)) pointers.current.set(e.pointerId, e.clientX)
    if (pinch.current && pointers.current.size === 2) {
      const [a, b] = [...pointers.current.values()]
      const P = pinch.current
      const nspan = Math.min(full, Math.max(minSpan, ((P.hi - P.lo) * P.dist) / Math.max(1, Math.abs(a - b))))
      const anchor = P.lo + P.frac * (P.hi - P.lo)
      const nlo = anchor - P.frac * nspan
      setWindow(nlo, nlo + nspan)
      setHover(null)
      return
    }
    const D = drag.current
    if (D && pointers.current.size === 1) {
      const dx = e.clientX - D.startX
      if (D.moved || Math.abs(dx) > 3) {
        D.moved = true
        setDragging(true)
        const shift = (((dx * W) / rect.width) / innerW) * (D.hi - D.lo)
        setWindow(D.lo - shift, D.hi - shift)
        setHover(null)
        return
      }
    }
    if (!inPlot(px, py)) {
      setHover(null)
      return
    }
    const i = Math.min(n - 1, Math.max(0, Math.round(lo + ((px - PAD.left) / innerW) * (hi - lo))))
    setHover({ i, py })
  }
  const pointerUp = (e) => {
    pointers.current.delete(e.pointerId)
    if (pointers.current.size < 2) pinch.current = null
    if (pointers.current.size === 1) {
      const [x0] = [...pointers.current.values()]
      drag.current = { startX: x0, lo, hi, moved: true }
    } else if (pointers.current.size === 0) {
      drag.current = null
      setDragging(false)
    }
  }
  const canZoomIn = hi - lo > minSpan + 1e-6
  const shownCandles = iHi - iLo + 1
  const hv = hover && hover.i < n ? hover : null
  const legendI = hv ? hv.i : n - 1
  const tagH = 18
  const axisTag = (py, label, fill) => (
    <g>
      <rect x={plotRight + 2} y={py - tagH / 2} width={PAD.right - 4} height={tagH} rx="3" fill={fill} />
      <text x={plotRight + 7} y={py + 4} className="chart-tag-text">
        {label}
      </text>
    </g>
  )
  const timeTagW = multiDay ? 92 : 50

  return (
    <>
      <Legend
        i={legendI}
        hovering={Boolean(hv)}
        values={values}
        bar={bars?.[legendI]}
        time={times ? fmtTime(times[legendI], true) : `Candle ${legendI + 1} of ${n}`}
        ma={zone?.[legendI]}
        indicator={indicator}
        emaValue={emaLine?.[legendI]}
        emaPeriod={emaPeriod}
        cursorPrice={hv ? priceAt(hv.py) : null}
      />
      <div className="chart-tools">
        <button type="button" onClick={() => zoomBy(1 / ZOOM_STEP, pinned ? 1 : 0.5)} disabled={!canZoomIn} aria-label="Zoom in" title="Zoom in">
          +
        </button>
        <button type="button" onClick={() => zoomBy(ZOOM_STEP, pinned ? 1 : 0.5)} disabled={!zoomed} aria-label="Zoom out" title="Zoom out">
          −
        </button>
        {!pinned && (
          <button type="button" onClick={() => setWindow(full - (hi - lo), full)} title="Jump to the latest candle">
            Latest
          </button>
        )}
        {zoomed && (
          <button type="button" onClick={() => setWindow(0, full)} title="Show every candle">
            Reset
          </button>
        )}
        <span className="muted small-text">
          {zoomed ? `${shownCandles} of ${n} candles · ` : ''}Scroll to zoom · drag to pan · double-click to reset
        </span>
      </div>
      <svg
        ref={svgRef}
        className={dragging ? 'line-chart dragging' : 'line-chart'}
        width={W}
        height={H}
        viewBox={`0 0 ${W} ${H}`}
        role="img"
        aria-label={`Intraday price chart (${type}). Hover to read prices; scroll to zoom and drag to pan.`}
        onPointerDown={pointerDown}
        onPointerMove={pointerMove}
        onPointerUp={pointerUp}
        onPointerCancel={pointerUp}
        onPointerLeave={() => !pointers.current.size && setHover(null)}
        onDoubleClick={() => setWindow(0, full)}
      >
        <defs>
          <clipPath id={clipId}>
            <rect x={PAD.left} y={PAD.top} width={innerW} height={innerH} />
          </clipPath>
        </defs>
        <rect x={PAD.left} y={PAD.top} width={innerW} height={innerH} className="chart-plot" />
        {timeIdx.map((i) => (
          <line key={`vg${i}`} x1={x(i)} x2={x(i)} y1={PAD.top} y2={baseline} className="chart-grid" />
        ))}
        {priceLevels.map((v) => {
          // Hide an axis label the live-price or cursor tag would sit on top of.
          const covered =
            Math.abs(y(v) - y(lastClose)) < tagH || (hv && Math.abs(y(v) - hv.py) < tagH)
          return (
            <g key={v}>
              <line x1={PAD.left} x2={plotRight} y1={y(v)} y2={y(v)} className="chart-grid" />
              {!covered && (
                <text x={plotRight + 7} y={y(v) + 4} className="chart-axis">
                  {fmt(v)}
                </text>
              )}
            </g>
          )
        })}
        {timeIdx.map((i) =>
          hv && Math.abs(x(i) - x(hv.i)) < timeTagW ? null : (
            <text key={`tl${i}`} x={x(i)} y={H - 8} textAnchor="middle" className="chart-axis">
              {timeLabel(i)}
            </text>
          ),
        )}
        <line x1={PAD.left} x2={plotRight} y1={baseline} y2={baseline} className="chart-axis-line" />
        <line x1={plotRight} x2={plotRight} y1={PAD.top} y2={baseline} className="chart-axis-line" />

        <g clipPath={`url(#${clipId})`}>
          {overlay}
          {marks}
          {entryLayer}
          {levelLayer}
          {emaLayer}
          {trendLayer}
        </g>

        {/* Live price: a dashed line across the chart and a tag on the price axis. */}
        {y(lastClose) >= PAD.top && y(lastClose) <= baseline && (
          <>
            <line x1={PAD.left} x2={plotRight} y1={y(lastClose)} y2={y(lastClose)} stroke={color} strokeWidth="1" strokeDasharray="2 3" />
            {pinned && !(type === 'bar' || type === 'dots' || type === 'candlestick') && (
              <circle cx={pts[n - 1][0]} cy={pts[n - 1][1]} r="3.5" fill={color} />
            )}
            {axisTag(y(lastClose), fmt(lastClose), color)}
          </>
        )}

        {hv && (
          <g pointerEvents="none">
            <line x1={x(hv.i)} x2={x(hv.i)} y1={PAD.top} y2={baseline} className="chart-crosshair" />
            <line x1={PAD.left} x2={plotRight} y1={hv.py} y2={hv.py} className="chart-crosshair" />
            <circle cx={x(hv.i)} cy={y(values[hv.i])} r="4" fill="#fff" stroke="#1c2530" strokeWidth="1.5" />
            {axisTag(hv.py, fmt(priceAt(hv.py)), '#1c2530')}
            <rect
              x={Math.min(plotRight - timeTagW, Math.max(PAD.left, x(hv.i) - timeTagW / 2))}
              y={baseline + 3}
              width={timeTagW}
              height={tagH}
              rx="3"
              fill="#1c2530"
            />
            <text
              x={Math.min(plotRight - timeTagW / 2, Math.max(PAD.left + timeTagW / 2, x(hv.i)))}
              y={baseline + 16}
              textAnchor="middle"
              className="chart-tag-text"
            >
              {timeLabel(hv.i)}
            </text>
          </g>
        )}
      </svg>
    </>
  )
}

/** Values of the hovered candle (or the latest one), shown above the chart like a trading terminal's data line. */
function Legend({ i, hovering, values, bar, time, ma, indicator, emaValue, emaPeriod, cursorPrice }) {
  const close = values[i]
  const prev = i > 0 ? values[i - 1] : null
  const chg = prev != null ? close - prev : null
  const up = chg == null || chg >= 0
  const st = indicator?.state[i]
  const ema = indicator?.ema[i]
  return (
    <div className="chart-legend">
      <span className="chart-legend-time">{hovering ? time : `${time} · latest`}</span>
      {bar ? (
        <>
          <span>
            O <b>{fmt(bar.open)}</b>
          </span>
          <span>
            H <b>{fmt(bar.high)}</b>
          </span>
          <span>
            L <b>{fmt(bar.low)}</b>
          </span>
          <span>
            C <b className={bar.close >= bar.open ? 'chg up' : 'chg down'}>{fmt(bar.close)}</b>
          </span>
        </>
      ) : (
        <span>
          Close <b>{fmt(close)}</b>
        </span>
      )}
      {chg != null && (
        <span className={up ? 'chg up' : 'chg down'}>
          {up ? '+' : ''}
          {fmt(chg)} ({up ? '+' : ''}
          {prev ? fmt((chg / prev) * 100) : '0.00'}%)
        </span>
      )}
      {ma && (
        <span style={{ color: '#2f7de1' }}>
          MA <b>{fmt(ma.ma)}</b>
          {ma.inZone ? ' · in zone' : ''}
        </span>
      )}
      {ema != null && st && (
        <span style={{ color: TREND_COLORS[st] }}>
          Trend EMA <b>{fmt(ema)}</b>
        </span>
      )}
      {emaValue != null && (
        <span style={{ color: EMA_COLOR }}>
          EMA {emaPeriod} <b>{fmt(emaValue)}</b>
        </span>
      )}
      {cursorPrice != null && (
        <span className="chart-legend-cursor">
          Cursor <b>{fmt(cursorPrice)}</b>
        </span>
      )}
    </div>
  )
}
