package com.example.screeners.service;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import com.example.screeners.dtos.OptionChain;
import com.example.screeners.util.BearishPatternFilter;

/**
 * Provides live quotes and option chains for the supported market indices.
 */
public interface IndexQuoteService {

	record Index(String yahooSymbol, int strikeStep) {
	}

	record Quote(String symbol, double price, double change, double changePercent,
			double dayHigh, double dayLow, double previousClose) {
	}

	Map<String, Index> INDICES = Map.of(
			"nifty", new Index("^NSEI", 50),
			"banknifty", new Index("^NSEBANK", 100),
			"sensex", new Index("^BSESN", 100));

	Quote getQuote(String yahooSymbol) throws IOException;

	/**
	 * Live 1-minute closing prices for the current session (the latest session when the market
	 * is closed), oldest first. The last value is the current minute's price.
	 */
	List<Double> getIntradayCloses(String yahooSymbol) throws IOException;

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
	 * The Nifty option chain with the listings an inverted cup and handle on Nifty rules out
	 * removed (see {@link BearishPatternFilter#filterOutInvertedCupAndHandle}).
	 *
	 * @param expiry expiry in NSE format, e.g. {@code 08-Dec-2026}; null or blank for the nearest expiry
	 */
	OptionChain bestNiftyStrike(String expiry) throws IOException;

	/** {@link #bestNiftyStrike(String)} for the nearest expiry. */
	default OptionChain bestNiftyStrike() throws IOException {
		return bestNiftyStrike(null);
	}
}
