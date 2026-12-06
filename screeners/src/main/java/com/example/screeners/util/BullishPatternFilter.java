package com.example.screeners.util;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionSide;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.service.IndexQuoteService;

/**
 * Filters and checks for bullish patterns.
 */
public final class BullishPatternFilter {

	// ---- Ascending continuous pattern (ascending triangle) ----
	// Limits are fractions of the option's premium, so they work for cheap and expensive strikes alike.

	/** A swing high or low must be the extreme of this many candles on each side. */
	static final int PIVOT_SPAN = 2;
	/** Fewest candles needed to look for the pattern at all. */
	static final int MIN_CANDLES = 12;
	/** The triangle must form within the most recent 60 candles. */
	static final int MAX_PATTERN_CANDLES = 60;
	/** First and last resistance touches must be at least 5 candles apart. */
	static final int MIN_TOUCH_SPAN = 5;
	/** Swing highs within 2% of the highest one count as touching the same flat resistance. */
	static final double RESISTANCE_TOLERANCE = 0.02;
	/** Each swing low must be at least 1% above the previous one. */
	static final double MIN_LOW_RISE = 0.01;
	/** The triangle must be at least 5% tall, from resistance down to its first rising low. */
	static final double MIN_HEIGHT = 0.05;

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
		int atm = 0;
		for (int i = 1; i < strikes.size(); i++) {
			if (Math.abs(strikes.get(i).strike() - chain.underlyingValue())
					< Math.abs(strikes.get(atm).strike() - chain.underlyingValue())) {
				atm = i;
			}
		}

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
		OptionLeg leg = strike == null || side == null ? null : side.of(strike);
		if (leg == null || leg.identifier() == null || leg.identifier().isBlank()) {
			String which = strike == null ? "strike" : strike.strike() + " " + (side == OptionSide.PUT ? "PE" : "CE");
			return AscendingContinuousPatternResult.notDetected(null, 0, "No listed contract for " + which);
		}
		List<Double> closes = quotes.getOptionIntradayCloses(leg.identifier(), timeframeMinutes);
		return ascendingContinuousTrianglePattern(leg.identifier(), closes);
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
						: "Ascending continuous pattern forming; no breakout above resistance yet");
	}

	/**
	 * Indices of swing highs (or lows) in {@code from..to}: closes that are the strict extreme of the
	 * {@link #PIVOT_SPAN} candles before them and at least equal to the ones after. A pivot needs
	 * that many candles on each side, so the edges of the range can't be pivots.
	 */
	private static List<Integer> pivots(List<Double> closes, int from, int to, boolean highs) {
		List<Integer> result = new ArrayList<>();
		for (int i = from + PIVOT_SPAN; i <= to - PIVOT_SPAN; i++) {
			double v = closes.get(i);
			boolean pivot = true;
			for (int j = i - PIVOT_SPAN; j < i && pivot; j++) {
				pivot = highs ? v > closes.get(j) : v < closes.get(j);
			}
			for (int j = i + 1; j <= i + PIVOT_SPAN && pivot; j++) {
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
