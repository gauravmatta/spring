const W = 600
const H = 220
const PAD = { top: 12, right: 64, bottom: 12, left: 8 }

/** Chart types; candlestick also needs each candle's open, high and low (`candles`). */
export const CHART_TYPES = [
  { key: 'line', label: 'Line' },
  { key: 'candlestick', label: 'Candlestick' },
  { key: 'area', label: 'Area' },
  { key: 'step', label: 'Step' },
  { key: 'bar', label: 'Bar' },
  { key: 'dots', label: 'Dots' },
]

const fmt = (n) =>
  Number(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

/** Dependency-free SVG chart of a series of closes, coloured by whether it ended above where it started. */
/** Only the latest signals get a BUY/SELL label; a month of candles would otherwise be a wall of labels. */
export const MAX_SIGNAL_LABELS = 8

/** Trend-line colours by state: green bullish, blue recovery, red bearish. */
export const TREND_COLORS = { bull: '#1a8f4c', recovery: '#1f6fd6', bear: '#d23f3f' }

export default function LineChart({ values, candles, type = 'line', zone = null, entries = null, indicator = null }) {
  if (!values || values.length < 2) return <p className="muted">Not enough candles to draw a chart.</p>

  const ohlc = type === 'candlestick' && candles?.length === values.length ? candles : null
  // Candlesticks span each candle's full high–low range, so scale the axis to that rather than to closes.
  const min = ohlc ? Math.min(...ohlc.map((c) => c.low)) : Math.min(...values)
  const max = ohlc ? Math.max(...ohlc.map((c) => c.high)) : Math.max(...values)
  const span = max - min || 1
  const innerW = W - PAD.left - PAD.right
  const innerH = H - PAD.top - PAD.bottom
  const n = values.length
  const baseline = H - PAD.bottom
  const x = (i) => PAD.left + (i / (n - 1)) * innerW
  const y = (v) => PAD.top + (1 - (v - min) / span) * innerH

  const up = values[n - 1] >= values[0]
  const color = up ? '#1a8f4c' : '#d23f3f'
  const pts = values.map((v, i) => [x(i), y(v)])
  const join = (arr) => arr.map(([px, py]) => `${px.toFixed(1)},${py.toFixed(1)}`).join(' ')

  // Step: hold each close until the next candle, then jump.
  const stepPts = pts.flatMap(([px, py], i) => (i === 0 ? [[px, py]] : [[px, pts[i - 1][1]], [px, py]]))
  const barW = Math.max(1, Math.min(14, (innerW / n) * 0.7))

  let marks
  switch (type) {
    case 'area':
      marks = (
        <>
          <polygon points={`${PAD.left},${baseline} ${join(pts)} ${pts[n - 1][0].toFixed(1)},${baseline}`} fill={color} opacity="0.2" />
          <polyline points={join(pts)} fill="none" stroke={color} strokeWidth="2" strokeLinejoin="round" />
        </>
      )
      break
    case 'step':
      marks = <polyline points={join(stepPts)} fill="none" stroke={color} strokeWidth="2" strokeLinejoin="round" />
      break
    case 'bar':
      marks = pts.map(([px, py], i) => (
        <rect key={i} x={px - barW / 2} y={py} width={barW} height={Math.max(1, baseline - py)} fill={color} opacity="0.85" />
      ))
      break
    case 'candlestick':
      marks = ohlc
        ? ohlc.map((c, i) => {
            const rising = c.close >= c.open
            const fill = rising ? '#1a8f4c' : '#d23f3f'
            const top = y(Math.max(c.open, c.close))
            const bodyH = Math.max(1, Math.abs(y(c.open) - y(c.close)))
            return (
              <g key={i}>
                <line x1={pts[i][0]} x2={pts[i][0]} y1={y(c.high)} y2={y(c.low)} stroke={fill} strokeWidth="1" />
                <rect x={pts[i][0] - barW / 2} y={top} width={barW} height={bodyH} fill={fill} />
              </g>
            )
          })
        : <polyline points={join(pts)} fill="none" stroke={color} strokeWidth="2" strokeLinejoin="round" />
      break
    case 'dots':
      marks = pts.map(([px, py], i) => <circle key={i} cx={px} cy={py} r={n > 150 ? 1.5 : 2.5} fill={color} />)
      break
    default:
      marks = (
        <>
          <polygon points={`${PAD.left},${baseline} ${join(pts)} ${pts[n - 1][0].toFixed(1)},${baseline}`} fill={color} opacity="0.1" />
          <polyline points={join(pts)} fill="none" stroke={color} strokeWidth="2" strokeLinejoin="round" />
        </>
      )
  }

  // Buying zone: shade the band while the moving average is rising, draw the average, tick candles inside the zone.
  const yc = (v) => Math.min(baseline, Math.max(PAD.top, y(v)))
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
        const pad = r.length === 1 ? 2 : 0 // a one-candle run would otherwise have no width
        return (
          <polygon
            key={r[0]}
            points={[...top, ...bottom].join(' ')}
            fill="#2f7de1"
            opacity="0.22"
            stroke={pad ? '#2f7de1' : 'none'}
          />
        )
      })}
      {maPts.length > 1 && (
        <polyline points={join(maPts)} fill="none" stroke="#2f7de1" strokeWidth="1.5" strokeDasharray="5 3" />
      )}
      {zone.map((z, i) =>
        z?.inZone ? (
          <rect
            key={i}
            x={x(i) - Math.max(1, innerW / n / 2)}
            y={PAD.top}
            width={Math.max(2, innerW / n)}
            height={innerH}
            fill="#2f7de1"
            opacity="0.16"
          />
        ) : null,
      )}
      {zone.map((z, i) =>
        z?.inZone ? <circle key={`d${i}`} cx={x(i)} cy={baseline - 3} r="2.5" fill="#2f7de1" /> : null,
      )}
    </>
  )

  // Entry points: one rectangle per run of entry candles, spanning those candles and their price range.
  const half = Math.max(2, innerW / n / 2)
  const entryBoxes = (entries ?? []).map(([a, b]) => {
    let lo = Infinity
    let hi = -Infinity
    for (let i = a; i <= b; i++) {
      lo = Math.min(lo, ohlc ? ohlc[i].low : values[i], zone?.[i]?.lower ?? Infinity)
      hi = Math.max(hi, ohlc ? ohlc[i].high : values[i], zone?.[i]?.upper ?? -Infinity)
    }
    const top = yc(hi) - 3
    const bottom = yc(lo) + 3
    return { a, b, x: x(a) - half, y: top, w: x(b) - x(a) + half * 2, h: Math.max(6, bottom - top) }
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
  const trendLayer = indicator && (
    <>
      {(() => {
        const segs = []
        for (let i = 1; i < n; i++) {
          const a = indicator.ema[i - 1]
          const b = indicator.ema[i]
          const st = indicator.state[i]
          if (a == null || b == null || st == null) continue
          const last = segs[segs.length - 1]
          if (last && last.state === st && last.end === i - 1) {
            last.pts.push([x(i), yc(b)])
            last.end = i
          } else segs.push({ state: st, end: i, pts: [[x(i - 1), yc(a)], [x(i), yc(b)]] })
        }
        return segs.map((sg, k) => (
          <polyline key={k} points={join(sg.pts)} fill="none" stroke={TREND_COLORS[sg.state]} strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" />
        ))
      })()}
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

  // Line keeps its light fill; Line and Area end with a marker on the latest close.
  const showEnd = type === 'line' || type === 'area' || type === 'step'

  return (
    <svg className="line-chart" viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`Intraday price chart (${type})`}>
      {[0, 0.5, 1].map((f) => {
        const v = min + span * f
        return (
          <g key={f}>
            <line x1={PAD.left} x2={W - PAD.right} y1={y(v)} y2={y(v)} className="chart-grid" />
            <text x={W - PAD.right + 6} y={y(v) + 4} className="chart-axis">
              {fmt(v)}
            </text>
          </g>
        )
      })}
      {overlay}
      {marks}
      {entryLayer}
      {trendLayer}
      {showEnd && <circle cx={pts[n - 1][0]} cy={pts[n - 1][1]} r="3.5" fill={color} />}
    </svg>
  )
}
