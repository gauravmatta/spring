package com.example.screeners.dtos;

/** One price candle: the first, highest, lowest and last price traded in its time bucket. */
public record Candle(double open, double high, double low, double close) {
}
