package com.example.screeners.util;

import static com.example.screeners.constants.AppConstants.MAX_CUP_BARS;
import static com.example.screeners.constants.AppConstants.MAX_HANDLE_BARS;
import static com.example.screeners.constants.AppConstants.MAX_HANDLE_RETRACE;
import static com.example.screeners.constants.AppConstants.MIN_CUP_BARS;
import static com.example.screeners.constants.AppConstants.MIN_CUP_DEPTH;
import static com.example.screeners.constants.AppConstants.MIN_HANDLE_BARS;
import static com.example.screeners.constants.AppConstants.RIM_TOLERANCE;
import static com.example.screeners.constants.AppConstants.ROUNDED_TOP_MIN_WIDTH;
import static com.example.screeners.constants.AppConstants.SUPPORT_TOLERANCE;
import static com.example.screeners.constants.AppConstants.TOP_POSITION_MAX;
import static com.example.screeners.constants.AppConstants.TOP_POSITION_MIN;

import java.io.IOException;
import java.util.List;

import com.example.screeners.dtos.InvertedCupAndHandleResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.dtos.RoundedTopResult;
import com.example.screeners.service.IndexQuoteService;

/**
 * Filters and checks for bearish patterns.
 */
public final class BearishPatternFilter {

	private BearishPatternFilter() {
	}

	/** Returns the strikes of the chain that match the bearish pattern. */
	public static List<OptionStrike> filter(OptionChain chain) {
		if (chain == null || chain.strikes() == null) {
			return List.of();
		}
		return chain.strikes().stream()
				.filter(BearishPatternFilter::isBearish)
				.toList();
	}

	/** TODO: define the bearish rule for a single strike. */
	static boolean isBearish(OptionStrike strike) {
		return false;
	}

	/**
	 * Removes the option listings that an inverted cup and handle on the underlying index rules out.
	 *
	 * The pattern is bearish, so when it is detected the call (CE) side of every strike is dropped
	 * and only the puts remain. Strikes left with no listing are removed. When the pattern is not
	 * detected the chain is returned unchanged.
	 */
	public static OptionChain filterOutInvertedCupAndHandle(OptionChain chain, InvertedCupAndHandleResult pattern) {
		if (chain == null || pattern == null || !pattern.detected()) {
			return chain;
		}
		List<OptionStrike> remaining = chain.strikes().stream()
				.filter(strike -> strike.put() != null)
				.map(strike -> new OptionStrike(strike.strike(), null, strike.put()))
				.toList();
		return new OptionChain(chain.symbol(), chain.expiry(), chain.underlyingValue(), chain.timestamp(),
				chain.expiryDates(), remaining);
	}

	/**
	 * Removes the option listings that a rounded top on the underlying index rules out. Like the
	 * inverted cup and handle it is bearish: when detected, the call (CE) side of every strike is dropped
	 * and only the puts remain. The chain is returned unchanged when the pattern is not detected.
	 */
	public static OptionChain filterOutRoundedTop(OptionChain chain, RoundedTopResult pattern) {
		if (chain == null || pattern == null || !pattern.detected()) {
			return chain;
		}
		List<OptionStrike> remaining = chain.strikes().stream()
				.filter(strike -> strike.put() != null)
				.map(strike -> new OptionStrike(strike.strike(), null, strike.put()))
				.toList();
		return new OptionChain(chain.symbol(), chain.expiry(), chain.underlyingValue(), chain.timestamp(),
				chain.expiryDates(), remaining);
	}

	/**
	 * Checks an index's live chart for a rounded top.
	 *
	 * @param index            index key: {@code nifty}, {@code banknifty} or {@code sensex}
	 * @param quotes           service used to fetch the index's live prices
	 * @param timeframeMinutes candle size of the chart to check: 1, 5, 15 or 30
	 * @throws IllegalArgumentException if the index or the timeframe is not supported
	 * @throws IOException              if the live prices can't be fetched
	 */
	public static RoundedTopResult roundedTopCheck(String index, IndexQuoteService quotes, int timeframeMinutes)
			throws IOException {
		String key = index == null ? "" : index.toLowerCase();
		IndexQuoteService.Index meta = IndexQuoteService.INDICES.get(key);
		if (meta == null) {
			throw new IllegalArgumentException("Unknown index: " + index);
		}
		return roundedTopCheck(key, quotes.getIntradayCloses(meta.yahooSymbol(), timeframeMinutes),
				timeframeMinutes);
	}

	/** {@link #roundedTopCheck(String, List, int)} for 1-minute closes. */
	public static RoundedTopResult roundedTopCheck(String index, List<Double> closes) {
		return roundedTopCheck(index, closes, 1);
	}

