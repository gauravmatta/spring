package com.algotrade.screener.model;

import java.time.Instant;

/** OHLCV candle; {@code time} is the candle start. */
public record Candle(Instant time, double open, double high, double low, double close, long volume) {
}
