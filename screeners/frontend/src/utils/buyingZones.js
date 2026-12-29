import { buyingZone } from './buyingZone.js'

/**
 * Buying-zone methods offered on the Charts page. Each one returns the same per-candle shape as the moving-average
 * zone in {@link buyingZone}: `{ lower, upper, trending, inZone }` or null, plus method-specific fields. `trending`
 * means the zone is valid on that candle (it is shaded), `inZone` that the close is inside it, which is an entry.
 *
 * - Moving average: a band around a rising (or falling) average; see buyingZone.js.
 * - Fibonacci: after a swing up, the 50%–61.8% retracement of that swing (the "golden zone"), valid until price
 *   closes below the 78.6% level. On a falling trend (puts) the swing down and its bounce are used instead.
 * - Fibonacci + cup and handle: both at once. A cup and handle must be forming, and the zone is the part of its
 *   handle that is also a Fibonacci support: the 38.2%–50% retracement of the rally from the cup's bottom to its
 *   right rim. A close there is an entry only when the pattern and the retracement agree.
 * - Cup and handle: the handle of a detected cup and handle, between the handle's low and the rim (resistance),
 *   valid until the handle gives back more than half the cup. The same rules as the backend's
 *   BullishPatternFilter.cupAndHandleCheck, applied at every candle so past setups show too.
 */

/** Fibonacci retracement ratios drawn on the chart. */
export const FIB_RATIOS = [0, 0.236, 0.382, 0.5, 0.618, 0.786, 1]
const FIB_ZONE = [0.5, 0.618]
const FIB_INVALID = 0.786

/** A pivot needs this many candles on each side that don't exceed it. */
const PIVOT_STRENGTH = 5
/** A swing must move at least this share of price; scaled by sqrt(candle minutes), like the backend's limits. */
const MIN_SWING_PCT = 0.003

// Cup and handle limits, copied from AppConstants so the chart agrees with the Strikes page's pattern filter.
const MIN_CUP_BARS = 20
const MAX_CUP_BARS = 120
const MIN_HANDLE_BARS = 3
const MAX_HANDLE_BARS = 30
const RIM_TOLERANCE = 0.0015
const SUPPORT_TOLERANCE = 0.0005
const MIN_CUP_DEPTH = 0.002
const MAX_HANDLE_RETRACE = 0.5
const TOP_POSITION_MIN = 0.25
const TOP_POSITION_MAX = 0.75

/** Moving-average periods, then the pattern methods, as the dropdown lists them. */
export const ZONE_METHODS = [
  { key: 'ma9', group: 'Moving average', label: 'Buying zone: 9 MA', short: '9 MA' },
  { key: 'ma20', group: 'Moving average', label: 'Buying zone: 20 MA', short: '20 MA' },
  { key: 'ma50', group: 'Moving average', label: 'Buying zone: 50 MA', short: '50 MA' },
  { key: 'fib', group: 'Pattern', label: 'Buying zone: Fibonacci', short: 'Fibonacci' },
  { key: 'cup', group: 'Pattern', label: 'Buying zone: Cup and handle', short: 'Cup and handle' },
  { key: 'combo', group: 'Combined', label: 'Buying zone: Fibonacci + cup and handle', short: 'Fib + cup' },
  { key: 'confluence', group: 'Combined', label: 'Buying zone: Confluence (methods agree)', short: 'Confluence' },
]

/** The methods that vote in a confluence. `combo` is left out: it is built from `fib` and `cup`, so it would count twice. */
export const CONFLUENCE_KEYS = ['ma9', 'ma20', 'ma50', 'fib', 'cup']

/** The three moving averages are one idea at three speeds, so agreement among them alone is weaker evidence. */
const FAMILY = { ma9: 'Moving average', ma20: 'Moving average', ma50: 'Moving average', fib: 'Fibonacci', cup: 'Cup and handle' }

/**
 * The buying zone for one method.
 *
 * @param method    a {@link ZONE_METHODS} key
 * @param direction 'up' (calls, premiums, the index long) or 'down' (the index for puts)
 * @param timeframe candle size in minutes; scales the minimum swing and the cup's price limits
 */
export function zoneFor(method, closes, direction = 'up', timeframe = 1) {
  if (method?.startsWith('ma')) return buyingZone(closes, Number(method.slice(2)), direction)
  if (method === 'fib') return fibonacciZone(closes, direction, timeframe)
  if (method === 'cup') return cupHandleZone(closes, direction, timeframe)
  if (method === 'combo') return comboZone(closes, direction, timeframe)
  if (method === 'confluence') return confluenceZone(closes, direction, timeframe)
  return new Array(closes.length).fill(null)
}

