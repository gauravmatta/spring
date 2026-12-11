package com.example.screeners.util;

import static com.example.screeners.constants.AppConstants.MARKET_CLOSE;
import static com.example.screeners.constants.AppConstants.MARKET_OPEN;
import static com.example.screeners.constants.AppConstants.MAX_CHASE_FRACTION;
import static com.example.screeners.constants.AppConstants.MAX_SPREAD_PCT;
import static com.example.screeners.constants.AppConstants.MAX_TICK_AGE_CANDLES;
import static com.example.screeners.constants.AppConstants.MIN_OI;
import static com.example.screeners.constants.AppConstants.MIN_PREMIUM;
import static com.example.screeners.constants.AppConstants.MIN_REWARD_RISK;
import static com.example.screeners.constants.AppConstants.MIN_VOLUME;
import static com.example.screeners.constants.AppConstants.SCORE_REWARD_RISK_CAP;
import static com.example.screeners.constants.AppConstants.W_EXTENSION;
import static com.example.screeners.constants.AppConstants.W_LIQUIDITY;
import static com.example.screeners.constants.AppConstants.W_REWARD_RISK;
import static com.example.screeners.constants.AppConstants.W_SPREAD;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;

import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.BuyablePick;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionSide;

/**
 * Rules that decide whether an option contract is buyable right now, and how the ones that are get ranked.
 *
 * Every method is pure: the clock, the contract's quote and its pattern result are passed in, so the rules can be
 * tested without NSE. The service fetches the data and calls these in order, cheapest first, so a contract that
 * fails on its quote never costs a premium-chart request.
 */
public final class BuyableNowFilter {

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

	private BuyableNowFilter() {
	}

	/** A contract either becomes a pick or is dropped for one reason. */
	public record Evaluation(BuyablePick pick, String rejection) {

		public static Evaluation reject(String reason) {
			return new Evaluation(null, reason);
		}

		public boolean accepted() {
			return pick != null;
		}
	}

