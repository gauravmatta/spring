package com.example.screeners.util;

import static com.example.screeners.constants.AppConstants.MAX_CUP_BARS;
import static com.example.screeners.constants.AppConstants.MAX_HANDLE_BARS;
import static com.example.screeners.constants.AppConstants.MAX_HANDLE_RETRACE;
import static com.example.screeners.constants.AppConstants.MAX_PATTERN_CANDLES;
import static com.example.screeners.constants.AppConstants.MIN_CANDLES;
import static com.example.screeners.constants.AppConstants.MIN_CUP_BARS;
import static com.example.screeners.constants.AppConstants.MIN_CUP_DEPTH;
import static com.example.screeners.constants.AppConstants.MIN_HANDLE_BARS;
import static com.example.screeners.constants.AppConstants.MIN_HEIGHT;
import static com.example.screeners.constants.AppConstants.MIN_LOW_RISE;
import static com.example.screeners.constants.AppConstants.MAX_TRIANGLE_BOTTOM_BARS;
import static com.example.screeners.constants.AppConstants.MIN_TOUCH_SPAN;
import static com.example.screeners.constants.AppConstants.MIN_TRIANGLE_BOTTOM_BARS;
import static com.example.screeners.constants.AppConstants.MIN_TRIANGLE_BOTTOM_DECLINE;
import static com.example.screeners.constants.AppConstants.PIVOT_SPAN;
import static com.example.screeners.constants.AppConstants.RESISTANCE_TOLERANCE;
import static com.example.screeners.constants.AppConstants.RIM_TOLERANCE;
import static com.example.screeners.constants.AppConstants.SUPPORT_TOLERANCE;
import static com.example.screeners.constants.AppConstants.TOP_POSITION_MAX;
import static com.example.screeners.constants.AppConstants.TOP_POSITION_MIN;
import static com.example.screeners.constants.AppConstants.TRIANGLE_BOTTOM_DECLINE_BARS;
import static com.example.screeners.constants.AppConstants.TRIANGLE_BOTTOM_PIVOT_SPAN;
import static com.example.screeners.constants.AppConstants.TRIANGLE_LINE_TOLERANCE;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.CupAndHandleResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionSide;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.dtos.TriangleBottomResult;
import com.example.screeners.service.IndexQuoteService;

/**
 * Filters and checks for bullish patterns.
 */
public final class BullishPatternFilter {

	private BullishPatternFilter() {
	}

	/** Returns the strikes of the chain that match the bullish pattern. */
	public static List<OptionStrike> filter(OptionChain chain) {
		if (chain == null || chain.strikes() == null) {
			return List.of();
		}
		return chain.strikes().stream()
				.filter(BullishPatternFilter::isBullish)
				.toList();
	}

	/** TODO: define the bullish rule for a single strike. */
	static boolean isBullish(OptionStrike strike) {
		return false;
	}

	/** Checks one contract of a strike for a pattern; lets the filter be tested without NSE. */
	@FunctionalInterface
	public interface LegCheck {
		boolean matches(OptionStrike strike, OptionSide side) throws IOException;
	}

	/**
	 * Keeps only the contracts showing an ascending continuous pattern on their own live premium chart.
	 *
	 * Only the {@code strikesEachSide} strikes on either side of the one nearest the underlying value are
	 * checked (each check is an NSE request); strikes further out are dropped. A call or put is kept only
	 * if its pattern is detected, and a strike with neither side left is removed.
	 */
	public static OptionChain filterAscendingContinuousTrianglePattern(OptionChain chain, IndexQuoteService quotes,
			int timeframeMinutes, int strikesEachSide) throws IOException {
		return filterAscendingContinuousTrianglePattern(chain, strikesEachSide,
				(strike, side) -> ascendingContinuousTrianglePattern(strike, side, quotes, timeframeMinutes).detected());
	}

