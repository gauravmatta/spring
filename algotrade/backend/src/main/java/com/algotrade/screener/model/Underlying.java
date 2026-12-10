package com.algotrade.screener.model;

import java.time.DayOfWeek;

/**
 * Supported index underlyings. Lot sizes and expiry weekdays are exchange-defined and change from
 * time to time - verify against the latest NSE/BSE circulars before trading.
 */
public enum Underlying {
    NIFTY("Nifty 50", 50, 65, 24_500, DayOfWeek.TUESDAY, 2_000_000L, false),
    BANKNIFTY("Bank Nifty", 100, 30, 53_000, DayOfWeek.TUESDAY, 800_000L, true),
    SENSEX("Sensex", 100, 20, 80_500, DayOfWeek.THURSDAY, 600_000L, false);

    public final String displayName;
    public final int strikeStep;
    public final int lotSize;
    public final double basePrice;
    public final DayOfWeek expiryDay;
    /** Used only by the simulator to size open interest. */
    public final long atmOpenInterest;
    /** true: only monthly expiries exist (last {@code expiryDay} of the month), e.g. Bank Nifty. */
    public final boolean monthlyExpiry;

    Underlying(String displayName, int strikeStep, int lotSize, double basePrice,
               DayOfWeek expiryDay, long atmOpenInterest, boolean monthlyExpiry) {
        this.displayName = displayName;
        this.strikeStep = strikeStep;
        this.lotSize = lotSize;
        this.basePrice = basePrice;
        this.expiryDay = expiryDay;
        this.atmOpenInterest = atmOpenInterest;
        this.monthlyExpiry = monthlyExpiry;
    }
}