/** Indices of swing highs (or lows): candles no other candle within PIVOT_STRENGTH on either side beats. */
function pivots(closes, high) {
  const out = []
  for (let i = PIVOT_STRENGTH; i < closes.length - PIVOT_STRENGTH; i++) {
    let ok = true
    for (let k = i - PIVOT_STRENGTH; k <= i + PIVOT_STRENGTH && ok; k++) {
      if (k !== i && (high ? closes[k] > closes[i] : closes[k] < closes[i])) ok = false
    }
    if (ok) out.push(i)
  }
  return out
}

/**
 * Fibonacci retracement buying zone. For an up move: the latest swing high `H` (a confirmed pivot) and the
 * lowest close `L` before it since the previous swing high. From the candle the high is confirmed on, the zone is
 * `H - 0.618 (H - L)` to `H - 0.5 (H - L)`; it stays valid until a close below the 78.6% level or a new high.
 * Down (for puts on the index) mirrors it: a swing low, the high before it, and a bounce into 50%–61.8%.
 */
export function fibonacciZone(closes, direction = 'up', timeframe = 1) {
  const n = closes.length
  const out = new Array(n).fill(null)
  const up = direction !== 'down'
  const minMove = MIN_SWING_PCT * Math.sqrt(Math.max(1, timeframe))
  const ends = pivots(closes, up) // swing highs for an up move, swing lows for a down move
  let prevEnd = -1
  for (const e of ends) {
    // The swing starts at the extreme of the other kind between the previous swing end and this one.
    let s = prevEnd + 1
    for (let k = prevEnd + 1; k < e; k++) if (up ? closes[k] < closes[s] : closes[k] > closes[s]) s = k
    prevEnd = e
    if (s >= e) continue
    const hi = up ? closes[e] : closes[s]
    const lo = up ? closes[s] : closes[e]
    const range = hi - lo
    if (!(range > 0) || range / hi < minMove) continue
    // Retracement price for a ratio: down from the high on an up move, up from the low on a down move.
    const level = (r) => (up ? hi - r * range : lo + r * range)
    const zoneA = level(FIB_ZONE[0])
    const zoneB = level(FIB_ZONE[1])
    const lower = Math.min(zoneA, zoneB)
    const upper = Math.max(zoneA, zoneB)
    const invalid = level(FIB_INVALID)
    const levels = FIB_RATIOS.map((r) => ({ ratio: r, price: level(r) }))
    // Confirmed PIVOT_STRENGTH candles after the swing end; valid until broken or until a new extreme forms.
    for (let i = e + PIVOT_STRENGTH; i < n; i++) {
      const c = closes[i]
      if (up ? c < invalid || c > hi : c > invalid || c < lo) break
      out[i] = { lower, upper, trending: true, inZone: c >= lower && c <= upper, levels, swing: [s, e], kind: 'fib' }
    }
  }
  return out
}

const extremeIdx = (a, from, to, high) => {
  let best = from
  for (let i = from + 1; i <= to; i++) if (high ? a[i] > a[best] : a[i] < a[best]) best = i
  return best
}

/**
 * The deepest cup and handle ending at candle `t`, with the same rules as the backend's check: a rounded dip
 * (the cup) whose rims are within the rim tolerance, followed by a handle that dips below the right rim but gives
 * back at most half the cup depth, with the handle staying under the rim. Null when there is none.
 * cupHandleZone mirrors the series for 'down', which turns an inverted cup and handle (bearish, good for puts) into
 * a cup.
 */
