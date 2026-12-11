package com.example.screeners.dtos;

/**
 * Outcome of a triangle bottom check on an index's live prices: a decline that flattens into a triangle of lower
 * highs and higher lows, the bullish reversal that breaks out above the falling upper line.
 *
 * @param detected          whether the pattern was found, forming or broken out
 * @param breakoutConfirmed whether the latest close is above the upper line
 * @param resistance        the upper (falling) line projected to the latest candle
 * @param support           the lower (rising) line projected to the latest candle
 * @param target            measured-move target: resistance plus the triangle's height at its widest
 * @param lastClose         latest close
 * @param message           short explanation of the result
 */
public record TriangleBottomResult(String index, boolean detected, boolean breakoutConfirmed, double resistance,
		double support, double target, double lastClose, String message) {

	public static TriangleBottomResult notDetected(String index, double lastClose, String message) {
		return new TriangleBottomResult(index, false, false, 0, 0, 0, lastClose, message);
	}
}
