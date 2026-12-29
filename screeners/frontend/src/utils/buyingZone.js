/** Moving-average periods offered in the UI. */
export const MA_PERIODS = [9, 20, 50]

/** The MA must have moved in the trend's direction compared with this many candles ago. */
const TREND_LOOKBACK = 3

/** Half-width of the zone, in standard deviations of the closes in the MA window. */
const BAND_STDDEVS = 0.5

/** Entry rectangles drawn at most for this many of the latest runs, to keep a month of candles readable. */
export const MAX_ENTRY_RUNS = 12

/**
 * Buying zone from a simple moving average of the closes: a band of ±{@link BAND_STDDEVS} standard deviations
 * around the MA, valid only while the MA is trending the right way (a pullback to the average).
 *
 * @param direction 'up' for a rising MA (buy the dip, calls and option premiums), 'down' for a falling MA
 *                  (a bounce into the average in a downtrend, which is when puts gain)
 * @returns one entry per candle, or null before the first full window:
 *   `{ ma, lower, upper, trending, inZone }`, where `inZone` means the close is inside the band while trending.
 */
export function buyingZone(closes, period, direction = 'up') {
  const n = closes.length
  const out = new Array(n).fill(null)
  if (!Number.isInteger(period) || period < 2 || n < period) return out

  const ma = new Array(n).fill(null)
  let sum = 0
  for (let i = 0; i < n; i++) {
    sum += closes[i]
    if (i >= period) sum -= closes[i - period]
    if (i >= period - 1) ma[i] = sum / period
  }

  for (let i = period - 1; i < n; i++) {
    let sq = 0
    for (let j = i - period + 1; j <= i; j++) sq += (closes[j] - ma[i]) ** 2
    const band = Math.sqrt(sq / period) * BAND_STDDEVS
    const earlier = ma[i - TREND_LOOKBACK]
    const trending = earlier != null && (direction === 'down' ? ma[i] < earlier : ma[i] > earlier)
    const lower = ma[i] - band
    const upper = ma[i] + band
    out[i] = { ma: ma[i], lower, upper, trending, inZone: trending && closes[i] >= lower && closes[i] <= upper }
  }
  return out
}

/** Plain-words state of the latest candle against an upward buying zone. */
export function zoneStatus(zone, lastClose) {
  const z = zone[zone.length - 1]
  if (!z) return { inZone: false, text: 'Not enough candles for this moving average yet.' }
  if (!z.trending) return { inZone: false, text: 'Not a buying zone: the moving average is not rising.' }
  if (lastClose > z.upper) return { inZone: false, text: 'Price is above the zone: wait for a pullback to the average.' }
  if (lastClose < z.lower) return { inZone: false, text: 'Price has fallen below the zone: the pullback may be failing.' }
  return { inZone: true, text: 'Price is inside the buying zone.' }
}

/**
 * For each candle time, whether the underlying was inside its own buying zone at that same time.
 * A candle the underlying has no matching candle for counts as not in the zone.
 */
export function alignInZone(times, underlyingTimes, underlyingZone) {
  const byTime = new Map()
  underlyingTimes.forEach((t, i) => byTime.set(t, Boolean(underlyingZone[i]?.inZone)))
  return times.map((t) => byTime.get(t) === true)
}

/**
 * Entry points: runs of consecutive candles that are inside the buying zone and, when `gate` is given, where the
 * gate is true as well. Each run is `[firstIndex, lastIndex]`, oldest first.
 */
export function entryRuns(zone, gate = null) {
  const runs = []
  let start = -1
  for (let i = 0; i < zone.length; i++) {
    const on = Boolean(zone[i]?.inZone) && (gate ? gate[i] === true : true)
    if (on && start < 0) start = i
    if (!on && start >= 0) {
      runs.push([start, i - 1])
      start = -1
    }
  }
  if (start >= 0) runs.push([start, zone.length - 1])
  return runs
}