	/**
	 * Checks candle closes (oldest first) for a rounded top: a gradual rally and decline that forms an
	 * arc whose two ends, the rims, sit at about the same level. It is the inverted cup and handle
	 * without the handle. The arc ends before the latest close, within the last {@code MAX_HANDLE_BARS}
	 * candles. The rim level is the support line: a close below it confirms the breakdown.
	 *
	 * Unlike a sharp spike or an inverted V, the price spends most of the arc near its top: at least
	 * {@code ROUNDED_TOP_MIN_WIDTH} of its candles close in the upper half. When several arcs qualify,
	 * the tallest one is reported.
	 *
	 * @param timeframeMinutes candle size of {@code closes}; scales the price limits
	 */
	public static RoundedTopResult roundedTopCheck(String index, List<Double> closes, int timeframeMinutes) {
		int n = closes == null ? 0 : closes.size();
		double lastClose = n == 0 ? 0 : closes.get(n - 1);
		if (n < MIN_CUP_BARS + 2) {
			return RoundedTopResult.notDetected(index, lastClose, "Not enough price history: " + n + " closes");
		}

		double scale = Math.sqrt(Math.max(1, timeframeMinutes));
		double rimTolerance = RIM_TOLERANCE * scale;
		double supportTolerance = SUPPORT_TOLERANCE * scale;
		double minDepth = MIN_CUP_DEPTH * scale;

		RoundedTopResult best = null;
		double bestDepth = 0;

		for (int r = n - 2; r >= Math.max(MIN_CUP_BARS, n - 1 - MAX_HANDLE_BARS); r--) {
			double rightRim = closes.get(r);
			// No rally back above the rim after the arc has ended.
			if (max(closes, r + 1, n - 1) > rightRim * (1 + supportTolerance)) {
				continue;
			}

			for (int l = r - MIN_CUP_BARS; l >= Math.max(0, r - MAX_CUP_BARS); l--) {
				double leftRim = closes.get(l);
				double lowerRim = Math.min(leftRim, rightRim);
				if (Math.abs(leftRim - rightRim) / Math.max(leftRim, rightRim) > rimTolerance) {
					continue;
				}

				int topIndex = argMax(closes, l, r);
				double top = closes.get(topIndex);
				double position = (double) (topIndex - l) / (r - l);
				if (position < TOP_POSITION_MIN || position > TOP_POSITION_MAX) {
					continue;
				}

				double depth = top - (leftRim + rightRim) / 2;
				if (depth / top < minDepth) {
					continue;
				}
				// The rims must be the arc's lows: nothing inside it closes noticeably below them.
				if (min(closes, l, r) < lowerRim * (1 - supportTolerance)) {
					continue;
				}
				// Rounded, not pointed: most of the arc's candles close in its upper half.
				double middle = top - depth / 2;
				int upper = 0;
				for (int i = l; i <= r; i++) {
					if (closes.get(i) >= middle) {
						upper++;
					}
				}
				if ((double) upper / (r - l + 1) < ROUNDED_TOP_MIN_WIDTH) {
					continue;
				}

				if (depth > bestDepth) {
					bestDepth = depth;
					boolean breakdown = lastClose < rightRim;
					best = new RoundedTopResult(index, true, breakdown, leftRim, top, rightRim,
							round2(rightRim - depth), lastClose,
							breakdown ? "Rounded top with breakdown below support"
									: "Rounded top forming; no breakdown below support yet");
				}
			}
		}

		return best != null ? best : RoundedTopResult.notDetected(index, lastClose, "No rounded top found");
	}

	/**
	 * Checks an index's live chart for an inverted cup and handle.
	 *
	 * @param index            index key: {@code nifty}, {@code banknifty} or {@code sensex}
	 * @param quotes           service used to fetch the index's live prices
	 * @param timeframeMinutes candle size of the chart to check: 1, 5, 15 or 30
	 * @throws IllegalArgumentException if the index or the timeframe is not supported
	 * @throws IOException              if the live prices can't be fetched
	 */
	public static InvertedCupAndHandleResult invertedCupAndHandleCheck(String index, IndexQuoteService quotes,
			int timeframeMinutes) throws IOException {
		String key = index == null ? "" : index.toLowerCase();
		IndexQuoteService.Index meta = IndexQuoteService.INDICES.get(key);
		if (meta == null) {
			throw new IllegalArgumentException("Unknown index: " + index);
		}
		return invertedCupAndHandleCheck(key, quotes.getIntradayCloses(meta.yahooSymbol(), timeframeMinutes),
				timeframeMinutes);
	}

