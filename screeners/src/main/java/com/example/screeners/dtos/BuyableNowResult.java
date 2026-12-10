package com.example.screeners.dtos;

import java.util.List;
import java.util.Map;

/**
 * Response of the buyable-now endpoint. Outside market hours {@code picks} is always empty and {@code message} says
 * why; stale picks are never returned.
 *
 * @param marketOpen     whether the request fell inside the tradable part of the session
 * @param message        one-line summary for the UI
 * @param asOf           server time the checks ran at, IST, {@code yyyy-MM-dd HH:mm:ss}
 * @param timeframe      candle size in minutes the patterns were checked on
 * @param expiry         expiry checked; null when the market was closed and NSE wasn't asked
 * @param underlyingValue Nifty's value from the option chain; null when the market was closed
 * @param checked        number of contracts (calls and puts) near the money that were considered
 * @param picks          best first, at most {@link com.example.screeners.constants.AppConstants#BUYABLE_MAX_PICKS}
 * @param rejections     why the other contracts were dropped: reason to count, most common first
 */
public record BuyableNowResult(boolean marketOpen, String message, String asOf, int timeframe, String expiry,
		Double underlyingValue, int checked, List<BuyablePick> picks, Map<String, Integer> rejections) {

	public static BuyableNowResult closed(String message, String asOf, int timeframe) {
		return new BuyableNowResult(false, message, asOf, timeframe, null, null, 0, List.of(), Map.of());
	}
}
