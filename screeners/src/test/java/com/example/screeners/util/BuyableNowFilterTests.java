package com.example.screeners.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.BuyablePick;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionSide;
import org.junit.jupiter.api.Test;

class BuyableNowFilterTests {

	/** Thursday 10-Dec-2026. */
	private static final LocalDateTime THU_1030 = LocalDateTime.of(2026, 12, 10, 10, 30);

	private static OptionLeg leg(double ltp, double bid, double ask, long volume, long oi) {
		return new OptionLeg(ltp, 0, 0, oi, 0, 0, volume, bid, ask, "OPTIDXNIFTY15-12-2026CE26000.00");
	}

	/** A liquid, tight contract trading at 104 with the ask at 104.2. */
	private static OptionLeg liquid() {
		return leg(104, 103.9, 104.2, 200_000, 50_000);
	}

	/** Resistance 100, height 20, target 120. */
	private static AscendingContinuousPatternResult breakout(double lastClose) {
		return new AscendingContinuousPatternResult("ID", true, true, 100, List.of(80.0, 86.0, 92.0), 120, lastClose,
				"breakout", 1);
	}

	private static BuyableNowFilter.Evaluation evaluate(OptionLeg leg, AscendingContinuousPatternResult pattern,
			LocalDateTime lastTick) {
		return BuyableNowFilter.evaluate(26000, OptionSide.CALL, leg, pattern, Optional.ofNullable(lastTick),
				THU_1030, 5);
	}

	// ---- 1. Market open ----

	@Test
	void openDuringTheSession() {
		assertThat(BuyableNowFilter.closedReason(THU_1030, 15)).isEmpty();
		assertThat(BuyableNowFilter.closedReason(THU_1030.withHour(9).withMinute(15), 15)).isEmpty();
	}

	@Test
	void closedBeforeOpenAfterCloseAndOnWeekends() {
		assertThat(BuyableNowFilter.closedReason(THU_1030.withHour(9).withMinute(14), 15)).get().asString()
				.startsWith("Market not open yet");
		assertThat(BuyableNowFilter.closedReason(THU_1030.withHour(15).withMinute(30), 15)).get().asString()
				.startsWith("Market closed");
		assertThat(BuyableNowFilter.closedReason(LocalDateTime.of(2026, 12, 12, 11, 0), 15)).get().asString()
				.contains("weekends");
	}

	@Test
	void noEntriesInTheLastMinutesWithTunableCutoff() {
		LocalDateTime at1516 = THU_1030.withHour(15).withMinute(16);
		assertThat(BuyableNowFilter.closedReason(at1516, 15)).get().asString().contains("last 15 minutes");
		assertThat(BuyableNowFilter.closedReason(THU_1030.withHour(15).withMinute(14), 15)).isEmpty();
		assertThat(BuyableNowFilter.closedReason(at1516, 0)).isEmpty();
		assertThat(BuyableNowFilter.closedReason(THU_1030.withHour(14).withMinute(45), 60)).isPresent();
	}

	// ---- 5. Liquid and cheap to trade ----

	@Test
	void liquidContractPassesTheQuoteChecks() {
		assertThat(BuyableNowFilter.quoteRejection(liquid())).isEmpty();
	}

	@Test
	void quoteChecksRejectEachProblem() {
		assertThat(BuyableNowFilter.quoteRejection(null)).contains("Not listed");
		assertThat(BuyableNowFilter.quoteRejection(leg(104, 0, 104.2, 200_000, 50_000))).contains("No bid or ask");
		assertThat(BuyableNowFilter.quoteRejection(leg(104, 103.9, 0, 200_000, 50_000))).contains("No bid or ask");
		assertThat(BuyableNowFilter.quoteRejection(leg(4, 3.9, 4.1, 200_000, 50_000))).get().asString()
				.startsWith("Premium below");
		assertThat(BuyableNowFilter.quoteRejection(leg(104, 103.9, 104.2, 9_999, 50_000))).get().asString()
				.startsWith("Volume below");
		assertThat(BuyableNowFilter.quoteRejection(leg(104, 103.9, 104.2, 200_000, 4_999))).get().asString()
				.startsWith("Open interest below");
		// (104 - 100) / 104 = 3.8%
		assertThat(BuyableNowFilter.quoteRejection(leg(102, 100, 104, 200_000, 50_000))).get().asString()
				.startsWith("Spread wider than 3%");
	}

	// ---- 2, 3, 4, 7 and the pick itself ----

	@Test
	void freshConfirmedBreakoutBecomesAPick() {
		BuyableNowFilter.Evaluation e = evaluate(liquid(), breakout(104), THU_1030.minusMinutes(1));

		assertThat(e.accepted()).isTrue();
		BuyablePick pick = e.pick();
		assertThat(pick.side()).isEqualTo("CE");
		assertThat(pick.entry()).isEqualTo(104.2);
		assertThat(pick.stopLoss()).isEqualTo(100.0);
		assertThat(pick.target()).isEqualTo(120.0);
		// (120 - 104.2) / (104.2 - 100) = 3.76
		assertThat(pick.rewardRisk()).isEqualTo(3.76);
		assertThat(pick.movePct()).isEqualTo(20.0);
		assertThat(pick.lastTickTime()).isEqualTo("10:29:00");
		assertThat(pick.breakoutCandlesAgo()).isEqualTo(1);
	}

