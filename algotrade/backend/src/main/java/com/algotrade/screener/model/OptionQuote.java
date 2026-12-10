package com.algotrade.screener.model;

import java.time.Instant;
import java.time.LocalDate;

/** Snapshot of one option contract: last traded price/tick plus current best bid/ask. */
public record OptionQuote(
        Underlying underlying,
        OptionType type,
        int strike,
        LocalDate expiry,
        String symbol,
        int lotSize,
        double ltp,
        double bid,
        double ask,
        long volume,
        /** -1 when the feed does not provide open interest. */
        long openInterest,
        Instant lastTickTime,
        /** true when the price is computed by a model rather than quoted by an exchange. */
        boolean modeled) {
}
