package com.example.screeners.dtos;

/**
 * One row of the open-interest trend table: the state of the chosen strikes at one moment.
 *
 * @param time            when the snapshot was taken, epoch milliseconds
 * @param ltp             index level at that time
 * @param callChangeOi    change in call open interest, summed over the chosen strikes
 * @param putChangeOi     change in put open interest, summed over the chosen strikes
 * @param diff            {@code putChangeOi - callChangeOi}
 * @param directionChange this row's {@code diff} minus the previous row's; null on the first row
 * @param arrow           {@code UP} when {@code diff} rose, {@code DOWN} when it fell, {@code FLAT} when unchanged; null on the first row
 * @param netPcr          {@code putChangeOi / callChangeOi}; null when the call change is zero
 * @param support         strike with the most put open interest among the chosen strikes; null when there is none
 * @param resistance      strike with the most call open interest among the chosen strikes; null when there is none
 * @param view            {@code Bullish}, {@code Bearish} or {@code Neutral}, from the sign of {@code diff}
 */
public record OiRow(long time, double ltp, long callChangeOi, long putChangeOi, long diff, Long directionChange,
		String arrow, Double netPcr, Integer support, Integer resistance, String view) {
}
