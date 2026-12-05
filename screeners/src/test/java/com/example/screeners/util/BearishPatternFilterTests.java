package com.example.screeners.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.example.screeners.dtos.InvertedCupAndHandleResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionStrike;
import org.junit.jupiter.api.Test;

class BearishPatternFilterTests {

	/** 40-bar rounded cup from 100 up to 110 and back down to 100. */
	private static List<Double> cup() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(100 + 10 * Math.sin(Math.PI * i / 40));
		}
		return closes;
	}

	@Test
	void detectsPatternWithBreakdown() {
		List<Double> closes = cup();
		closes.addAll(List.of(101.0, 102.0, 103.0, 102.0, 101.0, 99.0)); // handle, then close below 100

		InvertedCupAndHandleResult result = BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakdownConfirmed()).isTrue();
		assertThat(result.cupTop()).isEqualTo(110.0);
		assertThat(result.rightRim()).isEqualTo(100.0, org.assertj.core.data.Offset.offset(1e-9));
		assertThat(result.handleHigh()).isEqualTo(103.0);
		assertThat(result.target()).isEqualTo(90.0);
	}

	@Test
	void detectsFormingPatternWithoutBreakdown() {
		List<Double> closes = cup();
		closes.addAll(List.of(101.0, 102.0, 103.0, 102.5));

		InvertedCupAndHandleResult result = BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakdownConfirmed()).isFalse();
	}

	@Test
	void rejectsHandleThatRetracesTooMuch() {
		List<Double> closes = cup();
		closes.addAll(List.of(103.0, 106.0, 108.0, 107.0)); // recovers 80% of the cup depth

		assertThat(BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsSteadyUptrend() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			closes.add(100.0 + i);
		}

		assertThat(BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	private static OptionChain chain() {
		OptionLeg leg = new OptionLeg(100, 0, 0, 0, 0, 0, 0, 0, 0);
		return new OptionChain("NIFTY", "08-Dec-2026", 25700, "ts", List.of("08-Dec-2026"), List.of(
				new OptionStrike(25600, leg, leg),
				new OptionStrike(25700, leg, null),
				new OptionStrike(25800, leg, leg)));
	}

	@Test
	void patternDetectedKeepsOnlyPuts() {
		List<Double> closes = cup();
		closes.addAll(List.of(101.0, 102.0, 103.0, 102.5));
		InvertedCupAndHandleResult pattern = BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes);

		OptionChain result = BearishPatternFilter.filterOutInvertedCupAndHandle(chain(), pattern);

		assertThat(result.strikes()).extracting(OptionStrike::strike).containsExactly(25600, 25800);
		assertThat(result.strikes()).allSatisfy(s -> {
			assertThat(s.call()).isNull();
			assertThat(s.put()).isNotNull();
		});
		assertThat(result.underlyingValue()).isEqualTo(25700);
		assertThat(result.expiry()).isEqualTo("08-Dec-2026");
	}

	@Test
	void noPatternReturnsChainUnchanged() {
		OptionChain chain = chain();
		InvertedCupAndHandleResult none = InvertedCupAndHandleResult.notDetected("nifty", 100, "none");

		assertThat(BearishPatternFilter.filterOutInvertedCupAndHandle(chain, none)).isSameAs(chain);
	}

	@Test
	void reportsNotEnoughHistory() {
		InvertedCupAndHandleResult result = BearishPatternFilter.invertedCupAndHandleCheck("nifty",
				List.of(100.0, 101.0));

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).contains("Not enough price history");
	}
}