export function cupAndHandleAt(series, t, timeframe = 1) {
  if (t < MIN_CUP_BARS + MIN_HANDLE_BARS) return null
  const scale = Math.sqrt(Math.max(1, timeframe))
  const rimTol = RIM_TOLERANCE * scale
  const resTol = SUPPORT_TOLERANCE * scale
  const minDepth = MIN_CUP_DEPTH * scale
  let best = null
  for (let r = t - MIN_HANDLE_BARS; r >= Math.max(MIN_CUP_BARS, t - MAX_HANDLE_BARS); r--) {
    const rightRim = series[r]
    const handleLow = series[extremeIdx(series, r + 1, t, false)]
    if (r + 1 <= t - 1 && series[extremeIdx(series, r + 1, t - 1, true)] > rightRim * (1 + resTol)) continue
    for (let l = r - MIN_CUP_BARS; l >= Math.max(0, r - MAX_CUP_BARS); l--) {
      const leftRim = series[l]
      const higherRim = Math.max(leftRim, rightRim)
      if (Math.abs(leftRim - rightRim) / higherRim > rimTol) continue
      const bottom = extremeIdx(series, l, r, false)
      const pos = (bottom - l) / (r - l)
      if (pos < TOP_POSITION_MIN || pos > TOP_POSITION_MAX) continue
      const depth = (leftRim + rightRim) / 2 - series[bottom]
      if (depth / higherRim < minDepth) continue
      if (series[extremeIdx(series, l, r, true)] > higherRim * (1 + resTol)) continue
      if (handleLow >= rightRim || rightRim - handleLow > MAX_HANDLE_RETRACE * depth) continue
      if (!best || depth > best.depth) best = { left: l, bottom, right: r, rim: rightRim, depth, handleLow }
    }
  }
  return best
}

/**
 * Prices as the cup detector should see them. For a bearish (inverted) cup the prices are mirrored, so one detector
 * serves both sides: a reciprocal (k / price) keeps prices positive and turns a percentage drop into about the same
 * percentage rise, so the detector's percentage limits mean the same thing either way (negating would break them).
 * `back` maps a mirrored price to the real one.
 */
function mirrored(closes, up) {
  const k = up ? 1 : closes.reduce((a, c) => a + c, 0) / Math.max(1, closes.length)
  return { series: up ? closes : closes.map((c) => (k * k) / c), back: (v) => (up ? v : (k * k) / v) }
}

/**
 * Cup-and-handle buying zone: while a handle is forming, the zone runs from the handle's low to the rim
 * (resistance). A close inside it is an entry ahead of the breakout; a close above the rim is the breakout itself
 * and ends the zone, as does the handle giving back more than half the cup.
 */
export function cupHandleZone(closes, direction = 'up', timeframe = 1) {
  const n = closes.length
  const out = new Array(n).fill(null)
  const { series, back } = mirrored(closes, direction !== 'down')
  for (let t = MIN_CUP_BARS + MIN_HANDLE_BARS; t < n; t++) {
    const cup = cupAndHandleAt(series, t, timeframe)
    if (!cup) continue
    const a = back(cup.rim)
    const b = back(cup.rim - cup.depth * MAX_HANDLE_RETRACE)
    const lower = Math.min(a, b)
    const upper = Math.max(a, b)
    const c = closes[t]
    out[t] = {
      lower,
      upper,
      trending: true,
      inZone: c >= lower && c <= upper,
      rim: a,
      target: back(cup.rim + cup.depth),
      cup: [cup.left, cup.bottom, cup.right],
      kind: 'cup',
    }
  }
  return out
}

/** The shallow end of the handle: the 38.2%–50% Fibonacci retracement of the rally from the cup bottom to the rim. */
const COMBO_BAND = [0.382, 0.5]

/**
 * Fibonacci + cup-and-handle buying zone. A cup and handle must be forming (the same detector as the cup zone, so a
 * handle that has given back more than half the cup ends it), and the rally from the cup's bottom to its right rim is
 * measured with Fibonacci ratios. The zone is the 38.2%–50% retracement of that rally: where the handle is both a
 * valid cup-and-handle pullback and a classic Fibonacci support. Deeper than 50% fails the pattern, shallower than
 * 38.2% is a handle that has barely pulled back, so neither is an entry. A close above the rim is the breakout and
 * ends the zone. The measured target is the rim plus the cup depth.
 */
export function comboZone(closes, direction = 'up', timeframe = 1) {
  const n = closes.length
  const out = new Array(n).fill(null)
  const { series, back } = mirrored(closes, direction !== 'down')
  for (let t = MIN_CUP_BARS + MIN_HANDLE_BARS; t < n; t++) {
    const cup = cupAndHandleAt(series, t, timeframe)
    if (!cup) continue
    const leg = cup.rim - series[cup.bottom] // the rally the handle retraces
    const at = (r) => back(cup.rim - r * leg)
    const a = at(COMBO_BAND[0])
    const b = at(COMBO_BAND[1])
    const lower = Math.min(a, b)
    const upper = Math.max(a, b)
    const c = closes[t]
    out[t] = {
      lower,
      upper,
      trending: true,
      inZone: c >= lower && c <= upper,
      rim: back(cup.rim),
      target: back(cup.rim + cup.depth),
      cup: [cup.left, cup.bottom, cup.right],
      swing: [cup.bottom, cup.right],
      levels: FIB_RATIOS.map((r) => ({ ratio: r, price: at(r) })),
      gold: COMBO_BAND,
      kind: 'combo',
    }
  }
  return out
}