	/** {@link #filterAscendingContinuousTrianglePattern(OptionChain, IndexQuoteService, int, int)} with a custom check. */
	public static OptionChain filterAscendingContinuousTrianglePattern(OptionChain chain, int strikesEachSide,
			LegCheck check) throws IOException {
		if (chain == null || chain.strikes() == null || chain.strikes().isEmpty()) {
			return chain;
		}
		List<OptionStrike> strikes = chain.strikes();
		int atm = atmIndex(chain);

		List<OptionStrike> remaining = new ArrayList<>();
		int from = Math.max(0, atm - strikesEachSide);
		int to = Math.min(strikes.size() - 1, atm + strikesEachSide);
		for (OptionStrike strike : strikes.subList(from, to + 1)) {
			OptionLeg call = strike.call() != null && check.matches(strike, OptionSide.CALL) ? strike.call() : null;
			OptionLeg put = strike.put() != null && check.matches(strike, OptionSide.PUT) ? strike.put() : null;
			if (call != null || put != null) {
				remaining.add(new OptionStrike(strike.strike(), call, put));
			}
		}
		return new OptionChain(chain.symbol(), chain.expiry(), chain.underlyingValue(), chain.timestamp(),
				chain.expiryDates(), List.copyOf(remaining));
	}

	/** Index of the strike nearest the underlying value in a non-empty chain (strikes sorted ascending). */
	public static int atmIndex(OptionChain chain) {
		List<OptionStrike> strikes = chain.strikes();
		int atm = 0;
		for (int i = 1; i < strikes.size(); i++) {
			if (Math.abs(strikes.get(i).strike() - chain.underlyingValue())
					< Math.abs(strikes.get(atm).strike() - chain.underlyingValue())) {
				atm = i;
			}
		}
		return atm;
	}

	/**
	 * Removes the option listings that a cup and handle on the underlying index rules out.
	 *
	 * The pattern is bullish, so when it is detected the put (PE) side of every strike is dropped and
	 * only the calls remain. Strikes left with no listing are removed. The chain is returned unchanged
	 * when the pattern is not detected, or when a bearish pattern (inverted cup and handle, rounded
	 * top) is detected on the same chart: the signals conflict, so neither side is ruled out.
	 *
	 * @param bearishDetected whether any bearish pattern was detected on the same chart
	 */
	public static OptionChain filterOutCupAndHandle(OptionChain chain, CupAndHandleResult pattern,
			boolean bearishDetected) {
		if (chain == null || pattern == null || !pattern.detected() || bearishDetected) {
			return chain;
		}
		List<OptionStrike> remaining = chain.strikes().stream()
				.filter(strike -> strike.call() != null)
				.map(strike -> new OptionStrike(strike.strike(), strike.call(), null))
				.toList();
		return new OptionChain(chain.symbol(), chain.expiry(), chain.underlyingValue(), chain.timestamp(),
				chain.expiryDates(), remaining);
	}

	/**
	 * Checks an index's live chart for a cup and handle.
	 *
	 * @param index            index key: {@code nifty}, {@code banknifty} or {@code sensex}
	 * @param quotes           service used to fetch the index's live prices
	 * @param timeframeMinutes candle size of the chart to check: 1, 5, 15 or 30
	 * @throws IllegalArgumentException if the index or the timeframe is not supported
	 * @throws IOException              if the live prices can't be fetched
	 */
	public static CupAndHandleResult cupAndHandleCheck(String index, IndexQuoteService quotes,
			int timeframeMinutes) throws IOException {
		String key = index == null ? "" : index.toLowerCase();
		IndexQuoteService.Index meta = IndexQuoteService.INDICES.get(key);
		if (meta == null) {
			throw new IllegalArgumentException("Unknown index: " + index);
		}
		return cupAndHandleCheck(key, quotes.getIntradayCloses(meta.yahooSymbol(), timeframeMinutes),
				timeframeMinutes);
	}

	/** {@link #cupAndHandleCheck(String, List, int)} for 1-minute closes. */
	public static CupAndHandleResult cupAndHandleCheck(String index, List<Double> closes) {
		return cupAndHandleCheck(index, closes, 1);
	}

