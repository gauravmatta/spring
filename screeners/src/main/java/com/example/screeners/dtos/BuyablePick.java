package com.example.screeners.dtos;

/**
 * One option contract that is actionable right now: a confirmed ascending-triangle breakout on its own premium
 * chart that is liquid, not yet extended and offers enough reward for the risk.
 *
 * @param side         {@code CE} or {@code PE}
 * @param entry        price to buy at: the current ask
 * @param stopLoss     the broken resistance; a close back below it invalidates the breakout
 * @param target       measured-move target: resistance plus the triangle's height
 * @param rewardRisk   (target - entry) / (entry - stopLoss)
 * @param spreadPct    (ask - bid) / ask, in percent
 * @param movePct      share of the pattern's height the latest close has already travelled above resistance, in percent
 * @param lastTickTime time of the latest premium tick, IST, {@code HH:mm:ss}
 * @param score        0..100, relative to the other contracts that passed every check in the same request
 * @param breakoutCandlesAgo which candle first closed above resistance: 1 is the latest candle
 */
public record BuyablePick(int strike, String side, String identifier, double entry, double stopLoss, double target,
		double rewardRisk, double lastPrice, double bid, double ask, double spreadPct, long volume,
		long openInterest, double resistance, double movePct, String lastTickTime, double score,
		int breakoutCandlesAgo) {

	public BuyablePick withScore(double newScore) {
		return new BuyablePick(strike, side, identifier, entry, stopLoss, target, rewardRisk, lastPrice, bid, ask,
				spreadPct, volume, openInterest, resistance, movePct, lastTickTime, newScore, breakoutCandlesAgo);
	}
}
