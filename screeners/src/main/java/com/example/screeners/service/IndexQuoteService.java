package com.example.screeners.service;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.example.screeners.dtos.OptionChain;
import com.example.screeners.util.BearishPatternFilter;
import com.example.screeners.util.BullishPatternFilter;

/**
 * Provides live quotes and option chains for the supported market indices.
 */
public interface IndexQuoteService {

	/** @param nseSymbol NSE option-chain symbol, or null when NSE has no option chain for the index (Sensex) */
	record Index(String yahooSymbol, int strikeStep, String nseSymbol) {
	}

	/** Patterns on Nifty's own chart that rule out one side of the option chain. */
	enum TrendPattern {
		INVERTED_CUP("invertedCup", true),
		ROUNDED_TOP("roundedTop", true),
		RECTANGLE("rectangle", true),
		CUP_AND_HANDLE("cupAndHandle", false);

		private final String id;
		private final boolean bearish;

		TrendPattern(String id, boolean bearish) {
			this.id = id;
			this.bearish = bearish;
		}

		/** Identifier used by the REST API and the UI. */
		public String id() {
			return id;
		}

		public boolean bearish() {
			return bearish;
		}

		/** @throws IllegalArgumentException for an unknown id */
		public static TrendPattern fromId(String id) {
			for (TrendPattern p : values()) {
				if (p.id.equalsIgnoreCase(id)) {
					return p;
				}
			}
			throw new IllegalArgumentException("Unknown pattern: " + id);
		}
	}

	record Quote(String symbol, double price, double change, double changePercent,
			double dayHigh, double dayLow, double previousClose) {
	}

	Map<String, Index> INDICES = Map.of(
			"nifty", new Index("^NSEI", 50, "NIFTY"),
			"banknifty", new Index("^NSEBANK", 100, "BANKNIFTY"),
			"sensex", new Index("^BSESN", 100, null));

	Quote getQuote(String yahooSymbol) throws IOException;

	/**
	 * Live closing prices of intraday candles, oldest first. The last value is the current,
	 * still-forming candle's price. One session of data for 1-minute candles, about a month for longer ones.
	 *
	 * @param timeframeMinutes candle size in minutes: 1, 5, 15 or 30
	 * @throws IllegalArgumentException for any other candle size
	 */
	List<Double> getIntradayCloses(String yahooSymbol, int timeframeMinutes) throws IOException;

	/** {@link #getIntradayCloses(String, int)} with 1-minute candles. */
	default List<Double> getIntradayCloses(String yahooSymbol) throws IOException {
		return getIntradayCloses(yahooSymbol, 1);
	}

	/**
	 * Live candle closes of one option contract's premium for the current session (the latest
	 * session when the market is closed), oldest first. The last value is the current candle's price.
	 *
	 * @param identifier       NSE contract identifier, as in {@link com.example.screeners.dtos.OptionLeg#identifier()}
	 * @param timeframeMinutes candle size in minutes: 1, 5, 15 or 30
	 * @throws IllegalArgumentException for a blank identifier or an unsupported candle size
	 */
	List<Double> getOptionIntradayCloses(String identifier, int timeframeMinutes) throws IOException;

	/**
	 * All option listings of an NSE index for one expiry (nearest when null or blank).
	 *
	 * @param nseSymbol NSE index symbol, e.g. {@code NIFTY} or {@code BANKNIFTY}
	 */
	OptionChain getIndexOptionChain(String nseSymbol, String expiry) throws IOException;

	/**
	 * All Nifty option listings (every strike, calls and puts) for one expiry.
	 *
	 * @param expiry expiry in NSE format, e.g. {@code 08-Dec-2026}; null or blank for the nearest expiry
	 */
	OptionChain getNiftyOptionChain(String expiry) throws IOException;

	/** All Nifty option listings for the nearest expiry. */
	default OptionChain getNiftyOptionChain() throws IOException {
		return getNiftyOptionChain(null);
	}

	/**
	 * The Nifty option chain filtered twice: first the listings Nifty's own chart rules out are removed
	 * (the calls after an inverted cup and handle, a rounded top or a bearish rectangle, see
	 * {@link BearishPatternFilter#filterOutInvertedCupAndHandle}, {@link BearishPatternFilter#filterOutRoundedTop}
	 * and {@link BearishPatternFilter#filterOutBearishRectangle};
	 * the puts after a cup and handle, see {@link BullishPatternFilter#filterOutCupAndHandle}; nothing
	 * when neither or both are found), then only
	 * the near-the-money contracts whose own premium chart shows an ascending continuous pattern are
	 * kept (see {@link BullishPatternFilter#filterAscendingContinuousTrianglePattern}).
	 *
	 * @param expiry           expiry in NSE format, e.g. {@code 08-Dec-2026}; null or blank for the nearest expiry
	 * @param timeframeMinutes candle size of the live chart the pattern is checked on: 1, 5, 15 or 30
	 */
	default OptionChain bestNiftyStrike(String expiry, int timeframeMinutes) throws IOException {
		return bestNiftyStrike(expiry, timeframeMinutes, EnumSet.allOf(TrendPattern.class));
	}

	/**
	 * {@link #bestNiftyStrike(String, int)} using only the given Nifty chart patterns to rule out
	 * calls or puts. Patterns not in the set are not checked at all; an empty set skips the Nifty trend filter.
	 */
	default OptionChain bestNiftyStrike(String expiry, int timeframeMinutes, Set<TrendPattern> patterns)
			throws IOException {
		return bestNiftyStrike(expiry, timeframeMinutes, patterns, true);
	}

	/**
	 * {@link #bestNiftyStrike(String, int, Set)} with the ascending continuous triangle check on each contract's
	 * own premium chart made optional.
	 *
	 * @param requireTriangle when false the near-the-money premium-chart filter is skipped and the whole chain
	 *                        left by the Nifty trend filter is returned
	 */
	OptionChain bestNiftyStrike(String expiry, int timeframeMinutes, Set<TrendPattern> patterns,
			boolean requireTriangle) throws IOException;

	/** {@link #bestNiftyStrike(String, int)} on the 1-minute chart. */
	default OptionChain bestNiftyStrike(String expiry) throws IOException {
		return bestNiftyStrike(expiry, 1);
	}

	/** {@link #bestNiftyStrike(String)} for the nearest expiry. */
	default OptionChain bestNiftyStrike() throws IOException {
		return bestNiftyStrike(null);
	}
}
