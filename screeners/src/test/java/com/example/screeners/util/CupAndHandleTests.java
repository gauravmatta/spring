package com.example.screeners.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

import java.util.ArrayList;
import java.util.List;

import com.example.screeners.dtos.CupAndHandleResult;
import com.example.screeners.dtos.InvertedCupAndHandleResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionStrike;
import org.junit.jupiter.api.Test;

/** Bullish cup and handle on the index chart; mirrors {@link BearishPatternFilterTests}. */
class CupAndHandleTests {

	/** 40-minute rounded cup at Nifty scale: 25700 down to 25600 and back up to 25700. */
	private static List<Double> cup() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(25700 - 100 * Math.sin(Math.PI * i / 40));
		}
		return closes;
	}

	@Test
	void detectsPatternWithBreakout() {
		List<Double> closes = cup();
		closes.addAll(List.of(25690.0, 25680.0, 25670.0, 25680.0, 25690.0, 25710.0)); // handle, then close above 25700

		CupAndHandleResult result = BullishPatternFilter.cupAndHandleCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakoutConfirmed()).isTrue();
		assertThat(result.cupBottom()).isEqualTo(25600.0);
		assertThat(result.rightRim()).isEqualTo(25700.0, offset(1e-9));
		assertThat(result.handleLow()).isEqualTo(25670.0);
		assertThat(result.target()).isEqualTo(25800.0);
	}

	@Test
	void detectsFormingPatternWithoutBreakout() {
		List<Double> closes = cup();
		closes.addAll(List.of(25690.0, 25680.0, 25670.0, 25675.0));

		CupAndHandleResult result = BullishPatternFilter.cupAndHandleCheck("nifty", closes);

		assertThat(result.detected()).isTrue();
		assertThat(result.breakoutConfirmed()).isFalse();
	}

	@Test
	void rejectsHandleThatRetracesTooMuch() {
		List<Double> closes = cup();
		closes.addAll(List.of(25670.0, 25640.0, 25620.0, 25630.0)); // gives back 80% of the cup depth

		assertThat(BullishPatternFilter.cupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsSteadyDowntrend() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			closes.add(25700.0 - 2 * i);
		}

		assertThat(BullishPatternFilter.cupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void doesNotMistakeInvertedCupForCup() {
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(25600 + 100 * Math.sin(Math.PI * i / 40));
		}
		closes.addAll(List.of(25610.0, 25620.0, 25630.0, 25625.0));

		assertThat(BullishPatternFilter.cupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void rejectsRimsTooFarApartForIntraday() {
		// Rims 1% apart (~256 points) are far beyond the 0.15% intraday rim tolerance.
		List<Double> closes = new ArrayList<>();
		for (int i = 0; i <= 40; i++) {
			closes.add(25700 - 256.0 * i / 40 - 100 * Math.sin(Math.PI * i / 40));
		}
		closes.addAll(List.of(25434.0, 25424.0, 25414.0, 25430.0));

		assertThat(BullishPatternFilter.cupAndHandleCheck("nifty", closes).detected()).isFalse();
	}

	@Test
	void longerTimeframeAcceptsWiderSwings() {
		// Rims 0.25% apart: too far apart on the 1-minute chart, within the 5-minute limit (0.15% x 2.24).
		// The cup drops straight down after the left rim so no other bar can stand in as a closer rim.
		List<Double> closes = new ArrayList<>();
		closes.add(25700.0);
		for (int i = 1; i <= 40; i++) {
			double price = 25700 - 64.0 * i / 40 - 250 * Math.sin(Math.PI * i / 40);
			closes.add(i < 5 ? Math.min(price, 25520.0) : price);
		}
		closes.addAll(List.of(25610.0, 25590.0, 25570.0, 25585.0));

		assertThat(BullishPatternFilter.cupAndHandleCheck("nifty", closes, 1).detected()).isFalse();
		assertThat(BullishPatternFilter.cupAndHandleCheck("nifty", closes, 5).detected()).isTrue();
	}

	@Test
	void reportsNotEnoughHistory() {
		CupAndHandleResult result = BullishPatternFilter.cupAndHandleCheck("nifty", List.of(25600.0, 25601.0));

		assertThat(result.detected()).isFalse();
		assertThat(result.message()).contains("Not enough price history");
	}

	private static OptionChain chain() {
		OptionLeg leg = new OptionLeg(100, 0, 0, 0, 0, 0, 0, 0, 0, "ID");
		return new OptionChain("NIFTY", "08-Dec-2026", 25700, "ts", List.of("08-Dec-2026"), List.of(
				new OptionStrike(25600, leg, leg),
				new OptionStrike(25700, null, leg),
				new OptionStrike(25800, leg, leg)));
	}

	private static CupAndHandleResult detected() {
		List<Double> closes = cup();
		closes.addAll(List.of(25690.0, 25680.0, 25670.0, 25675.0));
		return BullishPatternFilter.cupAndHandleCheck("nifty", closes);
	}

	private static final InvertedCupAndHandleResult NO_BEARISH =
			InvertedCupAndHandleResult.notDetected("nifty", 100, "none");

	@Test
	void patternDetectedKeepsOnlyCalls() {
		OptionChain result = BullishPatternFilter.filterOutCupAndHandle(chain(), detected(), NO_BEARISH);

		assertThat(result.strikes()).extracting(OptionStrike::strike).containsExactly(25600, 25800);
		assertThat(result.strikes()).allSatisfy(s -> {
			assertThat(s.put()).isNull();
			assertThat(s.call()).isNotNull();
		});
		assertThat(result.underlyingValue()).isEqualTo(25700);
		assertThat(result.expiry()).isEqualTo("08-Dec-2026");
	}

	@Test
	void noPatternReturnsChainUnchanged() {
		OptionChain chain = chain();
		CupAndHandleResult none = CupAndHandleResult.notDetected("nifty", 100, "none");

		assertThat(BullishPatternFilter.filterOutCupAndHandle(chain, none, NO_BEARISH)).isSameAs(chain);
	}

	@Test
	void conflictingBearishPatternReturnsChainUnchanged() {
		OptionChain chain = chain();
		InvertedCupAndHandleResult bearish = new InvertedCupAndHandleResult("nifty", true, false,
				0, 0, 0, 0, 0, 0, "detected");

		assertThat(BullishPatternFilter.filterOutCupAndHandle(chain, detected(), bearish)).isSameAs(chain);
	}
}
