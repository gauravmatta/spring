/**
 * Intraday trend indicator built from closing prices, in three layers that each cut chart noise:
 *
 * 1. Trend line: an 11-period EMA coloured by RSI strength — Bullish (green), Recovery (blue) or Bearish (red).
 *    The colour only switches after the new state has held for {@link CONFIRM_BARS} bars in a row.
 * 2. Momentum filter: two QQE engines plus a Bollinger Band on the primary engine (the "QQE MOD" construction).
 *    Momentum is bullish only when both engines agree and the primary breaks out of its band, and bearish likewise.
 * 3. Signals: BUY when the trend is Bullish and momentum is bullish, SELL when both are bearish. At most one signal
 *    per trend run, so no repeated labels while a move is on; a new BUY is allowed once the line turns green again
 *    (typically out of Recovery), and a new SELL once it turns red again.
 *
 * A rule-based reading of price, not investment advice.
 */

export const TREND_EMA = 11
const TREND_RSI = 14
const BULL_RSI = 55
const BEAR_RSI = 45
export const CONFIRM_BARS = 2

/** QQE engines: RSI length, RSI smoothing, and the multiplier of the RSI's own volatility. */
const QQE_PRIMARY = { rsi: 6, smooth: 5, factor: 3 }
const QQE_SECONDARY = { rsi: 6, smooth: 5, factor: 1.61 }
/** Secondary engine must be this far from 50 to count. */
const QQE_THRESHOLD = 3
const BB_LENGTH = 50
const BB_MULT = 0.35

/** Moving average seeded with the SMA of its first `len` values; null until then and wherever the input is null. */
function smoothed(src, len, alpha) {
  const out = new Array(src.length).fill(null)
  let prev = null
  let seed = []
  for (let i = 0; i < src.length; i++) {
    const v = src[i]
    if (v == null) {
      prev = null
      seed = []
      continue
    }
    if (prev == null) {
      seed.push(v)
      if (seed.length === len) {
        prev = seed.reduce((a, b) => a + b, 0) / len
        out[i] = prev
      }
      continue
    }
    prev = alpha * v + (1 - alpha) * prev
    out[i] = prev
  }
  return out
}

export const ema = (src, len) => smoothed(src, len, 2 / (len + 1))
const rma = (src, len) => smoothed(src, len, 1 / len)

/** Wilder's RSI; null for the first `len` bars. */
export function rsi(closes, len) {
  const gains = closes.map((c, i) => (i === 0 ? null : Math.max(c - closes[i - 1], 0)))
  const losses = closes.map((c, i) => (i === 0 ? null : Math.max(closes[i - 1] - c, 0)))
  const up = rma(gains, len)
  const down = rma(losses, len)
  return closes.map((_, i) => {
    if (up[i] == null || down[i] == null) return null
    if (down[i] === 0) return up[i] === 0 ? 50 : 100
    return 100 - 100 / (1 + up[i] / down[i])
  })
}

/** Rolling mean and population standard deviation; null unless the whole window is present. */
function rolling(src, len) {
  return src.map((_, i) => {
    if (i < len - 1) return null
    const w = src.slice(i - len + 1, i + 1)
    if (w.some((v) => v == null)) return null
    const mean = w.reduce((a, b) => a + b, 0) / len
    const sd = Math.sqrt(w.reduce((a, b) => a + (b - mean) ** 2, 0) / len)
    return { mean, sd }
  })
}

/** True when series a crosses series b (either way) between bars i-1 and i. */
const crossed = (a0, a1, b0, b1) => [a0, a1, b0, b1].every((v) => v != null) && (a0 - b0) * (a1 - b1) < 0

/** One QQE engine: the smoothed RSI and its trailing line. */
export function qqe(closes, { rsi: rsiLen, smooth, factor }) {
  const n = closes.length
  const rsiMa = ema(rsi(closes, rsiLen), smooth)
  const atrRsi = rsiMa.map((v, i) => (i === 0 || v == null || rsiMa[i - 1] == null ? null : Math.abs(rsiMa[i - 1] - v)))
  const wilders = rsiLen * 2 - 1
  const dar = ema(ema(atrRsi, wilders), wilders).map((v) => (v == null ? null : v * factor))

  const longBand = new Array(n).fill(null)
  const shortBand = new Array(n).fill(null)
  const trail = new Array(n).fill(null)
  let trend = 1
  for (let i = 0; i < n; i++) {
    const r = rsiMa[i]
    if (r == null || dar[i] == null) continue
    const newLong = r - dar[i]
    const newShort = r + dar[i]
    const pl = longBand[i - 1]
    const ps = shortBand[i - 1]
    const pr = rsiMa[i - 1]
    longBand[i] = pl != null && pr != null && pr > pl && r > pl ? Math.max(pl, newLong) : newLong
    shortBand[i] = ps != null && pr != null && pr < ps && r < ps ? Math.min(ps, newShort) : newShort
    if (crossed(pr, r, shortBand[i - 2], ps)) trend = 1
    else if (crossed(longBand[i - 2], pl, pr, r)) trend = -1
    trail[i] = trend === 1 ? longBand[i] : shortBand[i]
  }
  return { rsiMa, trail }
}

