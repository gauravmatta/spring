/** Targets as multiples of the risk (entry to stop): T1 = 1R, T2 = 2R, T3 = 3R. */
export const TARGET_MULTIPLES = [1, 2, 3]

/** The stop sits beyond the lowest low (long) or highest high (short) of this many latest candles. */
const SWING_LOOKBACK = 10

/** Average candle range is taken over this many latest candles. */
const RANGE_LOOKBACK = 14

/** The stop is kept between 1x and this many times the average candle range from the entry. */
const MAX_RANGE_MULTIPLE = 3

/** Fallback range, as a share of price, when the candles are flat or there are no highs and lows. */
const FLAT_RANGE_PCT = 0.002

const mean = (a) => a.reduce((s, v) => s + v, 0) / a.length

/**
 * Stop loss and three targets for a trade entered at the latest close.
 *
 * - Stop: past the swing low (long) or swing high (short) of the last {@link SWING_LOOKBACK} candles, but never
 *   closer than one average candle range nor farther than {@link MAX_RANGE_MULTIPLE} of them, so a quiet stretch
 *   doesn't give a stop that the next candle takes out, and a wild one doesn't give a stop miles away.
 * - Targets: the entry plus (long) or minus (short) 1, 2 and 3 times the risk.
 * - Prices are rounded to `tick`.
 *
 * @param candles optional `{ high, low }` per close; without them closes stand in for highs and lows
 * @param direction 'long' or 'short'
 * @returns `{ direction, entry, stop, risk, riskPct, targets: [{ label, multiple, price, pct }] }`, or null when
 *          there are too few candles
 */
export function tradeLevels(closes, candles, direction = 'long', tick = 0.05) {
  const n = closes.length
  if (n < 3 || !(tick > 0)) return null
  const bars = candles?.length === n ? candles : closes.map((c) => ({ high: c, low: c }))
  const entry = closes[n - 1]
  const sign = direction === 'short' ? -1 : 1
  const round = (v) => Math.round(v / tick) * tick

  const ranges = bars.slice(-RANGE_LOOKBACK).map((b) => b.high - b.low)
  let range = mean(ranges)
  if (!(range > 0)) {
    // No usable highs/lows: use the typical close-to-close move instead.
    const moves = closes.slice(-RANGE_LOOKBACK - 1).slice(1).map((c, i, a) => Math.abs(c - (i ? a[i - 1] : closes[n - a.length - 1])))
    range = mean(moves)
  }
  if (!(range > 0)) range = Math.abs(entry) * FLAT_RANGE_PCT

  const swingBars = bars.slice(-SWING_LOOKBACK)
  const swing = sign === 1 ? entry - Math.min(...swingBars.map((b) => b.low)) : Math.max(...swingBars.map((b) => b.high)) - entry
  const wanted = Math.min(Math.max(swing, range), range * MAX_RANGE_MULTIPLE)

  let stop = round(entry - sign * wanted)
  // Rounding must never put the stop on or past the entry.
  if ((entry - stop) * sign <= 0) stop = round(entry - sign * tick)
  const risk = Math.abs(entry - stop)

  const targets = TARGET_MULTIPLES.map((m, k) => {
    const price = round(entry + sign * risk * m)
    return { label: `T${k + 1}`, multiple: m, price, pct: ((price - entry) / entry) * 100 }
  })
  return { direction: sign === 1 ? 'long' : 'short', entry, stop, risk, riskPct: (risk / entry) * 100, targets }
}