const labelOf = (key) => ZONE_METHODS.find((m) => m.key === key)?.short ?? key

/** The zone of every method that votes in a confluence, keyed by method; computed once and shared. */
export function allMethodZones(closes, direction = 'up', timeframe = 1) {
  const out = {}
  for (const k of CONFLUENCE_KEYS) out[k] = zoneFor(k, closes, direction, timeframe)
  return out
}

/**
 * Price bands where at least two of the given zones overlap, lowest first. Neighbouring bands backed by the very same
 * methods are merged. Zones that only touch at one price don't count.
 *
 * @param items `[{ key, lower, upper }]`, one per method whose zone is live
 * @returns `[{ lower, upper, keys }]`
 */
export function overlapBands(items) {
  const edges = [...new Set(items.flatMap((i) => [i.lower, i.upper]))].sort((a, b) => a - b)
  const bands = []
  for (let e = 0; e < edges.length - 1; e++) {
    const lo = edges[e]
    const hi = edges[e + 1]
    if (hi - lo < 1e-9) continue
    const mid = (lo + hi) / 2
    const keys = items.filter((i) => i.lower <= mid && mid <= i.upper).map((i) => i.key)
    if (keys.length < 2) continue
    const last = bands[bands.length - 1]
    if (last && last.upper === lo && last.keys.join() === keys.join()) last.upper = hi
    else bands.push({ lower: lo, upper: hi, keys })
  }
  return bands
}

const liveItems = (zones, t) =>
  CONFLUENCE_KEYS.flatMap((k) => {
    const z = zones[k]?.[t]
    return z?.trending ? [{ key: k, lower: z.lower, upper: z.upper }] : []
  })

/**
 * Confluence buying zone: on each candle, the price band that the most methods' zones overlap in (at least two).
 * A close inside any such band is an entry. When several bands qualify, the one holding the close wins, then the one
 * with the most methods, then the nearest.
 *
 * @param zones optional precomputed {@link allMethodZones}, to avoid running the detectors twice
 */
export function confluenceZone(closes, direction = 'up', timeframe = 1, zones = null) {
  const z = zones ?? allMethodZones(closes, direction, timeframe)
  return closes.map((c, t) => {
    const bands = overlapBands(liveItems(z, t))
    if (!bands.length) return null
    const holds = (b) => c >= b.lower && c <= b.upper
    const gap = (b) => (c < b.lower ? b.lower - c : c > b.upper ? c - b.upper : 0)
    const byStrength = (a, b) => b.keys.length - a.keys.length || gap(a) - gap(b)
    const holding = bands.filter(holds).sort(byStrength)
    const pick = holding[0] ?? [...bands].sort(byStrength)[0]
    return {
      lower: pick.lower,
      upper: pick.upper,
      trending: true,
      inZone: holding.length > 0,
      count: pick.keys.length,
      methods: pick.keys,
      kind: 'confluence',
    }
  })
}

/** Strength wording for the number of agreeing methods. */
export const strengthOf = (count) => (count >= 4 ? 'Very strong' : count === 3 ? 'Strong' : 'Moderate')

/**
 * Recommendations from the latest candle: every price band that two or more live zones share, best first (most
 * methods, then nearest to the price). Each band carries where the price stands against it, the methods behind it,
 * the lowest edge among their zones (below which the idea has failed) and, when the cup and handle is one of them, its
 * measured target.
 *
 * @param zones {@link allMethodZones}
 */
