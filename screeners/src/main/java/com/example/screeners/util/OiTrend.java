package com.example.screeners.util;

import java.util.ArrayList;
import java.util.List;

import com.example.screeners.dtos.OiRow;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionStrike;

/**
 * Builds the open-interest trend table. Each snapshot sums the exchange's change in open interest (against the
 * previous trading day) over the strikes around the money; the table is those snapshots over time.
 */
public final class OiTrend {

	private OiTrend() {
	}

	/** The raw numbers of one moment; the derived columns are computed from a run of these. */
	public record Snapshot(long timeMillis, double ltp, long callChangeOi, long putChangeOi, Integer support,
			Integer resistance) {

		/** Whether this carries the same numbers as {@code other}, so recording it again would add nothing. */
		public boolean sameNumbersAs(Snapshot other) {
			return other != null && Double.compare(ltp, other.ltp) == 0 && callChangeOi == other.callChangeOi
					&& putChangeOi == other.putChangeOi && java.util.Objects.equals(support, other.support)
					&& java.util.Objects.equals(resistance, other.resistance);
		}
	}

	/**
	 * Snapshot of the {@code strikesEachSide} strikes below and above the at-the-money strike, which is the strike
	 * nearest the index level.
	 *
	 * @param step strike spacing of the index, used to find the at-the-money strike
	 */
	public static Snapshot snapshot(OptionChain chain, int step, int strikesEachSide, long nowMillis) {
		int atm = (int) (Math.round(chain.underlyingValue() / step) * step);
		long reach = (long) strikesEachSide * step;

		long callChange = 0;
		long putChange = 0;
		long maxCallOi = 0;
		long maxPutOi = 0;
		Integer resistance = null;
		Integer support = null;
		for (OptionStrike s : chain.strikes()) {
			if (Math.abs((long) s.strike() - atm) > reach) {
				continue;
			}
			if (s.call() != null) {
				callChange += s.call().changeInOpenInterest();
				if (s.call().openInterest() > maxCallOi) {
					maxCallOi = s.call().openInterest();
					resistance = s.strike();
				}
			}
			if (s.put() != null) {
				putChange += s.put().changeInOpenInterest();
				if (s.put().openInterest() > maxPutOi) {
					maxPutOi = s.put().openInterest();
					support = s.strike();
				}
			}
		}
		return new Snapshot(nowMillis, chain.underlyingValue(), callChange, putChange, support, resistance);
	}

	/** Table rows for snapshots given oldest first; the derived columns compare each row with the one before. */
	public static List<OiRow> rows(List<Snapshot> snapshots) {
		List<OiRow> rows = new ArrayList<>(snapshots.size());
		Long previousDiff = null;
		for (Snapshot s : snapshots) {
			long diff = s.putChangeOi() - s.callChangeOi();
			Long directionChange = previousDiff == null ? null : diff - previousDiff;
			String arrow = directionChange == null ? null
					: directionChange > 0 ? "UP" : directionChange < 0 ? "DOWN" : "FLAT";
			Double netPcr = s.callChangeOi() == 0 ? null : (double) s.putChangeOi() / s.callChangeOi();
			rows.add(new OiRow(s.timeMillis(), s.ltp(), s.callChangeOi(), s.putChangeOi(), diff, directionChange,
					arrow, netPcr, s.support(), s.resistance(), view(diff)));
			previousDiff = diff;
		}
		return rows;
	}

	/** More put than call open interest being added reads bullish; the reverse reads bearish. */
	static String view(long diff) {
		return diff > 0 ? "Bullish" : diff < 0 ? "Bearish" : "Neutral";
	}
}