	/**
	 * Checks candle closes (oldest first) for a cup and handle, the mirror image of
	 * {@link BearishPatternFilter#invertedCupAndHandleCheck(String, List, int)}.
	 *
	 * The pattern is a rounded decline and recovery (the cup) whose two ends, the rims, sit at about the
	 * same level. It is followed by a small dip (the handle) that gives back at most half of the cup's
	 * depth. The rim level is the resistance line: a close above it confirms the breakout.
	 *
	 * When several cups qualify, the deepest one is reported.
	 *
	 * @param timeframeMinutes candle size of {@code closes}; scales the price limits
	 */
	public static CupAndHandleResult cupAndHandleCheck(String index, List<Double> closes, int timeframeMinutes) {
		int n = closes == null ? 0 : closes.size();
		double lastClose = n == 0 ? 0 : closes.get(n - 1);
		if (n < MIN_CUP_BARS + MIN_HANDLE_BARS + 1) {
			return CupAndHandleResult.notDetected(index, lastClose, "Not enough price history: " + n + " closes");
		}

		double scale = Math.sqrt(Math.max(1, timeframeMinutes));
		double rimTolerance = RIM_TOLERANCE * scale;
		double resistanceTolerance = SUPPORT_TOLERANCE * scale;
		double minCupDepth = MIN_CUP_DEPTH * scale;

		CupAndHandleResult best = null;
		double bestDepth = 0;

		// The handle runs from just after the right rim to the latest close.
		for (int r = n - 1 - MIN_HANDLE_BARS; r >= Math.max(MIN_CUP_BARS, n - 1 - MAX_HANDLE_BARS); r--) {
			double rightRim = closes.get(r);
			double handleLow = extreme(closes, r + 1, n - 1, false);
			// The handle must stay below resistance; only the latest close may break out above it.
			if (extreme(closes, r + 1, n - 2, true) > rightRim * (1 + resistanceTolerance)) {
				continue;
			}

			for (int l = r - MIN_CUP_BARS; l >= Math.max(0, r - MAX_CUP_BARS); l--) {
				double leftRim = closes.get(l);
				double higherRim = Math.max(leftRim, rightRim);
				if (Math.abs(leftRim - rightRim) / higherRim > rimTolerance) {
					continue;
				}

				int bottom = indexOfExtreme(closes, l, r, false);
				double cupBottom = closes.get(bottom);
				double position = (double) (bottom - l) / (r - l);
				if (position < TOP_POSITION_MIN || position > TOP_POSITION_MAX) {
					continue;
				}

				double depth = (leftRim + rightRim) / 2 - cupBottom;
				if (depth / higherRim < minCupDepth) {
					continue;
				}
				// The rims must be the cup's highs: nothing inside it closes noticeably above them.
				if (extreme(closes, l, r, true) > higherRim * (1 + resistanceTolerance)) {
					continue;
				}
				// The handle must dip below the right rim, but give back no more than half the depth.
				if (handleLow >= rightRim || rightRim - handleLow > MAX_HANDLE_RETRACE * depth) {
					continue;
				}

				if (depth > bestDepth) {
					bestDepth = depth;
					boolean breakout = lastClose > rightRim;
					best = new CupAndHandleResult(index, true, breakout, leftRim, cupBottom, rightRim,
							handleLow, round2(rightRim + depth), lastClose,
							breakout ? "Cup and handle with breakout above resistance"
									: "Cup and handle forming; no breakout above resistance yet");
				}
			}
		}

		return best != null ? best : CupAndHandleResult.notDetected(index, lastClose, "No cup and handle found");
	}

	/**
	 * Removes the option listings that a triangle bottom on the underlying index rules out.
	 *
	 * Like the cup and handle it is bullish: the put (PE) side of every strike is dropped. A triangle is neutral
	 * until it breaks, so only a confirmed breakout counts; a triangle still forming leaves the chain unchanged.
	 * The chain is also unchanged when a bearish pattern is detected on the same chart.
	 *
	 * @param bearishDetected whether any bearish pattern was detected on the same chart
	 */
	public static OptionChain filterOutTriangleBottom(OptionChain chain, TriangleBottomResult pattern,
			boolean bearishDetected) {
		if (chain == null || pattern == null || !pattern.breakoutConfirmed() || bearishDetected) {
			return chain;
		}
		List<OptionStrike> remaining = chain.strikes().stream()
				.filter(strike -> strike.call() != null)
				.map(strike -> new OptionStrike(strike.strike(), strike.call(), null))
				.toList();
		return new OptionChain(chain.symbol(), chain.expiry(), chain.underlyingValue(), chain.timestamp(),
				chain.expiryDates(), remaining);
	}

