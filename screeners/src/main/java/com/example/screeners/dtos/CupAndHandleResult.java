package com.example.screeners.dtos;

/**
 * Outcome of a cup and handle check on an index's live prices.
 *
 * @param detected          whether the pattern was found
 * @param breakoutConfirmed whether the latest close is above the right rim (the pattern's resistance line)
 * @param leftRim           close where the cup starts
 * @param cupBottom         lowest close of the cup
 * @param rightRim          close where the cup ends, i.e. the resistance line
 * @param handleLow         lowest close of the handle
 * @param target            measured-move target: right rim plus cup depth
 * @param lastClose         latest close
 * @param message           short explanation of the result
 */
public record CupAndHandleResult(String index, boolean detected, boolean breakoutConfirmed,
		double leftRim, double cupBottom, double rightRim, double handleLow, double target,
		double lastClose, String message) {

	public static CupAndHandleResult notDetected(String index, double lastClose, String message) {
		return new CupAndHandleResult(index, false, false, 0, 0, 0, 0, 0, lastClose, message);
	}
}
