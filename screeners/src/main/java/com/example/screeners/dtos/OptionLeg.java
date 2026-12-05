package com.example.screeners.dtos;

/** One side (call or put) of an option strike. */
public record OptionLeg(double lastPrice, double change, double changePercent, long openInterest,
		long changeInOpenInterest, double impliedVolatility, long volume, double bidPrice,
		double askPrice) {
}
