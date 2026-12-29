package com.example.screeners.dtos;

/**
 * One price candle: the first, highest, lowest and last price traded in its time bucket.
 *
 * @param time start of the candle as epoch seconds (UTC), so candles of different instruments can be matched up
 */
public record Candle(long time, double open, double high, double low, double close) {
}
