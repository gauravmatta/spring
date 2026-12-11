package com.example.screeners.dtos;

import static com.example.screeners.constants.AppConstants.MAX_CHASE_FRACTION;
import static com.example.screeners.constants.AppConstants.MAX_SPREAD_PCT;
import static com.example.screeners.constants.AppConstants.MAX_TICK_AGE_CANDLES;
import static com.example.screeners.constants.AppConstants.MIN_OI;
import static com.example.screeners.constants.AppConstants.MIN_PREMIUM;
import static com.example.screeners.constants.AppConstants.MIN_REWARD_RISK;
import static com.example.screeners.constants.AppConstants.MIN_VOLUME;
import static com.example.screeners.constants.AppConstants.W_EXTENSION;
import static com.example.screeners.constants.AppConstants.W_LIQUIDITY;
import static com.example.screeners.constants.AppConstants.W_REWARD_RISK;
import static com.example.screeners.constants.AppConstants.W_SPREAD;

import java.util.List;
import java.util.Map;

/**
 * Response of the buyable-now endpoint. Outside market hours {@code picks} is always empty and {@code message} says
 * why; stale picks are never returned.
 *
 * @param marketOpen      whether the request fell inside the tradable part of the session
 * @param message         one-line summary for the UI
 * @param asOf            server time the checks ran at, IST, {@code yyyy-MM-dd HH:mm:ss}
 * @param timeframe       candle size in minutes the patterns were checked on
 * @param expiry          expiry checked; null when the market was closed and NSE wasn't asked
 * @param underlyingValue Nifty's value from the option chain; null when the market was closed
 * @param checked         number of contracts (calls and puts) near the money that were considered
 * @param picks           best first, at most {@link com.example.screeners.constants.AppConstants#BUYABLE_MAX_PICKS}
 * @param rejections      why the other contracts were dropped: reason to count, most common first
 * @param rules           the thresholds applied, so the UI never shows numbers that drifted from the backend's
 */
public record BuyableNowResult(boolean marketOpen, String message, String asOf, int timeframe, String expiry,
		Double underlyingValue, int checked, List<BuyablePick> picks, Map<String, Integer> rejections, Rules rules) {

	/** Thresholds and score weights; percentages are 0..100. */
	public record Rules(int cutoffMinutes, int maxTickAgeCandles, double maxMovePct, long minVolume, long minOpenInterest,
			double maxSpreadPct, double minPremium, double minRewardRisk, double weightRewardRisk,
			double weightLiquidity, double weightSpread, double weightExtension, int breakoutWithinCandles) {

		/** @param breakoutWithinCandles the breakout may be on any of this many latest candles */
		public static Rules current(int cutoffMinutes, int breakoutWithinCandles) {
			return new Rules(cutoffMinutes, MAX_TICK_AGE_CANDLES, MAX_CHASE_FRACTION * 100, MIN_VOLUME, MIN_OI,
					MAX_SPREAD_PCT * 100, MIN_PREMIUM, MIN_REWARD_RISK, W_REWARD_RISK * 100, W_LIQUIDITY * 100,
					W_SPREAD * 100, W_EXTENSION * 100, breakoutWithinCandles);
		}
	}

	public static BuyableNowResult closed(String message, String asOf, int timeframe, int cutoffMinutes,
			int breakoutWithinCandles) {
		return new BuyableNowResult(false, message, asOf, timeframe, null, null, 0, List.of(), Map.of(),
				Rules.current(cutoffMinutes, breakoutWithinCandles));
	}
}
