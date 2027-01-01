package com.example.screeners.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

import java.util.List;

import com.example.screeners.dtos.OiRow;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.util.OiTrend.Snapshot;
import org.junit.jupiter.api.Test;

class OiTrendTests {

	private static OptionLeg leg(long oi, long changeOi) {
		return new OptionLeg(10, 0, 0, oi, changeOi, 0, 0, 0, 0, null);
	}

	private static OptionStrike strike(int strike, OptionLeg call, OptionLeg put) {
		return new OptionStrike(strike, call, put);
	}

	/** Strikes 100 apart with the index at 25,010, so 25,000 is at the money. */
	private static OptionChain chain(OptionStrike... strikes) {
		return new OptionChain("NIFTY", "05-Jan-2027", 25_010, "t", List.of(), List.of(strikes));
	}

	@Test
	void sumsOnlyTheChosenNumberOfStrikesNearestTheMoney() {
		OptionChain chain = chain(
				strike(24_800, leg(10, 1), leg(10, 100)), // furthest below: outside
				strike(24_900, leg(10, 2), leg(10, 20)),
				strike(25_000, leg(10, 3), leg(10, 30)),
				strike(25_100, leg(10, 4), leg(10, 40)),
				strike(25_200, leg(10, 5), leg(10, 200))); // furthest above: outside

		Snapshot s = OiTrend.snapshot(chain, 3, 1_000L);

		assertThat(s.callChangeOi()).isEqualTo(2 + 3 + 4);
		assertThat(s.putChangeOi()).isEqualTo(20 + 30 + 40);
		assertThat(s.ltp()).isEqualTo(25_010);
		assertThat(s.timeMillis()).isEqualTo(1_000L);
	}

	@Test
	void strikeCountIsExactEvenWhenTheChainIsWider() {
		// Five strikes listed; asking for two takes the two nearest 25,010, not a window of two steps.
		OptionChain chain = chain(
				strike(24_800, leg(0, 0), leg(0, 0)),
				strike(24_900, leg(0, 0), leg(0, 0)),
				strike(25_000, leg(0, 0), leg(0, 0)),
				strike(25_100, leg(0, 0), leg(0, 0)),
				strike(25_200, leg(0, 0), leg(0, 0)));

		assertThat(OiTrend.strikesInWindow(chain, 2)).containsExactly(25_000, 25_100);
		assertThat(OiTrend.strikesInWindow(chain, 5)).hasSize(5);
		assertThat(OiTrend.strikesInWindow(chain, 9)).hasSize(5); // capped at what the chain lists
	}

	@Test
	void countPicksTheNearestStrikesAndTiesGoLower() {
		OptionChain chain = new OptionChain("NIFTY", "x", 25_050, "t", List.of(), List.of(
				strike(24_900, leg(0, 0), leg(0, 0)),
				strike(25_000, leg(0, 0), leg(0, 0)),
				strike(25_100, leg(0, 0), leg(0, 0)),
				strike(25_200, leg(0, 0), leg(0, 0))));

		// 25,000 and 25,100 are both 50 away from 25,050; with one strike the lower wins.
		assertThat(OiTrend.strikesInWindow(chain, 1)).containsExactly(25_000);
		assertThat(OiTrend.strikesInWindow(chain, 2)).containsExactly(25_000, 25_100);
	}

	@Test
	void supportIsTheMostPutOiAndResistanceTheMostCallOi() {
		OptionChain chain = chain(
				strike(24_900, leg(500, 0), leg(900, 0)),
				strike(25_000, leg(100, 0), leg(300, 0)),
				strike(25_100, leg(700, 0), leg(200, 0)));

		Snapshot s = OiTrend.snapshot(chain, 5, 0);

		assertThat(s.support()).isEqualTo(24_900);
		assertThat(s.resistance()).isEqualTo(25_100);
	}

	@Test
	void noSupportOrResistanceWhenNothingIsOpen() {
		Snapshot s = OiTrend.snapshot(chain(strike(25_000, leg(0, 0), leg(0, 0))), 5, 0);

		assertThat(s.support()).isNull();
		assertThat(s.resistance()).isNull();
	}

