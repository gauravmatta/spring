package com.example.screeners.util;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.example.screeners.dtos.OiRow;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionStrike;

/**
 * Builds the open-interest trend table. Each snapshot sums the exchange's change in open interest (against the
 * previous trading day) over the chosen number of strikes nearest the money; the table is those snapshots over time.
 */
public final class OiTrend {

	private OiTrend() {
	}

	/**
	 * The raw numbers of one moment; the derived columns are computed from a run of these.
	 *
	 * @param changeAvailable false when the exchange sent no change in open interest for the chosen strikes; the
	 *                        zeros in {@code callChangeOi} and {@code putChangeOi} then mean "unknown", not "none"
	 */
	public record Snapshot(long timeMillis, double ltp, long callChangeOi, long putChangeOi, Integer support,
			Integer resistance, boolean changeAvailable) {

		public Snapshot(long timeMillis, double ltp, long callChangeOi, long putChangeOi, Integer support,
				Integer resistance) {
			this(timeMillis, ltp, callChangeOi, putChangeOi, support, resistance, true);
		}

		/** Whether this carries the same numbers as {@code other}, so recording it again would add nothing. */
		public boolean sameNumbersAs(Snapshot other) {
			return other != null && Double.compare(ltp, other.ltp) == 0 && callChangeOi == other.callChangeOi
					&& putChangeOi == other.putChangeOi && changeAvailable == other.changeAvailable
					&& Objects.equals(support, other.support) && Objects.equals(resistance, other.resistance);
		}
	}

	/** Snapshot over the {@code strikeCount} strikes nearest the index level; see {@link #strikesInWindow}. */
	public static Snapshot snapshot(OptionChain chain, int strikeCount, long nowMillis) {
		Set<Integer> window = new HashSet<>(strikesInWindow(chain, strikeCount));

		long callChange = 0;
		long putChange = 0;
		boolean anyChange = false;
		long maxCallOi = 0;
		long maxPutOi = 0;
		Integer resistance = null;
		Integer support = null;
		for (OptionStrike s : chain.strikes()) {
			if (!window.contains(s.strike())) {
				continue;
			}
			if (s.call() != null) {
				callChange += s.call().changeInOpenInterest();
				anyChange |= s.call().changeInOpenInterest() != 0;
				if (s.call().openInterest() > maxCallOi) {
					maxCallOi = s.call().openInterest();
					resistance = s.strike();
				}
			}
			if (s.put() != null) {
				putChange += s.put().changeInOpenInterest();
				anyChange |= s.put().changeInOpenInterest() != 0;
				if (s.put().openInterest() > maxPutOi) {
					maxPutOi = s.put().openInterest();
					support = s.strike();
				}
			}
		}
		return new Snapshot(nowMillis, chain.underlyingValue(), callChange, putChange, support, resistance, anyChange);
	}

	/** The strike nearest the index level. */
	public static int atmStrike(OptionChain chain, int step) {
		return (int) (Math.round(chain.underlyingValue() / step) * step);
	}

	/**
	 * The strikes {@link #snapshot} sums over, ascending: exactly {@code strikeCount} of them (fewer only if the
	 * chain lists fewer), the ones nearest the index level. When two are equally near, the lower one is taken.
	 */
	public static List<Integer> strikesInWindow(OptionChain chain, int strikeCount) {
		double level = chain.underlyingValue();
		return chain.strikes().stream()
				.map(OptionStrike::strike)
				.sorted(Comparator.<Integer>comparingDouble(s -> Math.abs(s - level)).thenComparingInt(s -> s))
				.limit(strikeCount)
				.sorted()
				.toList();
	}

	/**
	 * Table rows for snapshots given oldest first; the derived columns compare each row with the one before. A
	 * snapshot without change data gets empty change columns, and the next one has no direction to compare with.
	 */
	public static List<OiRow> rows(List<Snapshot> snapshots) {
		List<OiRow> rows = new ArrayList<>(snapshots.size());
		Long previousDiff = null;
		for (Snapshot s : snapshots) {
			if (!s.changeAvailable()) {
				rows.add(new OiRow(s.timeMillis(), s.ltp(), null, null, null, null, null, null, s.support(),
						s.resistance(), null, false));
				previousDiff = null;
				continue;
			}
			long diff = s.putChangeOi() - s.callChangeOi();
			Long directionChange = previousDiff == null ? null : diff - previousDiff;
			String arrow = directionChange == null ? null
					: directionChange > 0 ? "UP" : directionChange < 0 ? "DOWN" : "FLAT";
			Double netPcr = s.callChangeOi() == 0 ? null : (double) s.putChangeOi() / s.callChangeOi();
			rows.add(new OiRow(s.timeMillis(), s.ltp(), s.callChangeOi(), s.putChangeOi(), diff, directionChange,
					arrow, netPcr, s.support(), s.resistance(), view(diff), true));
			previousDiff = diff;
		}
		return rows;
	}

	/** More put than call open interest being added reads bullish; the reverse reads bearish. */
	static String view(long diff) {
		return diff > 0 ? "Bullish" : diff < 0 ? "Bearish" : "Neutral";
	}
}
