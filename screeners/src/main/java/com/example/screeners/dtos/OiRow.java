package com.example.screeners.dtos;

/**
 * One row of the open-interest trend table: the state of the chosen strikes at one moment.
 *
 * @param time            when the snapshot was taken, epoch milliseconds
 * @param ltp             index level at that time
 * @param callChangeOi    change in call open interest, summed over the chosen strikes; null when no change data
 * @param putChangeOi     change in put open interest, summed over the chosen strikes; null when no change data
 * @param diff            {@code putChangeOi - callChangeOi}; null when no change data
 * @param directionChange this row's {@code diff} minus the previous row's; null on the first row or when either is unknown
 * @param arrow           {@code UP} when {@code diff} rose, {@code DOWN} when it fell, {@code FLAT} when unchanged; null when unknown
 * @param netPcr          {@code putChangeOi / callChangeOi}; null when the call change is zero or unknown
 * @param support         strike with the most put open interest among the chosen strikes; null when there is none
 * @param resistance      strike with the most call open interest among the chosen strikes; null when there is none
 * @param view            {@code Bullish}, {@code Bearish} or {@code Neutral}, from the sign of {@code diff}; null when unknown
 * @param changeAvailable false when the exchange sent no change in open interest for the chosen strikes
 */
public record OiRow(long time, double ltp, Long callChangeOi, Long putChangeOi, Long diff, Long directionChange,
		String arrow, Double netPcr, Integer support, Integer resistance, String view, boolean changeAvailable) {
}
