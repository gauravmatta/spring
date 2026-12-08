package com.example.screeners.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

import java.util.ArrayList;
import java.util.List;

import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.dtos.RoundedTopResult;
import org.junit.jupiter.api.Test;

/** Bearish rounded top on the index chart. */
class RoundedTopTests {

	/** 40-minute rounded arc at Nifty scale: 25600 up to 25700 and back down to 25600. */
	private static List<Double> arc() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(25600 + 100 * Math.sin(Math.PI * i / 40));
		}
		return closes;
	}

	@Test
	void detectsPatternWithBreakdown() {
		List<Double> closes = arc();
		closes.add(25590.0); // closes below the 25600 support

		RoundedTopResult result = BearishPatternFilter.roundedTopCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakdownConfirmed()).isTrue();
		assertThat(result.top()).isEqualTo(25700.0);
		assertThat(result.rightRim()).isEqualTo(25600.0, offset(1e-9));
		assertThat(result.target()).isEqualTo(25500.0);
	}

	@Test
	void detectsFormingPatternWithoutBreakdown() {
		List<Double> closes = arc();
		closes.add(25605.0); // still holding support

		RoundedTopResult result = BearishPatternFilter.roundedTopCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakdownConfirmed()).isFalse();
	}

	@Test
	void rejectsSharpSpike() {
		// An inverted V spends only half its candles in the upper half; a rounded top needs 60%.
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(25600 + 100 * (1 - Math.abs(i - 20) / 20.0));
		}
		closes.add(25595.0);

		assertThat(BearishPatternFilter.roundedTopCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsRallyBackAboveSupport() {
		List<Double> closes = arc();
		closes.addAll(List.of(25620.0, 25650.0, 25680.0));

		assertThat(BearishPatternFilter.roundedTopCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsUprightCup() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(25700 - 100 * Math.sin(Math.PI * i / 40));
		}
		closes.add(25705.0);

		assertThat(BearishPatternFilter.roundedTopCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsSteadyUptrend() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			closes.add(25600.0 + 2 * i);
		}

		assertThat(BearishPatternFilter.roundedTopCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void reportsNotEnoughHistory() {
		RoundedTopResult result = BearishPatternFilter.roundedTopCheck("nifty", List.of(25600.0, 25601.0));

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).contains("Not enough price history");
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
		List<Double> closes = arc();
		closes.add(25590.0);
		RoundedTopResult pattern = BearishPatternFilter.roundedTopCheck("nifty", closes);

		OptionChain result = BearishPatternFilter.filterOutRoundedTop(chain(), pattern);

		assertThat(result.strikes()).extracting(OptionStrike::strike).containsExactly(25600, 25800);
		assertThat(result.strikes()).allSatisfy(s -> {
			assertThat(s.call()).isNull();
			assertThat(s.put()).isNotNull();
		});
	}

	@Test
	void noPatternReturnsChainUnchanged() {
		OptionChain chain = chain();
		RoundedTopResult none = RoundedTopResult.notDetected("nifty", 100, "none");

		assertThat(BearishPatternFilter.filterOutRoundedTop(chain, none)).isSameAs(chain);
	}
}
