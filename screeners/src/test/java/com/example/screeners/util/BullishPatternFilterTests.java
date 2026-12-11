package com.example.screeners.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionSide;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.dtos.TriangleBottomResult;
import com.example.screeners.service.IndexQuoteService;
import org.junit.jupiter.api.Test;

class BullishPatternFilterTests {

	/** Straight lines between turning points, {@code steps} candles per leg. */
	private static List<Double> zigzag(double... turns) {
		List<Double> closes = new ArrayList<>();
		closes.add(turns[0]);
		for (int t = 1; t < turns.length; t++) {
			for (int k = 1; k <= 3; k++) {
				closes.add(turns[t - 1] + (turns[t] - turns[t - 1]) * k / 3);
			}
		}
		return closes;
	}

	/** Premium tops out at 100 three times while the lows rise 80, 86, 92. */
	private static List<Double> triangle() {
		return zigzag(85, 100, 80, 100, 86, 100, 92, 98);
	}

	@Test
	void detectsBreakoutAboveResistance() {
		List<Double> closes = triangle();
		closes.add(104.0);

		AscendingContinuousPatternResult result = BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakoutConfirmed()).isTrue();
		assertThat(result.resistance()).isEqualTo(100.0);
		assertThat(result.risingLows()).containsExactly(80.0, 86.0, 92.0);
		assertThat(result.target()).isEqualTo(120.0);
	}

	@Test
	void detectsFormingPatternBeforeBreakout() {
		List<Double> closes = triangle();
		closes.add(99.0);

		AscendingContinuousPatternResult result = BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakoutConfirmed()).isFalse();
	}

	@Test
	void breakoutOnLatestCandleReportsOneCandleAgo() {
		List<Double> closes = triangle();
		closes.add(104.0);

		AscendingContinuousPatternResult result = BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes, 3);

		assertThat(result.breakoutConfirmed()).isTrue();
		assertThat(result.breakoutCandlesAgo()).isEqualTo(1);
	}

	@Test
	void earlierBreakoutStillHoldingCountsOnlyWithinTheWindow() {
		List<Double> closes = triangle();
		closes.add(104.0); // breakout
		closes.add(106.0);
		closes.add(105.0); // latest: breakout was 3 candles ago

		assertThat(BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes, 1).breakoutConfirmed())
				.isFalse();
		assertThat(BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes, 2).breakoutConfirmed())
				.isFalse();

		AscendingContinuousPatternResult result = BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes, 3);
		assertThat(result.detected()).isTrue();
		assertThat(result.breakoutConfirmed()).isTrue();
		assertThat(result.breakoutCandlesAgo()).isEqualTo(3);
		assertThat(result.resistance()).isEqualTo(100.0);
		assertThat(result.target()).isEqualTo(120.0);
		assertThat(result.lastClose()).isEqualTo(105.0);
	}

	@Test
	void breakoutThatFellBackBelowResistanceIsNotCounted() {
		List<Double> closes = triangle();
		closes.add(104.0); // breakout
		closes.add(99.0); // back inside the triangle: a failed breakout

		AscendingContinuousPatternResult result = BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes, 3);

		assertThat(result.breakoutConfirmed()).isFalse();
	}

	@Test
	void rejectsFallingLows() {
		List<Double> closes = zigzag(85, 100, 92, 100, 86, 100, 80, 95);
		closes.add(99.0);

		AscendingContinuousPatternResult result = BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes);

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).isEqualTo("Swing lows are not rising");
	}

	@Test
	void rejectsPriceBackBelowSupport() {
		List<Double> closes = triangle();
		closes.add(88.0);

		assertThat(BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes).detected()).isFalse();
	}

	@Test
	void rejectsSteadyUptrend() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i < 30; i++) {
			closes.add(50.0 + i);
		}

		assertThat(BullishPatternFilter.ascendingContinuousTrianglePattern("ID", closes).detected()).isFalse();
	}

	@Test
	void reportsNotEnoughHistory() {
		AscendingContinuousPatternResult result = BullishPatternFilter.ascendingContinuousTrianglePattern("ID",
				List.of(1.0, 2.0, 3.0));

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).contains("Not enough price history");
	}

	// ---- Triangle bottom (on the index's chart) ----

	/**
	 * A decline from 26000 that flattens into a triangle: highs 26000, 25970, 25940, 25910 (falling 5 a candle),
	 * lows 25800, 25815, 25830, 25845 (rising 2.5 a candle). Ends inside the triangle at 25870.
	 */
	private static List<Double> triangleBottom() {
		return zigzag(25950, 26000, 25800, 25970, 25815, 25940, 25830, 25910, 25845, 25870);
	}

	@Test
	void detectsTriangleBottomBreakout() {
		List<Double> closes = triangleBottom();
		closes.add(25900.0);

		TriangleBottomResult result = BullishPatternFilter.triangleBottomCheck("nifty", closes, 1);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakoutConfirmed()).isTrue();
		assertThat(result.resistance()).isEqualTo(25875.0);
		assertThat(result.support()).isEqualTo(25855.0);
		// Height at the triangle's start (26000 - 25792.5) added to the breakout line.
		assertThat(result.target()).isEqualTo(26082.5);
	}

	@Test
	void detectsTriangleBottomStillForming() {
		TriangleBottomResult result = BullishPatternFilter.triangleBottomCheck("nifty", triangleBottom(), 1);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakoutConfirmed()).isFalse();
	}

	@Test
	void triangleBottomRejectsPriceFallingOutBelowSupport() {
		List<Double> closes = triangleBottom();
		closes.add(25800.0);

		TriangleBottomResult result = BullishPatternFilter.triangleBottomCheck("nifty", closes, 1);

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).isEqualTo("Price fell out of the triangle");
	}

	@Test
	void triangleBottomRejectsSteadyUptrend() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			closes.add(25000.0 + i * 5);
		}

		assertThat(BullishPatternFilter.triangleBottomCheck("nifty", closes, 1).detected()).isFalse();
	}

	@Test
	void triangleBottomNeedsEnoughHistory() {
		TriangleBottomResult result = BullishPatternFilter.triangleBottomCheck("nifty", List.of(1.0, 2.0, 3.0), 1);

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).contains("Not enough price history");
	}

	@Test
	void triangleBottomRulesOutPutsOnlyAfterBreakout() {
		TriangleBottomResult broken = new TriangleBottomResult("nifty", true, true, 100, 90, 120, 101, "breakout");
		TriangleBottomResult forming = new TriangleBottomResult("nifty", true, false, 100, 90, 120, 95, "forming");

		OptionChain dropped = BullishPatternFilter.filterOutTriangleBottom(chain(), broken, false);
		assertThat(dropped.strikes()).isNotEmpty().allSatisfy(s -> {
			assertThat(s.call()).isNotNull();
			assertThat(s.put()).isNull();
		});

		// Forming, not detected and conflicting with a bearish pattern all leave the chain untouched.
		OptionChain original = chain();
		assertThat(BullishPatternFilter.filterOutTriangleBottom(original, forming, false)).isSameAs(original);
		assertThat(BullishPatternFilter.filterOutTriangleBottom(original, null, false)).isSameAs(original);
		assertThat(BullishPatternFilter.filterOutTriangleBottom(original, broken, true)).isSameAs(original);
	}

	@Test
	void triangleBottomIsAKnownTrendPattern() {
		assertThat(IndexQuoteService.TrendPattern.fromId("triangleBottom"))
				.isEqualTo(IndexQuoteService.TrendPattern.TRIANGLE_BOTTOM);
		assertThat(IndexQuoteService.TrendPattern.TRIANGLE_BOTTOM.bearish()).isFalse();
	}

	private static OptionLeg leg(String id) {
		return new OptionLeg(100, 0, 0, 0, 0, 0, 0, 0, 0, id);
	}

	/** Strikes 25000..26000 every 100, both sides listed; underlying 25520 so 25500 is at the money. */
	private static OptionChain chain() {
		List<OptionStrike> strikes = new ArrayList<>();
		for (int s = 25000; s <= 26000; s += 100) {
			strikes.add(new OptionStrike(s, leg("CE" + s), leg("PE" + s)));
		}
		return new OptionChain("NIFTY", "08-Dec-2026", 25520, "ts", List.of("08-Dec-2026"), strikes);
	}

	@Test
	void keepsOnlyMatchingContracts() throws Exception {
		BullishPatternFilter.LegCheck check = (strike, side) ->
				(strike.strike() == 25500 && side == OptionSide.CALL)
						|| (strike.strike() == 25600 && side == OptionSide.PUT);

		OptionChain result = BullishPatternFilter.filterAscendingContinuousTrianglePattern(chain(), 10, check);

		assertThat(result.strikes()).extracting(OptionStrike::strike).containsExactly(25500, 25600);
		assertThat(result.strikes().get(0).call()).isNotNull();
		assertThat(result.strikes().get(0).put()).isNull();
		assertThat(result.strikes().get(1).call()).isNull();
		assertThat(result.strikes().get(1).put()).isNotNull();
		assertThat(result.underlyingValue()).isEqualTo(25520);
	}

	@Test
	void checksOnlyStrikesNearTheMoney() throws Exception {
		Set<Integer> checked = new TreeSet<>();
		BullishPatternFilter.LegCheck check = (strike, side) -> {
			checked.add(strike.strike());
			return true;
		};

		OptionChain result = BullishPatternFilter.filterAscendingContinuousTrianglePattern(chain(), 2, check);

		assertThat(checked).containsExactly(25300, 25400, 25500, 25600, 25700);
		assertThat(result.strikes()).extracting(OptionStrike::strike)
				.containsExactly(25300, 25400, 25500, 25600, 25700);
	}

	@Test
	void doesNotCheckSidesAlreadyRemoved() throws Exception {
		// After filterBears drops the calls, only puts should be checked.
		OptionChain putsOnly = new OptionChain("NIFTY", "08-Dec-2026", 25520, "ts", List.of(),
				List.of(new OptionStrike(25500, null, leg("PE25500"))));
		List<OptionSide> checkedSides = new ArrayList<>();
		BullishPatternFilter.LegCheck check = (strike, side) -> checkedSides.add(side);

		OptionChain result = BullishPatternFilter.filterAscendingContinuousTrianglePattern(putsOnly, 10, check);

		assertThat(checkedSides).containsExactly(OptionSide.PUT);
		assertThat(result.strikes()).hasSize(1);
		assertThat(result.strikes().get(0).call()).isNull();
	}

	@Test
	void noMatchesGivesEmptyChainWithMetadata() throws Exception {
		OptionChain result = BullishPatternFilter.filterAscendingContinuousTrianglePattern(chain(), 10, (s, side) -> false);

		assertThat(result.strikes()).isEmpty();
		assertThat(result.expiry()).isEqualTo("08-Dec-2026");
		assertThat(result.expiryDates()).containsExactly("08-Dec-2026");
	}

	@Test
	void unlistedSideIsNotDetectedWithoutFetching() throws Exception {
		OptionLeg put = new OptionLeg(100, 0, 0, 0, 0, 0, 0, 0, 0, "OPTIDXNIFTY08-12-2026PE25700.00");
		OptionStrike strike = new OptionStrike(25700, null, put);

		// No service needed: a strike without a call contract is answered before any fetch.
		AscendingContinuousPatternResult result = BullishPatternFilter.ascendingContinuousTrianglePattern(strike,
				OptionSide.CALL, null, 5);

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).isEqualTo("No listed contract for 25700 CE");
	}
}
