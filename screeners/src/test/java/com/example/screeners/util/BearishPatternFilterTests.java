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

	/** 40-minute rounded cup at Nifty scale: 25600 up to 25700 and back down to 25600. */
	private static List<Double> cup() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(25600 + 100 * Math.sin(Math.PI * i / 40));
		}
		return closes;
	}

	@Test
	void detectsPatternWithBreakdown() {
		List<Double> closes = cup();
		closes.addAll(List.of(25610.0, 25620.0, 25630.0, 25620.0, 25610.0, 25590.0)); // handle, then close below 25600

		InvertedCupAndHandleResult result = BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakdownConfirmed()).isTrue();
		assertThat(result.cupTop()).isEqualTo(25700.0);
		assertThat(result.rightRim()).isEqualTo(25600.0, org.assertj.core.data.Offset.offset(1e-9));
		assertThat(result.handleHigh()).isEqualTo(25630.0);
		assertThat(result.target()).isEqualTo(25500.0);
	}

	@Test
	void detectsFormingPatternWithoutBreakdown() {
		List<Double> closes = cup();
		closes.addAll(List.of(25610.0, 25620.0, 25630.0, 25625.0));

		InvertedCupAndHandleResult result = BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakdownConfirmed()).isFalse();
	}

	@Test
	void rejectsHandleThatRetracesTooMuch() {
		List<Double> closes = cup();
		closes.addAll(List.of(25630.0, 25660.0, 25680.0, 25670.0)); // recovers 80% of the cup depth

		assertThat(BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsSteadyUptrend() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			closes.add(25600.0 + 2 * i);
		}

		assertThat(BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsRimsTooFarApartForIntraday() {
		// Rims 1% apart (~256 points) are far beyond the 0.15% intraday rim tolerance.
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(25600 + 256.0 * i / 40 + 100 * Math.sin(Math.PI * i / 40));
		}
		closes.addAll(List.of(25866.0, 25876.0, 25886.0, 25870.0));

		assertThat(BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void longerTimeframeAcceptsWiderSwings() {
		// Rims 0.25% apart: too far apart on the 1-minute chart, within the 5-minute limit (0.15% x 2.24).
		// The cup jumps straight up after the left rim so no other bar can stand in as a closer rim.
		List<Double> closes = new ArrayList<>();
		closes.add(25600.0);
		for (int i = 1; i <= 40; i++) {
			double price = 25600 + 64.0 * i / 40 + 250 * Math.sin(Math.PI * i / 40);
			closes.add(i < 5 ? Math.max(price, 25780.0) : price);
		}
		closes.addAll(List.of(25690.0, 25710.0, 25730.0, 25715.0));

		assertThat(BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes, 1).detected()).isFalse();
		assertThat(BearishPatternFilter.invertedCupAndHandleCheck("nifty", closes, 5).detected()).isTrue();
	}

	private static OptionChain chain() {
		OptionLeg leg = new OptionLeg(100, 0, 0, 0, 0, 0, 0, 0, 0, "ID");
		return new OptionChain("NIFTY", "08-Dec-2026", 25700, "ts", List.of("08-Dec-2026"), List.of(
				new OptionStrike(25600, leg, leg),
				new OptionStrike(25700, leg, null),
				new OptionStrike(25800, leg, leg)));
	}

	@Test
	void patternDetectedKeepsOnlyPuts() {
		List<Double> closes = cup();
		closes.addAll(List.of(25610.0, 25620.0, 25630.0, 25625.0));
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
				List.of(25600.0, 25601.0));

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).contains("Not enough price history");
	}
}