	@Test
	void staleTickIsRejected() {
		// Two 5-minute candles = 10 minutes.
		assertThat(evaluate(liquid(), breakout(104), THU_1030.minusMinutes(10)).accepted()).isTrue();
		assertThat(evaluate(liquid(), breakout(104), THU_1030.minusMinutes(11)).rejection())
				.isEqualTo("Last tick older than 2 candles");
		assertThat(evaluate(liquid(), breakout(104), null).rejection()).isEqualTo("No premium ticks");
	}

	@Test
	void formingOrMissingPatternIsRejected() {
		AscendingContinuousPatternResult forming = new AscendingContinuousPatternResult("ID", true, false, 100,
				List.of(80.0, 86.0, 92.0), 120, 99, "forming", 0);
		assertThat(evaluate(liquid(), forming, THU_1030).rejection()).isEqualTo("Triangle still forming, no breakout");
		assertThat(evaluate(liquid(), AscendingContinuousPatternResult.notDetected("ID", 99, "none"), THU_1030)
				.rejection()).isEqualTo("No ascending triangle");
	}

	@Test
	void chasingMoreThanHalfTheMoveIsRejected() {
		// Half of the 20-point height is 10: a close of 110 is the limit.
		OptionLeg at110 = leg(110, 109.9, 110.1, 200_000, 50_000);
		assertThat(evaluate(at110, breakout(110), THU_1030).rejection()).isNotEqualTo(
				"Already moved more than 50% of the target");
		OptionLeg at111 = leg(111, 110.9, 111.1, 200_000, 50_000);
		assertThat(evaluate(at111, breakout(111), THU_1030).rejection())
				.isEqualTo("Already moved more than 50% of the target");
	}

	@Test
	void lowRewardRiskIsRejected() {
		// Entry 108: (120 - 108) / (108 - 100) = 1.5 passes; entry 108.1 gives 1.47.
		assertThat(evaluate(leg(108, 107.9, 108, 200_000, 50_000), breakout(108), THU_1030).accepted()).isTrue();
		assertThat(evaluate(leg(108, 107.9, 108.1, 200_000, 50_000), breakout(108), THU_1030).rejection())
				.isEqualTo("Reward:risk below 1.5");
	}

	@Test
	void askAtOrBelowTheStopIsRejected() {
		// The close broke out but the ask slipped back to resistance: no defined risk.
		assertThat(evaluate(leg(100, 99.9, 100, 200_000, 50_000), breakout(101), THU_1030).rejection())
				.isEqualTo("Ask not above the broken resistance");
	}

	// ---- Ranking ----

	private static BuyablePick pick(int strike, double rr, long volume, long oi, double spreadPct, double movePct) {
		return new BuyablePick(strike, "CE", "ID" + strike, 0, 0, 0, rr, 0, 0, 0, spreadPct, volume, oi, 0, movePct,
				"10:29:00", 0, 1);
	}

	@Test
	void ranksByWeightedScoreAndLimits() {
		BuyablePick best = pick(26000, 4.0, 900_000, 200_000, 0.1, 10);
		BuyablePick middle = pick(26050, 2.5, 300_000, 60_000, 0.2, 25);
		BuyablePick worst = pick(26100, 1.6, 20_000, 6_000, 0.5, 45);

		List<BuyablePick> ranked = BuyableNowFilter.rank(List.of(worst, best, middle), 2);

		assertThat(ranked).extracting(BuyablePick::strike).containsExactly(26000, 26050);
		assertThat(ranked.get(0).score()).isEqualTo(100.0);
		assertThat(ranked.get(1).score()).isBetween(0.0, 100.0);
	}

	@Test
	void singleCandidateScoresFull() {
		assertThat(BuyableNowFilter.rank(List.of(pick(26000, 2, 50_000, 10_000, 0.2, 20)), 5))
				.singleElement().extracting(BuyablePick::score).isEqualTo(100.0);
		assertThat(BuyableNowFilter.rank(List.of(), 5)).isEmpty();
	}

	@Test
	void rewardRiskIsCappedForScoring() {
		// 50 and 8 both cap at 5; the other components then decide.
		BuyablePick extreme = pick(26000, 50, 20_000, 6_000, 0.5, 45);
		BuyablePick liquid = pick(26050, 8, 900_000, 200_000, 0.1, 10);

		assertThat(BuyableNowFilter.rank(List.of(extreme, liquid), 5)).extracting(BuyablePick::strike)
				.containsExactly(26050, 26000);
	}
}