	/**
	 * Checks an index's live chart for a triangle bottom.
	 *
	 * @param index            index key: {@code nifty}, {@code banknifty} or {@code sensex}
	 * @param quotes           service used to fetch the index's live prices
	 * @param timeframeMinutes candle size of the chart to check: 1, 5, 15 or 30
	 * @throws IllegalArgumentException if the index or the timeframe is not supported
	 * @throws IOException              if the live prices can't be fetched
	 */
	public static TriangleBottomResult triangleBottomCheck(String index, IndexQuoteService quotes,
			int timeframeMinutes) throws IOException {
		String key = index == null ? "" : index.toLowerCase();
		IndexQuoteService.Index meta = IndexQuoteService.INDICES.get(key);
		if (meta == null) {
			throw new IllegalArgumentException("Unknown index: " + index);
		}
		return triangleBottomCheck(key, quotes.getIntradayCloses(meta.yahooSymbol(), timeframeMinutes),
				timeframeMinutes);
	}

	/**
	 * Checks candle closes (oldest first) for a triangle bottom.
	 *
	 * The swing highs keep coming lower (at least two) and the swing lows keep coming higher (at least two), so the
	 * two lines converge. It must follow a decline, and the triangle's first low must be the lowest close since that
	 * decline's peak: it is a bottom, not a pause on the way down. A close above the falling upper line confirms the
	 * breakout; until then it is reported as forming, unless price has already fallen out below the rising lower line.
	 * The latest candle is the possible breakout, so the triangle itself is everything before it.
	 *
	 * @param timeframeMinutes candle size of {@code closes}; scales the price limits
	 */
	public static TriangleBottomResult triangleBottomCheck(String index, List<Double> closes, int timeframeMinutes) {
		int n = closes == null ? 0 : closes.size();
		double lastClose = n == 0 ? 0 : closes.get(n - 1);
		if (n < MIN_TRIANGLE_BOTTOM_BARS + 2 * TRIANGLE_BOTTOM_PIVOT_SPAN + 2) {
			return TriangleBottomResult.notDetected(index, lastClose, "Not enough price history: " + n + " closes");
		}

		double scale = Math.sqrt(Math.max(1, timeframeMinutes));
		double lineTolerance = TRIANGLE_LINE_TOLERANCE * scale;
		double minDecline = MIN_TRIANGLE_BOTTOM_DECLINE * scale;

		int from = Math.max(0, n - 1 - MAX_TRIANGLE_BOTTOM_BARS);
		int to = n - 2;
		List<Integer> fallingHighs = trailingRun(closes,
				pivots(closes, from, to, true, TRIANGLE_BOTTOM_PIVOT_SPAN), true);
		List<Integer> risingLows = trailingRun(closes,
				pivots(closes, from, to, false, TRIANGLE_BOTTOM_PIVOT_SPAN), false);
		if (fallingHighs.size() < 2 || risingLows.size() < 2) {
			return TriangleBottomResult.notDetected(index, lastClose, "No two lower highs and two higher lows");
		}

		int h0 = fallingHighs.get(0);
		int h1 = fallingHighs.get(fallingHighs.size() - 1);
		int l0 = risingLows.get(0);
		int l1 = risingLows.get(risingLows.size() - 1);
		double topFirst = closes.get(h0);
		double lowFirst = closes.get(l0);
		double upperSlope = (closes.get(h1) - topFirst) / (h1 - h0);
		double lowerSlope = (closes.get(l1) - lowFirst) / (l1 - l0);

		int start = Math.min(h0, l0);
		if (Math.max(h1, l1) - start < MIN_TRIANGLE_BOTTOM_BARS) {
			return TriangleBottomResult.notDetected(index, lastClose, "Triangle is too short");
		}
		if (closes.get(l1) >= closes.get(h1)) {
			return TriangleBottomResult.notDetected(index, lastClose, "Triangle lines have already crossed");
		}

		// Between its anchors, no close may stray outside the triangle.
		for (int i = h0; i <= h1; i++) {
			if (closes.get(i) > (topFirst + upperSlope * (i - h0)) * (1 + lineTolerance)) {
				return TriangleBottomResult.notDetected(index, lastClose, "Price broke above the falling highs");
			}
		}
		for (int i = l0; i <= l1; i++) {
			if (closes.get(i) < (lowFirst + lowerSlope * (i - l0)) * (1 - lineTolerance)) {
				return TriangleBottomResult.notDetected(index, lastClose, "Price broke below the rising lows");
			}
		}

		// A bottom: the triangle follows a decline, and its first low is the lowest close since the decline's peak.
		int peak = indexOfExtreme(closes, Math.max(0, start - TRIANGLE_BOTTOM_DECLINE_BARS), start, true);
		double peakClose = closes.get(peak);
		if ((peakClose - lowFirst) / peakClose < minDecline) {
			return TriangleBottomResult.notDetected(index, lastClose, "No decline before the triangle");
		}
		if (extreme(closes, peak, to, false) < lowFirst * (1 - lineTolerance)) {
			return TriangleBottomResult.notDetected(index, lastClose,
					"Price made a lower low than the triangle's first low");
		}

		double upperNow = topFirst + upperSlope * (n - 1 - h0);
		double lowerNow = lowFirst + lowerSlope * (n - 1 - l0);
		if (upperNow <= lowerNow) {
			return TriangleBottomResult.notDetected(index, lastClose, "Triangle has already run out of room");
		}
		boolean breakout = lastClose > upperNow;
		if (!breakout && lastClose < lowerNow * (1 - lineTolerance)) {
			return TriangleBottomResult.notDetected(index, lastClose, "Price fell out of the triangle");
		}

		double height = (topFirst + upperSlope * (start - h0)) - (lowFirst + lowerSlope * (start - l0));
		return new TriangleBottomResult(index, true, breakout, round2(upperNow), round2(lowerNow),
				round2(upperNow + height), lastClose,
				breakout ? "Triangle bottom with breakout above the falling highs"
						: "Triangle bottom forming; no breakout above the falling highs yet");
	}

