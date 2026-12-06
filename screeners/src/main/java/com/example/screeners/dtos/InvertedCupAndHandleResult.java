package com.example.screeners.dtos;

/**
 * Outcome of an inverted cup and handle check on an index's live 1-minute prices.
 *
 * @param detected           whether the pattern was found
 * @param breakdownConfirmed whether the latest close is below the right rim (the pattern's support line)
 * @param leftRim            close where the cup starts
 * @param cupTop             highest close of the cup
 * @param rightRim           close where the cup ends, i.e. the support line
 * @param handleHigh         highest close of the handle
 * @param target             measured-move target: right rim minus cup depth
 * @param lastClose          latest close
 * @param message            short explanation of the result
 */
public record InvertedCupAndHandleResult(String index, boolean detected, boolean breakdownConfirmed,
		double leftRim, double cupTop, double rightRim, double handleHigh, double target,
		double lastClose, String message) {

	public static InvertedCupAndHandleResult notDetected(String index, double lastClose, String message) {
		return new InvertedCupAndHandleResult(index, false, false, 0, 0, 0, 0, 0, lastClose, message);
	}
}
