package com.example.screeners.constants;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

/** Non-API constants: limits, cache lifetimes and pattern-detection thresholds. */
public final class AppConstants {

	private AppConstants() {
	}

	// ---- Options controller ----

	public static final int STRIKES_EACH_SIDE = 5;
	/** Candle sizes, in minutes, that the pattern check accepts; these match the frontend dropdown. */
	public static final Set<Integer> TIMEFRAMES = Set.of(1, 5, 15, 30);

	// ---- Index quote service ----

	public static final Duration QUOTE_TTL = Duration.ofSeconds(5);
	public static final Duration CHAIN_TTL = Duration.ofSeconds(30);
	/** Short enough that each new bar is picked up; the frontend refreshes at most once a minute. */
	public static final Duration INTRADAY_TTL = Duration.ofSeconds(30);
	/**
	 * Candle sizes (minutes) Yahoo serves, with the history range fetched for each. 1-minute data is
	 * only available for a few days, so one session is used; longer candles need about a month to
	 * have enough bars for a cup and handle.
	 */
	public static final Map<Integer, String> YAHOO_RANGES = Map.of(1, "1d", 5, "1mo", 15, "1mo", 30, "1mo");
	/** filterBulls checks this many strikes on each side of the money (each check is an NSE request). */
	public static final int BULL_CHECK_STRIKES_EACH_SIDE = 10;
	public static final String BROWSER_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
			+ "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";

	// ---- Bullish pattern: ascending continuous pattern (ascending triangle) ----
	// Limits are fractions of the option's premium, so they work for cheap and expensive strikes alike.

	/** A swing high or low must be the extreme of this many candles on each side. */
	public static final int PIVOT_SPAN = 2;
	/** Fewest candles needed to look for the pattern at all. */
	public static final int MIN_CANDLES = 12;
	/** The triangle must form within the most recent 60 candles. */
	public static final int MAX_PATTERN_CANDLES = 60;
	/** First and last resistance touches must be at least 5 candles apart. */
	public static final int MIN_TOUCH_SPAN = 5;
	/** Swing highs within 2% of the highest one count as touching the same flat resistance. */
	public static final double RESISTANCE_TOLERANCE = 0.02;
	/** Each swing low must be at least 1% above the previous one. */
	public static final double MIN_LOW_RISE = 0.01;
	/** The triangle must be at least 5% tall, from resistance down to its first rising low. */
	public static final double MIN_HEIGHT = 0.05;

	// ---- Bearish pattern: inverted cup and handle ----
	// Bar counts apply to any candle size: on the 5-minute chart a 20-bar cup lasts 100 minutes.

	/** The cup spans 20 to 120 candles. */
	public static final int MIN_CUP_BARS = 20;
	public static final int MAX_CUP_BARS = 120;
	/** The handle spans 3 to 30 candles. */
	public static final int MIN_HANDLE_BARS = 3;
	public static final int MAX_HANDLE_BARS = 30;

	// Price limits below are for the 1-minute chart and grow with the square root of the candle
	// size (price moves scale roughly that way), e.g. 2.2x on the 5-minute chart.

	/** Left and right rims must be within 0.15% of each other (~40 Nifty points). */
	public static final double RIM_TOLERANCE = 0.0015;
	/** Closes inside the cup, and in the handle before the latest close, may dip at most 0.05% below the rims. */
	public static final double SUPPORT_TOLERANCE = 0.0005;
	/** The cup top must be at least 0.2% above the rims (~50 Nifty points). */
	public static final double MIN_CUP_DEPTH = 0.002;

	// Ratios that don't depend on the candle size.
	/** The handle may rally back at most half of the cup depth. */
	public static final double MAX_HANDLE_RETRACE = 0.5;
	/** The cup top must sit in the middle half of the cup, which keeps the cup rounded. */
	public static final double TOP_POSITION_MIN = 0.25;
	public static final double TOP_POSITION_MAX = 0.75;

	// ---- Bearish pattern: rounded top ----
	// Uses the cup bar counts, rim and depth limits above; it is the inverted cup without a handle.

	/** At least 60% of the arc's candles must close in its upper half, which tells a rounded top from a sharp spike. */
	public static final double ROUNDED_TOP_MIN_WIDTH = 0.6;

	// ---- Bearish pattern: rectangle ----
	// Uses the cup bar counts (range of 20 to 120 candles), the support tolerance and the minimum
	// depth above; a breakdown must come within the last MAX_HANDLE_BARS candles.

	/** A close within this share of the rectangle's height from its top (or bottom) touches resistance (or support). */
	public static final double RECT_TOUCH_BAND = 0.15;
	/** Resistance and support must each be touched at least twice. */
	public static final int RECT_MIN_TOUCHES = 2;
	/** Touches must be at least 5 candles apart, so one slow approach counts once. */
	public static final int RECT_MIN_TOUCH_GAP = 5;
	/** The rectangle may be at most 1% tall on the 1-minute chart (scaled like the other price limits). */
	public static final double RECT_MAX_HEIGHT = 0.01;
}
