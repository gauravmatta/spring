package com.example.screeners.dtos;

/**
 * Outcome of a rounded top check on an index's live prices.
 *
 * @param detected           whether the pattern was found
 * @param breakdownConfirmed whether the latest close is below the right rim (the pattern's support line)
 * @param leftRim            close where the arc starts
 * @param top                highest close of the arc
 * @param rightRim           close where the arc ends, i.e. the support line
 * @param target             measured-move target: right rim minus the arc's height
 * @param lastClose          latest close
 * @param message            short explanation of the result
 */
public record RoundedTopResult(String index, boolean detected, boolean breakdownConfirmed,
		double leftRim, double top, double rightRim, double target, double lastClose, String message) {

	public static RoundedTopResult notDetected(String index, double lastClose, String message) {
		return new RoundedTopResult(index, false, false, 0, 0, 0, 0, lastClose, message);
	}
}