/** Per bar: 'bull', 'bear' or 'neutral' momentum from the two QQE engines and the Bollinger filter; null early on. */
export function momentum(closes) {
  const p = qqe(closes, QQE_PRIMARY)
  const s = qqe(closes, QQE_SECONDARY)
  const bands = rolling(p.trail.map((v) => (v == null ? null : v - 50)), BB_LENGTH)
  return closes.map((_, i) => {
    const b = bands[i]
    if (!b || p.rsiMa[i] == null || s.rsiMa[i] == null) return null
    const upper = b.mean + BB_MULT * b.sd
    const lower = b.mean - BB_MULT * b.sd
    const prim = p.rsiMa[i] - 50
    const sec = s.rsiMa[i] - 50
    if (sec > QQE_THRESHOLD && prim > upper) return 'bull'
    if (sec < -QQE_THRESHOLD && prim < lower) return 'bear'
    return 'neutral'
  })
}

/** Trend state from RSI, switched only after it holds {@link CONFIRM_BARS} bars. Also returns the raw state. */
export function trendStates(closes) {
  const r = rsi(closes, TREND_RSI)
  const raw = r.map((v) => (v == null ? null : v >= BULL_RSI ? 'bull' : v <= BEAR_RSI ? 'bear' : 'recovery'))
  const confirmed = new Array(closes.length).fill(null)
  let state = null
  let streak = 0
  for (let i = 0; i < closes.length; i++) {
    if (raw[i] == null) continue
    streak = i > 0 && raw[i] === raw[i - 1] ? streak + 1 : 1
    if (state == null) state = raw[i]
    else if (raw[i] !== state && streak >= CONFIRM_BARS) state = raw[i]
    confirmed[i] = state
  }
  return { raw, confirmed, rsi: r }
}

/**
 * Full indicator for a series of closes.
 *
 * @returns `{ ema, state, rawState, momentum, signals, smoothRsi }` — `signals` is `[{ index, type: 'buy'|'sell' }]`.
 */
export function trendIndicator(closes) {
  const line = ema(closes, TREND_EMA)
  const { raw, confirmed } = trendStates(closes)
  const mom = momentum(closes)
  const signals = []
  let signalled = false
  for (let i = 0; i < closes.length; i++) {
    if (i > 0 && confirmed[i] !== confirmed[i - 1]) signalled = false
    if (signalled || mom[i] == null) continue
    if (confirmed[i] === 'bull' && mom[i] === 'bull') {
      signals.push({ index: i, type: 'buy' })
      signalled = true
    } else if (confirmed[i] === 'bear' && mom[i] === 'bear') {
      signals.push({ index: i, type: 'sell' })
      signalled = true
    }
  }
  return { ema: line, state: confirmed, rawState: raw, momentum: mom, signals, smoothRsi: qqe(closes, QQE_PRIMARY).rsiMa }
}

const STATE_LABEL = { bull: 'Bullish', recovery: 'Recovery', bear: 'Bearish' }

/**
 * What the signal panel shows for the latest bar.
 *
 * @param context 'index', 'CE' or 'PE': on an index chart the action is about which side to favour; on an option
 *                premium chart it is about buying that contract.
 */
export function signalPanel(ind, closes, context = 'index') {
  const i = closes.length - 1
  const state = ind.state[i]
  if (state == null) return null
  const raw = ind.rawState[i]
  let pending = null
  if (raw !== state) {
    let held = 0
    for (let j = i; j >= 0 && ind.rawState[j] === raw; j--) held++
    pending = `${STATE_LABEL[raw]} building (${held}/${CONFIRM_BARS} bars)`
  }

  const r = ind.smoothRsi[i]
  const r3 = ind.smoothRsi[i - 3]
  // Direction of buying pressure over the last 3 bars, worded so it reads the same way whoever is in control.
  const slope = r != null && r3 != null ? (r > r3 + 1 ? 'buyers stepping in' : r < r3 - 1 ? 'sellers stepping in' : 'holding steady') : null
  let buyers = 'Not enough candles yet'
  if (r != null) {
    buyers =
      r >= 65
        ? 'Strong buying'
        : r >= 55
          ? 'Buyers in control'
          : r > 45
            ? 'Balanced'
            : r > 35
              ? 'Sellers in control'
              : 'Strong selling'
    if (slope) buyers += `, ${slope}`
  }

  const mom = ind.momentum[i]
  const last = ind.signals[ind.signals.length - 1]
  // A signal is live while the trend run it fired in is still going.
  let active = null
  if (last) {
    let j = last.index
    while (j < i && ind.state[j + 1] === ind.state[last.index]) j++
    if (j === i) active = last
  }

  let action
  if (mom == null) action = 'Momentum filter is warming up: wait for more candles before acting on signals.'
  else if (context === 'index') {
    action =
      state === 'bull'
        ? mom === 'bull'
          ? 'Momentum confirmed up: favour calls (CE).'
          : 'Uptrend without momentum confirmation: hold calls, no fresh entry.'
        : state === 'bear'
          ? mom === 'bear'
            ? 'Momentum confirmed down: favour puts (PE).'
            : 'Downtrend without momentum confirmation: hold puts, no fresh entry.'
          : 'Recovery: no fresh entries. Wait for green (calls) or red (puts).'
  } else {
    action =
      state === 'bull'
        ? mom === 'bull'
          ? `Premium momentum up: buy setup on this ${context}.`
          : 'Premium trending up without momentum confirmation: hold if in, no fresh entry.'
        : state === 'bear'
          ? 'Premium falling: avoid buying, exit longs.'
          : 'Recovery: wait for the line to turn green before buying.'
  }

  return {
    state,
    stateLabel: STATE_LABEL[state],
    pending,
    momentum: mom,
    buyers,
    active,
    action,
  }
}
