package com.example.screeners.dtos;

import java.util.List;

/**
 * Outcome of an ascending continuous pattern (ascending triangle) check on one option contract's
 * intraday premium chart.
 *
 * @param identifier        NSE contract identifier that was checked
 * @param detected          whether the pattern was found
 * @param breakoutConfirmed whether the latest close is above resistance
 * @param resistance        the flat ceiling the swing highs keep stopping at
 * @param risingLows        the higher lows pressing up toward resistance, oldest first
 * @param target            measured-move target: resistance plus the triangle's height
 * @param lastClose         latest candle close
 * @param message           short explanation of the result
 */
public record AscendingContinuousPatternResult(String identifier, boolean detected, boolean breakoutConfirmed,
		double resistance, List<Double> risingLows, double target, double lastClose, String message) {

	public static AscendingContinuousPatternResult notDetected(String identifier, double lastClose, String message) {
		return new AscendingContinuousPatternResult(identifier, false, false, 0, List.of(), 0, lastClose, message);
	}
}
