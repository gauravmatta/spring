package com.example.screeners.dtos;

import java.util.List;

/**
 * Outcome of an ascending continuous pattern (ascending triangle) check on one option contract's
 * intraday premium chart.
 *
 * @param identifier        NSE contract identifier that was checked
 * @param detected          whether the pattern was found
 * @param breakoutConfirmed whether the price has closed above resistance and stayed there
 * @param resistance        the flat ceiling the swing highs keep stopping at
 * @param risingLows        the higher lows pressing up toward resistance, oldest first
 * @param target            measured-move target: resistance plus the triangle's height
 * @param lastClose         latest candle close
 * @param message           short explanation of the result
 * @param breakoutCandlesAgo which candle first closed above resistance: 1 is the latest candle, 2 the one before;
 *                          0 when there is no breakout
 */
public record AscendingContinuousPatternResult(String identifier, boolean detected, boolean breakoutConfirmed,
		double resistance, List<Double> risingLows, double target, double lastClose, String message,
		int breakoutCandlesAgo) {

	public static AscendingContinuousPatternResult notDetected(String identifier, double lastClose, String message) {
		return new AscendingContinuousPatternResult(identifier, false, false, 0, List.of(), 0, lastClose, message, 0);
	}
}
