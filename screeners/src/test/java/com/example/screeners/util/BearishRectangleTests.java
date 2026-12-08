package com.example.screeners.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.example.screeners.dtos.BearishRectangleResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionStrike;
import org.junit.jupiter.api.Test;

/** Bearish rectangle on the index chart. */
class BearishRectangleTests {

	/** 40 candles ranging between 25600 and 25700, touching each level every 10 candles. */
	private static List<Double> range() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			closes.add(switch (i % 10) {
				case 0 -> 25600.0;
				case 5 -> 25700.0;
				default -> 25650.0;
			});
		}
		return closes;
	}

	@Test
	void detectsRectangleWithBreakdown() {
		List<Double> closes = range();
		closes.add(25590.0);

		BearishRectangleResult result = BearishPatternFilter.bearishRectangleCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.resistance()).isEqualTo(25700.0);
		assertThat(result.support()).isEqualTo(25600.0);
		assertThat(result.target()).isEqualTo(25500.0);
	}

	@Test
	void ignoresRectangleStillInsideRange() {
		List<Double> closes = range();
		closes.add(25640.0);

		assertThat(BearishPatternFilter.bearishRectangleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsRallyBackAboveResistance() {
		List<Double> closes = range();
		closes.add(25800.0);
		closes.add(25590.0);

		assertThat(BearishPatternFilter.bearishRectangleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsTooLittleHistory() {
		assertThat(BearishPatternFilter.bearishRectangleCheck("nifty", List.of(1.0, 2.0)).detected()).isFalse();
	}

	@Test
	void dropsCallsWhenDetected() {
		List<Double> closes = range();
		closes.add(25590.0);
		BearishRectangleResult result = BearishPatternFilter.bearishRectangleCheck("nifty", closes);
		OptionLeg leg = new OptionLeg(100, 0, 0, 0, 0, 0, 0, 0, 0, "ID");
		OptionChain chain = new OptionChain("NIFTY", "08-Dec-2026", 25600, "ts", List.of("08-Dec-2026"),
				List.of(new OptionStrike(25600, leg, leg)));

		OptionChain filtered = BearishPatternFilter.filterOutBearishRectangle(chain, result);

		assertThat(filtered.strikes()).hasSize(1);
		assertThat(filtered.strikes().get(0).call()).isNull();
		assertThat(filtered.strikes().get(0).put()).isNotNull();
	}
}
