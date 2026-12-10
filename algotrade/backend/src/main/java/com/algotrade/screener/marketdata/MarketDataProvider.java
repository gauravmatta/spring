package com.algotrade.screener.marketdata;

import com.algotrade.screener.model.Candle;
import com.algotrade.screener.model.OptionQuote;
import com.algotrade.screener.model.Underlying;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Source of market data. Implement this against a broker/exchange feed (Zerodha Kite, Upstox,
 * Angel One, Dhan, ...) for live use; the bundled implementation is Yahoo Finance with modeled option premiums.
 */
public interface MarketDataProvider {

    boolean isMarketOpen(Instant now);

    /** Completed 1-minute index candles, oldest first (the still-forming minute is excluded). */
    List<Candle> indexCandles(Underlying underlying);

    /** Latest index value. */
    double spot(Underlying underlying);

    LocalDate nearestExpiry(Underlying underlying);

    /** Quotes for CE and PE strikes around ATM for the given expiry. */
    List<OptionQuote> optionChain(Underlying underlying, LocalDate expiry);

    /**
     * One side of the chain only. Providers that pay per call (broker APIs) should override this so
     * only the needed side is fetched; the default filters the full chain.
     */
    default List<OptionQuote> optionChain(Underlying underlying, LocalDate expiry, com.algotrade.screener.model.OptionType side) {
        return optionChain(underlying, expiry).stream().filter(q -> q.type() == side).toList();
    }

    /** Completed 1-minute premium candles for one option contract, oldest first. */
    List<Candle> optionCandles(OptionQuote quote);
}