	/** {@link #invertedCupAndHandleCheck(String, IndexQuoteService, int)} on the 1-minute chart. */
	public static InvertedCupAndHandleResult invertedCupAndHandleCheck(String index, IndexQuoteService quotes)
			throws IOException {
		return invertedCupAndHandleCheck(index, quotes, 1);
	}

	/** {@link #invertedCupAndHandleCheck(String, List, int)} for 1-minute closes. */
	public static InvertedCupAndHandleResult invertedCupAndHandleCheck(String index, List<Double> closes) {
		return invertedCupAndHandleCheck(index, closes, 1);
	}

	/**
	 * Checks candle closes (oldest first) for an inverted cup and handle.
	 *
	 * The pattern is a rounded rally and decline (the inverted cup) whose two ends, the rims,
	 * sit at about the same level. It is followed by a small rally (the handle) that recovers
	 * at most half of the cup's depth. The rim level is the support line: a close below it
	 * confirms the breakdown.
	 *
	 * When several cups qualify, the deepest one is reported.
	 *
	 * @param timeframeMinutes candle size of {@code closes}; scales the price limits
	 */
	public static InvertedCupAndHandleResult invertedCupAndHandleCheck(String index, List<Double> closes,
			int timeframeMinutes) {
		int n = closes == null ? 0 : closes.size();
		double lastClose = n == 0 ? 0 : closes.get(n - 1);
		if (n < MIN_CUP_BARS + MIN_HANDLE_BARS + 1) {
			return InvertedCupAndHandleResult.notDetected(index, lastClose,
					"Not enough price history: " + n + " closes");
		}

		double scale = Math.sqrt(Math.max(1, timeframeMinutes));
		double rimTolerance = RIM_TOLERANCE * scale;
		double supportTolerance = SUPPORT_TOLERANCE * scale;
		double minCupDepth = MIN_CUP_DEPTH * scale;

		InvertedCupAndHandleResult best = null;
		double bestDepth = 0;

		// The handle runs from just after the right rim to the latest close.
		for (int r = n - 1 - MIN_HANDLE_BARS; r >= Math.max(MIN_CUP_BARS, n - 1 - MAX_HANDLE_BARS); r--) {
			double rightRim = closes.get(r);
			double handleHigh = max(closes, r + 1, n - 1);
			// The handle must hold above support; only the latest close may break below it.
			if (min(closes, r + 1, n - 2) < rightRim * (1 - supportTolerance)) {
				continue;
			}

			for (int l = r - MIN_CUP_BARS; l >= Math.max(0, r - MAX_CUP_BARS); l--) {
				double leftRim = closes.get(l);
				double lowerRim = Math.min(leftRim, rightRim);
				if (Math.abs(leftRim - rightRim) / Math.max(leftRim, rightRim) > rimTolerance) {
					continue;
				}

				int top = argMax(closes, l, r);
				double cupTop = closes.get(top);
				double position = (double) (top - l) / (r - l);
				if (position < TOP_POSITION_MIN || position > TOP_POSITION_MAX) {
					continue;
				}

				double depth = cupTop - (leftRim + rightRim) / 2;
				if (depth / cupTop < minCupDepth) {
					continue;
				}
				// The rims must be the cup's lows: nothing inside it closes noticeably below them.
				if (min(closes, l, r) < lowerRim * (1 - supportTolerance)) {
					continue;
				}
				// The handle must rally above the right rim, but recover no more than half the depth.
				if (handleHigh <= rightRim || handleHigh - rightRim > MAX_HANDLE_RETRACE * depth) {
					continue;
				}

				if (depth > bestDepth) {
					bestDepth = depth;
					boolean breakdown = lastClose < rightRim;
					best = new InvertedCupAndHandleResult(index, true, breakdown, leftRim, cupTop, rightRim,
							handleHigh, round2(rightRim - depth), lastClose,
							breakdown ? "Inverted cup and handle with breakdown below support"
									: "Inverted cup and handle forming; no breakdown below support yet");
				}
			}
		}

		return best != null ? best
				: InvertedCupAndHandleResult.notDetected(index, lastClose, "No inverted cup and handle found");
	}

	private static int argMax(List<Double> values, int from, int to) {
		int best = from;
		for (int i = from + 1; i <= to; i++) {
			if (values.get(i) > values.get(best)) {
				best = i;
			}
		}
		return best;
	}

	private static double max(List<Double> values, int from, int to) {
		return values.get(argMax(values, from, to));
	}

	private static double min(List<Double> values, int from, int to) {
		double min = values.get(from);
		for (int i = from + 1; i <= to; i++) {
			min = Math.min(min, values.get(i));
		}
		return min;
	}

	private static double round2(double v) {
		return Math.round(v * 100.0) / 100.0;
	}
}
