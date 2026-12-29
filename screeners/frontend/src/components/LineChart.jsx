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
export default function LineChart({ values, candles, type = 'line' }) {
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
      {marks}
      {showEnd && <circle cx={pts[n - 1][0]} cy={pts[n - 1][1]} r="3.5" fill={color} />}
    </svg>
  )
}