	/**
	 * Why new entries can't be taken at {@code nowIst}, or empty while they can: NSE's weekday session from
	 * {@link com.example.screeners.constants.AppConstants#MARKET_OPEN} until {@code cutoffMinutes} before
	 * {@link com.example.screeners.constants.AppConstants#MARKET_CLOSE}.
	 *
	 * Exchange holidays aren't known here; on one, every contract fails the fresh-data check instead.
	 */
	public static Optional<String> closedReason(LocalDateTime nowIst, int cutoffMinutes) {
		DayOfWeek day = nowIst.getDayOfWeek();
		if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
			return Optional.of("Market closed: NSE does not trade on weekends");
		}
		LocalTime time = nowIst.toLocalTime();
		LocalTime lastEntry = MARKET_CLOSE.minusMinutes(cutoffMinutes);
		if (time.isBefore(MARKET_OPEN)) {
			return Optional.of("Market not open yet: the session starts at " + MARKET_OPEN + " IST");
		}
		if (!time.isBefore(MARKET_CLOSE)) {
			return Optional.of("Market closed: the session ended at " + MARKET_CLOSE + " IST");
		}
		if (!time.isBefore(lastEntry)) {
			return Optional.of("No new entries in the last " + cutoffMinutes + " minutes of the session (after "
					+ lastEntry + " IST)");
		}
		return Optional.empty();
	}

	/**
	 * Liquidity and price checks that need only the option chain's quote: rule 5. Empty when the leg passes.
	 */
	public static Optional<String> quoteRejection(OptionLeg leg) {
		if (leg == null || leg.identifier() == null || leg.identifier().isBlank()) {
			return Optional.of("Not listed");
		}
		if (leg.bidPrice() <= 0 || leg.askPrice() <= 0) {
			return Optional.of("No bid or ask");
		}
		if (leg.lastPrice() < MIN_PREMIUM) {
			return Optional.of("Premium below ₹" + fmt(MIN_PREMIUM));
		}
		if (leg.volume() < MIN_VOLUME) {
			return Optional.of("Volume below " + MIN_VOLUME);
		}
		if (leg.openInterest() < MIN_OI) {
			return Optional.of("Open interest below " + MIN_OI);
		}
		if (spread(leg) > MAX_SPREAD_PCT) {
			return Optional.of("Spread wider than " + fmt(MAX_SPREAD_PCT * 100) + "%");
		}
		return Optional.empty();
	}

	/**
	 * Applies rules 2, 3, 4 and 7 to a contract that already passed {@link #quoteRejection}, and builds its pick.
	 * The score is left at 0; {@link #rank} sets it once every candidate is known.
	 *
	 * @param lastTick         time of the contract's latest premium tick, IST; empty when unknown
	 * @param timeframeMinutes candle size the pattern was checked on; the tick may be two of these old
	 */
	public static Evaluation evaluate(int strike, OptionSide side, OptionLeg leg,
			AscendingContinuousPatternResult pattern, Optional<LocalDateTime> lastTick, LocalDateTime nowIst,
			int timeframeMinutes) {
		// 2. Fresh data.
		if (lastTick.isEmpty()) {
			return Evaluation.reject("No premium ticks");
		}
		Duration maxAge = Duration.ofMinutes((long) MAX_TICK_AGE_CANDLES * timeframeMinutes);
		if (Duration.between(lastTick.get(), nowIst).compareTo(maxAge) > 0) {
			return Evaluation.reject("Last tick older than " + MAX_TICK_AGE_CANDLES + " candles");
		}

		// 3. Breakout confirmed; forming patterns don't count.
		if (pattern == null || !pattern.detected()) {
			return Evaluation.reject("No ascending triangle");
		}
		if (!pattern.breakoutConfirmed()) {
			return Evaluation.reject("Triangle still forming, no breakout");
		}

		double resistance = pattern.resistance();
		double height = pattern.target() - resistance;
		if (height <= 0) {
			return Evaluation.reject("No ascending triangle");
		}

		// 4. Not chasing: at least half of the measured move is still ahead.
		double moved = pattern.lastClose() - resistance;
		if (moved > MAX_CHASE_FRACTION * height) {
			return Evaluation.reject("Already moved more than " + fmt(MAX_CHASE_FRACTION * 100) + "% of the target");
		}

		// 7. Reward:risk, buying at the ask with the stop at the broken resistance.
		double entry = leg.askPrice();
		double stop = resistance;
		double target = pattern.target();
		if (entry <= stop) {
			return Evaluation.reject("Ask not above the broken resistance");
		}
		if (entry >= target) {
			return Evaluation.reject("Ask already at the target");
		}
		double rewardRisk = (target - entry) / (entry - stop);
		if (rewardRisk < MIN_REWARD_RISK) {
			return Evaluation.reject("Reward:risk below " + fmt(MIN_REWARD_RISK));
		}

		return new Evaluation(new BuyablePick(strike, side == OptionSide.CALL ? "CE" : "PE", leg.identifier(),
				round2(entry), round2(stop), round2(target), round2(rewardRisk), leg.lastPrice(), leg.bidPrice(),
				leg.askPrice(), round2(spread(leg) * 100), leg.volume(), leg.openInterest(), round2(resistance),
				round2(Math.max(0, moved) / height * 100), lastTick.get().toLocalTime().format(TIME), 0,
				pattern.breakoutCandlesAgo()), null);
	}

	/**
	 * Scores the candidates and returns the best {@code limit}, best first.
	 *
	 * The score is a weighted sum of four components, each min-max scaled to 0..1 across the candidates so a
	 * component that doesn't differ between them doesn't move the ranking: reward:risk (capped), liquidity
	 * (log of volume plus log of open interest), spread (tighter is better) and extension (less of the move
	 * used is better). With a single candidate, or a component equal across all, that component scores 1.
	 */
	public static List<BuyablePick> rank(List<BuyablePick> candidates, int limit) {
		if (candidates.isEmpty()) {
			return List.of();
		}
		double[] rr = scaled(candidates, p -> Math.min(p.rewardRisk(), SCORE_REWARD_RISK_CAP), true);
		double[] liquidity = scaled(candidates,
				p -> Math.log10(1 + p.volume()) + Math.log10(1 + p.openInterest()), true);
		double[] spread = scaled(candidates, BuyablePick::spreadPct, false);
		double[] extension = scaled(candidates, BuyablePick::movePct, false);

		List<BuyablePick> scored = new ArrayList<>();
		for (int i = 0; i < candidates.size(); i++) {
			double score = W_REWARD_RISK * rr[i] + W_LIQUIDITY * liquidity[i] + W_SPREAD * spread[i]
					+ W_EXTENSION * extension[i];
			scored.add(candidates.get(i).withScore(Math.round(score * 1000) / 10.0));
		}
		return scored.stream()
				.sorted(Comparator.comparingDouble(BuyablePick::score).reversed()
						.thenComparing(Comparator.comparingDouble(BuyablePick::rewardRisk).reversed()))
				.limit(limit)
				.toList();
	}

	/** Each candidate's value scaled to 0..1 (1 = best); all 1 when the values don't differ. */
	private static double[] scaled(List<BuyablePick> picks, ToDoubleFunction<BuyablePick> value,
			boolean higherIsBetter) {
		double[] v = picks.stream().mapToDouble(value).toArray();
		double min = Double.POSITIVE_INFINITY;
		double max = Double.NEGATIVE_INFINITY;
		for (double x : v) {
			min = Math.min(min, x);
			max = Math.max(max, x);
		}
		double[] out = new double[v.length];
		for (int i = 0; i < v.length; i++) {
			if (max - min < 1e-12) {
				out[i] = 1;
			}
			else {
				double t = (v[i] - min) / (max - min);
				out[i] = higherIsBetter ? t : 1 - t;
			}
		}
		return out;
	}

	private static double spread(OptionLeg leg) {
		return (leg.askPrice() - leg.bidPrice()) / leg.askPrice();
	}

	private static String fmt(double v) {
		return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
	}

	private static double round2(double v) {
		return Math.round(v * 100.0) / 100.0;
	}
}
