const fmt = (n, d = 2) => (n == null ? '-' : Number(n).toLocaleString('en-IN', { minimumFractionDigits: d, maximumFractionDigits: d }))
const money = (n) => Number(n).toLocaleString('en-IN', { maximumFractionDigits: 0 })

export default function RecommendationCard({ rec }) {
  const expiry = new Date(rec.expiry + 'T00:00:00').toLocaleDateString('en-IN', { day: '2-digit', month: 'short' })
  const validUntil = new Date(rec.validUntil).toLocaleTimeString()
  const riskPct = ((rec.entryPrice - rec.stopLoss) / rec.entryPrice) * 100
  const rewardPct = ((rec.target - rec.entryPrice) / rec.entryPrice) * 100
  const checks = (rec.checks || '').split('\n').filter(Boolean)

  return (
    <article className="card">
      <div className="card-head">
        <div>
          <strong>{rec.underlying} {rec.strike} {rec.optionType}</strong>
          <span className="muted small"> - {expiry} expiry - lot {rec.lotSize}</span>
        </div>
        <span className="score" title="Quality score (0-100)">{Math.round(rec.score)}</span>
      </div>
      {rec.modeled && (
        <div className="modeled">
          MODELED PRICES - Black-Scholes on live index + India VIX, not exchange quotes. Check the real
          premium, bid/ask, volume and OI in your broker before placing any order.
        </div>
      )}

      <div className="buy">
        <div>
          <div className="label">BUY (limit)</div>
          <div className="big">{fmt(rec.entryPrice)}</div>
          <div className="muted small">
            {rec.modeled ? `modeled premium ${fmt(rec.ltp)}` : `ask ${fmt(rec.ask)} - bid ${fmt(rec.bid)} - ltp ${fmt(rec.ltp)}`}
          </div>
        </div>
        <div>
          <div className="label">Do not pay above</div>
          <div className="big warn">{fmt(rec.maxBuyPrice)}</div>
          <div className="muted small">beyond this it is chasing</div>
        </div>
      </div>

      <div className="levels">
        <div className="level loss">
          <div className="label">Stop loss</div>
          <div className="val">{fmt(rec.stopLoss)}</div>
          <div className="small">-{fmt(riskPct, 1)}% - {money(rec.riskPerLot)} / lot</div>
        </div>
        <div className="level rr">
          <div className="label">Reward : Risk</div>
          <div className="val">1 : {fmt(rec.rewardRisk, 1)}</div>
        </div>
        <div className="level gain">
          <div className="label">Target</div>
          <div className="val">{fmt(rec.target)}</div>
          <div className="small">+{fmt(rewardPct, 1)}% - {money(rec.rewardPerLot)} / lot</div>
        </div>
      </div>

      <div className="stats small">
        <span>Capital/lot <b>{money(rec.capitalPerLot)}</b></span>
        <span>Delta <b>{fmt(rec.delta)}</b></span>
        <span>IV <b>{fmt(rec.iv, 1)}%</b></span>
        {rec.modeled ? (
          <span>Spread / Vol / OI <b>not available</b></span>
        ) : (
          <>
            <span>Spread <b>{fmt(rec.spreadPct)}%</b></span>
            <span>Vol <b>{money(rec.volume)}</b></span>
            <span>OI <b>{rec.openInterest < 0 ? 'n/a' : money(rec.openInterest)}</b></span>
          </>
        )}
        <span>{rec.modeled ? 'Index tick' : 'Last tick'} <b>{rec.tickAgeSeconds}s</b> ago</span>
      </div>

      <div className="small muted">
        Index {fmt(rec.spot)} - broke {fmt(rec.breakoutLevel)} - index stop {fmt(rec.indexStop)} - index target {fmt(rec.indexTarget)}
        <br />
        Valid until {validUntil} (next candle close)
      </div>

      <details>
        <summary className="small muted">Why this passed</summary>
        <ul className="small">
          {checks.map((c) => (
            <li key={c}>{c}</li>
          ))}
        </ul>
      </details>
    </article>
  )
}