	/**
	 * The latest run of pivots that keeps going the same way: each swing high lower than the one before
	 * ({@code falling}), or each swing low higher.
	 */
	private static List<Integer> trailingRun(List<Double> closes, List<Integer> pivots, boolean falling) {
		int first = pivots.size() - 1;
		while (first > 0) {
			double before = closes.get(pivots.get(first - 1));
			double after = closes.get(pivots.get(first));
			if (falling ? before > after : before < after) {
				first--;
			}
			else {
				break;
			}
		}
		return pivots.subList(Math.max(first, 0), pivots.size());
	}

	private static int indexOfExtreme(List<Double> values, int from, int to, boolean highest) {
		int best = from;
		for (int i = from + 1; i <= to; i++) {
			if (highest ? values.get(i) > values.get(best) : values.get(i) < values.get(best)) {
				best = i;
			}
		}
		return best;
	}

	private static double extreme(List<Double> values, int from, int to, boolean highest) {
		return values.get(indexOfExtreme(values, from, to, highest));
	}

	/**
	 * Checks one side of a strike for an ascending continuous pattern (ascending triangle) on that
	 * contract's live intraday premium chart.
	 *
	 * @param strike           the strike to check
	 * @param side             which contract of the strike: {@link OptionSide#CALL} or {@link OptionSide#PUT}
	 * @param quotes           service used to fetch the contract's intraday prices from NSE
	 * @param timeframeMinutes candle size: 1, 5, 15 or 30
	 * @throws IllegalArgumentException if the timeframe is not supported
	 * @throws IOException              if the contract's prices can't be fetched
	 */
	public static AscendingContinuousPatternResult ascendingContinuousTrianglePattern(OptionStrike strike, OptionSide side,
			IndexQuoteService quotes, int timeframeMinutes) throws IOException {
		return ascendingContinuousTrianglePattern(strike, side, quotes, timeframeMinutes, 1);
	}

