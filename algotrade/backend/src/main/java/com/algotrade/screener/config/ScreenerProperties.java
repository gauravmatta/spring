package com.algotrade.screener.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/** All screener thresholds. Defaults can be overridden in application.properties. */
@Data
@ConfigurationProperties(prefix = "screener")
public class ScreenerProperties {

    private int defaultTimeframe = 5;
    private List<Integer> supportedTimeframes = List.of(1, 3, 5, 15);

    /** Last option tick must be no older than this many candles of the chosen timeframe. */
    private int maxStaleCandles = 2;

    /** No new entries in the last N minutes before the 15:30 IST close. */
    private int noEntryLastMinutes = 15;

    // Index breakout
    private int breakoutLookback = 12;
    private int breakoutValidCandles = 3;
    private double breakoutBufferAtr = 0.05;
    private double minBodyRatio = 0.4;
    private double volumeMultiple = 1.2;

    // Not chasing
    private double maxExtensionAtr = 1.5;
    private double maxRsi = 80;
    /** Index may be at most this fraction of the consolidation height beyond the breakout level. */
    private double maxExtensionHeightPct = 0.75;

    // Liquidity / cost
    private double minPremium = 20;
    private long minVolume = 50_000;
    private long minOpenInterest = 100_000;
    private double maxSpreadPct = 3.0;
    private double maxCapitalPerLot = 50_000;
    private double minDelta = 0.30;
    private double maxDelta = 0.70;
    private int strikesEachSide = 10;

    // Option premium breakout
    private int premiumLookback = 10;
    private double maxPremiumExtensionAtr = 2.5;

    // Risk / reward
    private double stopAtr = 0.5;
    private double targetAtr = 2.0;
    private double minSlPct = 0.12;
    private double maxSlPct = 0.35;
    private double minRewardRisk = 1.5;
    private int maxResultsPerUnderlying = 2;

    // Market data
    private String marketData = "yahoo";

    // Yahoo provider
    private int yahooCacheSeconds = 10;
    /** India VIX tracks Nifty; Bank Nifty options typically trade at a premium to it. */
    private double bankNiftyIvMultiplier = 1.15;
}
