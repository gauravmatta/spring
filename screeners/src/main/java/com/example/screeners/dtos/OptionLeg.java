package com.example.screeners.dtos;

/**
 * One side (call or put) of an option strike.
 *
 * @param identifier NSE contract identifier, e.g. {@code OPTIDXNIFTY08-12-2026CE25700.00}; used to
 *                   fetch the contract's own intraday prices
 */
public record OptionLeg(double lastPrice, double change, double changePercent, long openInterest,
		long changeInOpenInterest, double impliedVolatility, long volume, double bidPrice,
		double askPrice, String identifier) {
}
