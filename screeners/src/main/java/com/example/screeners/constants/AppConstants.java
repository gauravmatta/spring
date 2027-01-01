package com.example.screeners.constants;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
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
	/**
	 * Candle sizes, in seconds, for option contracts only. They are built from NSE's premium ticks, which arrive about
	 * every 10 seconds; Yahoo's index candles are never finer than a minute.
	 */
	public static final Set<Integer> TICK_CANDLE_SECONDS = Set.of(10);

	// ---- Index quote service ----

	public static final Duration QUOTE_TTL = Duration.ofSeconds(5);
	public static final Duration CHAIN_TTL = Duration.ofSeconds(30);
	/** Short enough that each new bar is picked up; the frontend refreshes at most once a minute. */
	public static final Duration INTRADAY_TTL = Duration.ofSeconds(30);
	/** Candle charts poll every second, so their source data is cached only briefly. */
	public static final Duration LIVE_CANDLE_TTL = Duration.ofSeconds(1);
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

	// ---- Bullish pattern: triangle bottom (on the index's chart) ----
	// A decline that flattens into lower highs and higher lows, then breaks up through the falling upper line.
	// Price limits are for the 1-minute chart and grow with the square root of the candle size.

	/** A swing high or low must be the extreme of this many candles on each side; index charts are noisier than premiums. */
	public static final int TRIANGLE_BOTTOM_PIVOT_SPAN = 3;
	/** The triangle, from its first to its last swing point, must last at least this many candles. */
	public static final int MIN_TRIANGLE_BOTTOM_BARS = 15;
	/** Only the latest 120 candles are searched for the triangle. */
	public static final int MAX_TRIANGLE_BOTTOM_BARS = 120;
	/** The decline is measured from the highest close this many candles before the triangle starts. */
	public static final int TRIANGLE_BOTTOM_DECLINE_BARS = 60;
	/** The decline into the triangle must be at least 0.2% (~50 Nifty points). */
	public static final double MIN_TRIANGLE_BOTTOM_DECLINE = 0.002;
	/** Closes between the swing points may stray this far outside the triangle's lines. */
	public static final double TRIANGLE_LINE_TOLERANCE = 0.001;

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

	// ---- Buyable now: contracts actionable at this moment ----

	public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	/** NSE's regular equity-derivatives session. */
	public static final LocalTime MARKET_OPEN = LocalTime.of(9, 15);
	public static final LocalTime MARKET_CLOSE = LocalTime.of(15, 30);
	/** Default for the {@code cutoff} request parameter: no new entries this many minutes before the close. */
	public static final int LAST_ENTRY_CUTOFF_MIN = 15;
	/** Largest {@code cutoff} accepted, so a typo can't silently close the whole session. */
	public static final int MAX_LAST_ENTRY_CUTOFF_MIN = 120;
	/** Default for the {@code breakout} request parameter: the breakout must be on the latest candle. */
	public static final int DEFAULT_BREAKOUT_CANDLES = 1;
	/** Largest {@code breakout} accepted: a breakout on any of the last 3 candles that is still holding. */
	public static final int MAX_BREAKOUT_CANDLES = 3;
	/** The latest premium tick may be at most this many candles of the chosen timeframe old. */
	public static final int MAX_TICK_AGE_CANDLES = 2;
	/** Not chasing: the latest close may have used at most this share of the pattern's height above resistance. */
	public static final double MAX_CHASE_FRACTION = 0.5;
	/** Contracts traded today (NSE's totalTradedVolume). */
	public static final long MIN_VOLUME = 10_000;
	/** Open contracts. */
	public static final long MIN_OI = 5_000;
	/** (ask - bid) / ask. */
	public static final double MAX_SPREAD_PCT = 0.03;
	/** Rupees; cheaper contracts are lottery tickets whose tick size alone is a large share of the price. */
	public static final double MIN_PREMIUM = 10.0;
	/** (target - entry) / (entry - stop), with entry at the ask and the stop at the broken resistance. */
	public static final double MIN_REWARD_RISK = 1.5;
	/** Length of the ranked list. */
	public static final int BUYABLE_MAX_PICKS = 5;

	// Score weights (sum to 1). Each component is min-max scaled to 0..1 within the candidates that passed.
	public static final double W_REWARD_RISK = 0.4;
	public static final double W_LIQUIDITY = 0.3;
	public static final double W_SPREAD = 0.2;
	public static final double W_EXTENSION = 0.1;
	/** Reward:risk above this scores the same, so an entry a hair above the stop can't drown out everything else. */
	public static final double SCORE_REWARD_RISK_CAP = 5.0;
}