	/**
	 * {@link #ascendingContinuousTrianglePattern(OptionStrike, OptionSide, IndexQuoteService, int)} that accepts a
	 * breakout up to {@code breakoutWithinCandles} candles ago; see
	 * {@link #ascendingContinuousTrianglePattern(String, List, int)}.
	 */
	public static AscendingContinuousPatternResult ascendingContinuousTrianglePattern(OptionStrike strike, OptionSide side,
			IndexQuoteService quotes, int timeframeMinutes, int breakoutWithinCandles) throws IOException {
		OptionLeg leg = strike == null || side == null ? null : side.of(strike);
		if (leg == null || leg.identifier() == null || leg.identifier().isBlank()) {
			String which = strike == null ? "strike" : strike.strike() + " " + (side == OptionSide.PUT ? "PE" : "CE");
			return AscendingContinuousPatternResult.notDetected(null, 0, "No listed contract for " + which);
		}
		List<Double> closes = quotes.getOptionIntradayCloses(leg.identifier(), timeframeMinutes);
		return ascendingContinuousTrianglePattern(leg.identifier(), closes, breakoutWithinCandles);
	}

	/**
	 * Checks candle closes (oldest first) for an ascending continuous pattern, i.e. an ascending
	 * triangle: a bullish continuation pattern.
	 *
	 * The swing highs keep stopping at about the same level (flat resistance, touched at least
	 * twice) while the swing lows after the first touch keep rising (at least two higher lows).
	 * Buyers step in at ever higher prices until they push through resistance; a close above it
	 * confirms the breakout. Until then the pattern is reported as forming, as long as the price
	 * hasn't fallen back below the latest higher low.
	 */
	public static AscendingContinuousPatternResult ascendingContinuousTrianglePattern(String identifier, List<Double> closes) {
		return detectTriangle(identifier, closes);
	}

	/**
	 * {@link #ascendingContinuousTrianglePattern(String, List)} that also accepts a breakout that happened up to
	 * {@code breakoutWithinCandles} candles ago.
	 *
	 * A breakout {@code k} candles ago means the candle {@code k - 1} before the latest is the first to close above
	 * resistance, and every close since then is still above it. A breakout that has already fallen back below
	 * resistance is a failed one and is not reported. The result carries the real latest close, so the "not
	 * chasing" check still measures how far price has run since.
	 *
	 * @param breakoutWithinCandles 1 accepts only a breakout on the latest candle (the plain check), 2 also the
	 *                              candle before, and so on
	 */
	public static AscendingContinuousPatternResult ascendingContinuousTrianglePattern(String identifier,
			List<Double> closes, int breakoutWithinCandles) {
		AscendingContinuousPatternResult latest = detectTriangle(identifier, closes);
		if (latest.breakoutConfirmed() || closes == null) {
			return latest;
		}
		int n = closes.size();
		for (int ago = 2; ago <= breakoutWithinCandles && ago <= n; ago++) {
			// The pattern as it looked when the breakout candle was the newest one.
			AscendingContinuousPatternResult then = detectTriangle(identifier, closes.subList(0, n - ago + 1));
			if (!then.breakoutConfirmed()) {
				continue;
			}
			boolean holding = closes.subList(n - ago + 1, n).stream().allMatch(c -> c > then.resistance());
			if (holding) {
				return new AscendingContinuousPatternResult(identifier, true, true, then.resistance(),
						then.risingLows(), then.target(), closes.get(n - 1),
						"Ascending continuous pattern broke out " + ago + " candles ago and is holding above resistance",
						ago);
			}
		}
		return latest;
	}