export function recommendations(zones, closes) {
  const t = closes.length - 1
  if (t < 0) return null
  const price = closes[t]
  const items = liveItems(zones, t)
  const gap = (b) => (price < b.lower ? b.lower - price : price > b.upper ? price - b.upper : 0)
  const bands = overlapBands(items)
    .map((b) => {
      const members = items.filter((i) => b.keys.includes(i.key))
      const families = [...new Set(b.keys.map((k) => FAMILY[k]))]
      return {
        ...b,
        labels: b.keys.map(labelOf),
        families,
        count: b.keys.length,
        strength: strengthOf(b.keys.length),
        floor: Math.min(...members.map((m) => m.lower)),
        position: price < b.lower ? 'below' : price > b.upper ? 'above' : 'inside',
        target: b.keys.includes('cup') ? (zones.cup?.[t]?.target ?? null) : null,
      }
    })
    .sort((a, b) => b.count - a.count || gap(a) - gap(b))
  return { price, live: items.map((i) => labelOf(i.key)), bands }
}

/** Plain-words state of the latest candle against any method's zone. */
export function zoneStatusFor(method, zone, lastClose) {
  const z = zone[zone.length - 1]
  if (method?.startsWith('ma')) {
    if (!z) return { inZone: false, text: 'Not enough candles for this moving average yet.' }
    if (!z.trending) return { inZone: false, text: 'Not a buying zone: the moving average is not rising.' }
    if (lastClose > z.upper) return { inZone: false, text: 'Price is above the zone: wait for a pullback to the average.' }
    if (lastClose < z.lower) return { inZone: false, text: 'Price has fallen below the zone: the pullback may be failing.' }
    return { inZone: true, text: 'Price is inside the buying zone.' }
  }
  if (method === 'fib') {
    if (!z) return { inZone: false, text: 'No live Fibonacci zone: no recent swing, or the last one broke below 78.6%.' }
    if (z.inZone) return { inZone: true, text: 'Price is in the 50%–61.8% golden zone of the last swing.' }
    return {
      inZone: false,
      text: lastClose > z.upper
        ? 'Price is above the golden zone: wait for a deeper pullback.'
        : 'Price is below the golden zone but above 78.6%: the pullback is getting deep.',
    }
  }
  if (method === 'cup') {
    if (!z) return { inZone: false, text: 'No cup and handle forming right now.' }
    if (z.inZone) return { inZone: true, text: `Price is in the handle, below resistance ${fmtPlain(z.rim)}.` }
    return { inZone: false, text: 'A cup and handle is forming; price is outside the handle zone.' }
  }
  if (method === 'confluence') {
    if (!z) return { inZone: false, text: 'No two methods point to the same buy zone right now.' }
    if (z.inZone) return { inZone: true, text: `Price is inside a zone ${z.count} methods agree on (${z.methods.map(labelOf).join(', ')}).` }
    return { inZone: false, text: `${z.count} methods agree on a zone, but the price is outside it.` }
  }
  if (method === 'combo') {
    if (!z) return { inZone: false, text: 'No cup and handle forming right now, so no combined zone.' }
    if (z.inZone) return { inZone: true, text: `Price is in the handle's 38.2%–50% Fibonacci pocket, below resistance ${fmtPlain(z.rim)}.` }
    return {
      inZone: false,
      text:
        (lastClose > z.upper) === (z.rim >= z.lower)
          ? 'A cup and handle is forming; price has barely pulled back from the rim: wait for 38.2%.'
          : 'A cup and handle is forming; price is past the 50% retracement, so the handle is at risk.',
    }
  }
  return { inZone: false, text: '' }
}

const fmtPlain = (v) => Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

/** One-line description of a method, shown under the chart. */
export function zoneExplainer(method) {
  if (method?.startsWith('ma')) {
    const p = method.slice(2)
    return `The shaded band is the ${p}-candle average ± half a standard deviation, shown only while the average is rising.`
  }
  if (method === 'fib')
    return 'After each swing up, the shaded band is its 50%–61.8% Fibonacci retracement (the golden zone), shown until price closes below 78.6% or makes a new high. Thin lines mark the latest swing\'s 0–100% levels.'
  if (method === 'cup')
    return 'While a cup and handle is forming, the shaded band runs from the deepest allowed handle low up to the rim (resistance). A close above the rim is the breakout; the dotted line is the measured target (rim + cup depth).'
  if (method === 'confluence')
    return 'Runs the 9, 20 and 50 MA, Fibonacci and cup-and-handle zones together. The shaded band is where at least two of their zones overlap, and a close inside it is an entry.'
  if (method === 'combo')
    return 'Needs a cup and handle and a Fibonacci support together: the shaded band is the 38.2%–50% retracement of the rally from the cup bottom to the rim, drawn on the handle. Thin lines are that rally\'s 0–100% levels; the dotted line is the measured target (rim + cup depth).'
  return ''
}