	@Test
	void missingLegsAreSkipped() {
		Snapshot s = OiTrend.snapshot(chain(strike(25_000, null, leg(5, 7))), 5, 0);

		assertThat(s.callChangeOi()).isZero();
		assertThat(s.putChangeOi()).isEqualTo(7);
	}

	@Test
	void rowsCompareEachDiffWithThePreviousOne() {
		List<OiRow> rows = OiTrend.rows(List.of(
				new Snapshot(1, 25_000, 100, 300, 24_900, 25_100), // diff +200
				new Snapshot(2, 25_010, 200, 300, 24_900, 25_100), // diff +100: fell by 100
				new Snapshot(3, 25_020, 100, 400, 24_900, 25_100), // diff +300: rose by 200
				new Snapshot(4, 25_030, 100, 400, 24_900, 25_100))); // diff +300: unchanged

		assertThat(rows).extracting(OiRow::diff).containsExactly(200L, 100L, 300L, 300L);
		assertThat(rows).extracting(OiRow::directionChange).containsExactly(null, -100L, 200L, 0L);
		assertThat(rows).extracting(OiRow::arrow).containsExactly(null, "DOWN", "UP", "FLAT");
	}

	@Test
	void netPcrIsPutChangeOverCallChange() {
		List<OiRow> rows = OiTrend.rows(List.of(
				new Snapshot(1, 25_000, 200, 300, null, null),
				new Snapshot(2, 25_000, 0, 300, null, null)));

		assertThat(rows.get(0).netPcr()).isCloseTo(1.5, offset(1e-9));
		assertThat(rows.get(1).netPcr()).isNull(); // no call change to divide by
	}

	@Test
	void viewFollowsTheSignOfTheDiff() {
		assertThat(OiTrend.view(1)).isEqualTo("Bullish");
		assertThat(OiTrend.view(-1)).isEqualTo("Bearish");
		assertThat(OiTrend.view(0)).isEqualTo("Neutral");
	}

	@Test
	void allZeroChangeMeansNoChangeDataNotNoChange() {
		Snapshot withData = OiTrend.snapshot(chain(strike(25_000, leg(10, 4), leg(10, 0))), 5, 0);
		Snapshot withoutData = OiTrend.snapshot(chain(strike(25_000, leg(10, 0), leg(10, 0))), 5, 0);

		assertThat(withData.changeAvailable()).isTrue();
		assertThat(withoutData.changeAvailable()).isFalse();
	}

	@Test
	void rowWithoutChangeDataHasEmptyChangeColumnsAndNoDirection() {
		List<OiRow> rows = OiTrend.rows(List.of(
				new Snapshot(1, 25_000, 100, 300, 24_900, 25_100, true), // diff +200
				new Snapshot(2, 25_010, 0, 0, 24_900, 25_100, false), // Sensex-style: no change data
				new Snapshot(3, 25_020, 100, 400, 24_900, 25_100, true))); // diff +300, nothing to compare with

		OiRow unknown = rows.get(1);
		assertThat(unknown.changeAvailable()).isFalse();
		assertThat(unknown.callChangeOi()).isNull();
		assertThat(unknown.putChangeOi()).isNull();
		assertThat(unknown.diff()).isNull();
		assertThat(unknown.arrow()).isNull();
		assertThat(unknown.netPcr()).isNull();
		assertThat(unknown.view()).isNull();
		assertThat(unknown.support()).isEqualTo(24_900); // open interest still shown

		assertThat(rows.get(2).directionChange()).isNull();
		assertThat(rows.get(2).arrow()).isNull();
		assertThat(rows.get(2).diff()).isEqualTo(300);
		assertThat(rows.get(2).view()).isEqualTo("Bullish");
	}

	@Test
	void sameNumbersIgnoresTheTimeOnly() {
		Snapshot a = new Snapshot(1, 25_000, 1, 2, 24_900, 25_100);

		assertThat(a.sameNumbersAs(new Snapshot(99, 25_000, 1, 2, 24_900, 25_100))).isTrue();
		assertThat(a.sameNumbersAs(new Snapshot(99, 25_000, 1, 3, 24_900, 25_100))).isFalse();
		assertThat(a.sameNumbersAs(null)).isFalse();
	}
}