	/** The pattern as of the newest candle; a breakout, if any, is on that candle. */
	private static AscendingContinuousPatternResult detectTriangle(String identifier, List<Double> closes) {
		int n = closes == null ? 0 : closes.size();
		double lastClose = n == 0 ? 0 : closes.get(n - 1);
		if (n < MIN_CANDLES) {
			return AscendingContinuousPatternResult.notDetected(identifier, lastClose,
					"Not enough price history: " + n + " candles");
		}

		// The latest candle is the possible breakout, so the triangle itself is everything before it.
		int from = Math.max(0, n - 1 - MAX_PATTERN_CANDLES);
		int to = n - 2;
		List<Integer> highs = pivots(closes, from, to, true);
		List<Integer> lows = pivots(closes, from, to, false);
		if (highs.size() < 2) {
			return AscendingContinuousPatternResult.notDetected(identifier, lastClose, "Fewer than two swing highs");
		}

		// Flat resistance: the swing highs within tolerance of the highest one.
		double resistance = highs.stream().mapToDouble(closes::get).max().orElseThrow();
		List<Integer> touches = highs.stream()
				.filter(i -> closes.get(i) >= resistance * (1 - RESISTANCE_TOLERANCE))
				.toList();
		if (touches.size() < 2) {
			return AscendingContinuousPatternResult.notDetected(identifier, lastClose,
					"Swing highs don't line up at a flat resistance");
		}
		int firstTouch = touches.get(0);
		if (touches.get(touches.size() - 1) - firstTouch < MIN_TOUCH_SPAN) {
			return AscendingContinuousPatternResult.notDetected(identifier, lastClose,
					"Resistance touches are too close together");
		}
		// Nothing inside the triangle may close clearly above resistance.
		for (int i = firstTouch; i <= to; i++) {
			if (closes.get(i) > resistance * (1 + RESISTANCE_TOLERANCE)) {
				return AscendingContinuousPatternResult.notDetected(identifier, lastClose,
						"Price already broke above resistance inside the pattern");
			}
		}

		// Rising support: every swing low after the first touch is higher than the one before.
		List<Integer> supportLows = lows.stream().filter(i -> i > firstTouch).toList();
		if (supportLows.size() < 2) {
			return AscendingContinuousPatternResult.notDetected(identifier, lastClose,
					"Fewer than two swing lows after the first resistance touch");
		}
		for (int k = 1; k < supportLows.size(); k++) {
			if (closes.get(supportLows.get(k)) <= closes.get(supportLows.get(k - 1)) * (1 + MIN_LOW_RISE)) {
				return AscendingContinuousPatternResult.notDetected(identifier, lastClose, "Swing lows are not rising");
			}
		}

		double firstLow = closes.get(supportLows.get(0));
		double lastLow = closes.get(supportLows.get(supportLows.size() - 1));
		double height = resistance - firstLow;
		if (height / resistance < MIN_HEIGHT) {
			return AscendingContinuousPatternResult.notDetected(identifier, lastClose, "Triangle is too shallow");
		}
		if (lastLow >= resistance * (1 - RESISTANCE_TOLERANCE)) {
			return AscendingContinuousPatternResult.notDetected(identifier, lastClose,
					"Rising lows have already reached resistance");
		}

		boolean breakout = lastClose > resistance;
		if (!breakout && lastClose < lastLow) {
			return AscendingContinuousPatternResult.notDetected(identifier, lastClose,
					"Price fell back below the latest higher low");
		}

		List<Double> risingLows = new ArrayList<>();
		supportLows.forEach(i -> risingLows.add(closes.get(i)));
		return new AscendingContinuousPatternResult(identifier, true, breakout, resistance, List.copyOf(risingLows),
				round2(resistance + height), lastClose,
				breakout ? "Ascending continuous pattern with breakout above resistance"
						: "Ascending continuous pattern forming; no breakout above resistance yet",
				breakout ? 1 : 0);
	}

	/**
	 * Indices of swing highs (or lows) in {@code from..to}: closes that are the strict extreme of the
	 * {@link com.example.screeners.constants.AppConstants#PIVOT_SPAN} candles before them and at least equal to the ones after. A pivot needs
	 * that many candles on each side, so the edges of the range can't be pivots.
	 */
	private static List<Integer> pivots(List<Double> closes, int from, int to, boolean highs) {
		return pivots(closes, from, to, highs, PIVOT_SPAN);
	}

	/** {@link #pivots(List, int, int, boolean)} comparing {@code span} candles on each side. */
	private static List<Integer> pivots(List<Double> closes, int from, int to, boolean highs, int span) {
		List<Integer> result = new ArrayList<>();
		for (int i = from + span; i <= to - span; i++) {
			double v = closes.get(i);
			boolean pivot = true;
			for (int j = i - span; j < i && pivot; j++) {
				pivot = highs ? v > closes.get(j) : v < closes.get(j);
			}
			for (int j = i + 1; j <= i + span && pivot; j++) {
				pivot = highs ? v >= closes.get(j) : v <= closes.get(j);
			}
			if (pivot) {
				result.add(i);
			}
		}
		return result;
	}

	private static double round2(double v) {
		return Math.round(v * 100.0) / 100.0;
	}
}
