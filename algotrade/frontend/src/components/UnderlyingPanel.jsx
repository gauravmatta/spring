import RecommendationCard from './RecommendationCard.jsx'

const fmt = (n) => (n == null ? '-' : Number(n).toLocaleString('en-IN', { maximumFractionDigits: 2 }))

export default function UnderlyingPanel({ scan }) {
  const rejections = Object.entries(scan.rejections || {}).sort((a, b) => b[1] - a[1])
  return (
    <section className="panel">
      <div className="panel-head">
        <h2>{scan.name}</h2>
        <span className="spot">{fmt(scan.spot)}</span>
        <span className={`pill ${scan.trend.toLowerCase()}`}>{scan.trend}</span>
        <span className={`pill state-${scan.state.toLowerCase()}`}>{scan.state}</span>
        <span className="muted small">
          ATR {fmt(scan.atr)} - RSI {fmt(scan.rsi)}
          {scan.breakoutLevel != null && <> - breakout level {fmt(scan.breakoutLevel)}</>}
        </span>
      </div>
      <p className="muted">{scan.message}</p>

      {scan.recommendations.length > 0 && (
        <div className="cards">
          {scan.recommendations.map((r) => (
            <RecommendationCard key={r.signalKey} rec={r} />
          ))}
        </div>
      )}

      {rejections.length > 0 && (
        <details>
          <summary className="muted small">
            {scan.contractsEvaluated} contracts evaluated - why others were rejected
          </summary>
          <ul className="small">
            {rejections.map(([reason, n]) => (
              <li key={reason}>{n} x {reason}</li>
            ))}
          </ul>
        </details>
      )}
    </section>
  )
}
