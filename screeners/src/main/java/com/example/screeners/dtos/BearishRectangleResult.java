package com.example.screeners.dtos;

/**
 * Outcome of a bearish rectangle check on an index's live prices.
 *
 * A rectangle is only reported as detected once it has broken down: price ranged between a flat
 * support and a flat resistance, and the latest close is below support. While price still sits
 * inside the range the pattern is neutral, so it is not detected.
 *
 * @param detected   whether a rectangle with a breakdown below support was found
 * @param resistance top of the range
 * @param support    bottom of the range, the line the breakdown is measured against
 * @param target     measured-move target: support minus the rectangle's height
 * @param lastClose  latest close
 * @param message    short explanation of the result
 */
public record BearishRectangleResult(String index, boolean detected, double resistance, double support,
		double target, double lastClose, String message) {

	public static BearishRectangleResult notDetected(String index, double lastClose, String message) {
		return new BearishRectangleResult(index, false, 0, 0, 0, lastClose, message);
	}
}
