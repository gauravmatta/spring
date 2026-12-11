package com.algotrade.screener.engine;

import com.algotrade.screener.analysis.BlackScholes;
import com.algotrade.screener.analysis.CandleAggregator;
import com.algotrade.screener.analysis.Indicators;
import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.marketdata.MarketDataProvider;
import com.algotrade.screener.marketdata.MarketHours;
import com.algotrade.screener.model.Candle;
import com.algotrade.screener.model.OptionQuote;
import com.algotrade.screener.model.OptionType;
import com.algotrade.screener.model.Underlying;
import com.algotrade.screener.persistence.Recommendation;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Applies the buy rules to one underlying:
 * <ol>
 *   <li>Market open (09:15-15:30 IST), no new entries in the last N minutes</li>
 *   <li>Index trend agrees (EMA9/EMA21 stack, price vs VWAP, EMA21 slope)</li>
 *   <li>Index breakout confirmed on a closed candle (range break + body + volume)</li>
 *   <li>Not chasing (within 50% of the pattern height and ATR limit beyond the level, RSI, premium extension)</li>
 *   <li>Contract is liquid and cheap to trade (premium, volume, OI, spread, lot capital, delta)</li>
 *   <li>Last premium tick is no older than N candles of the chosen timeframe</li>
 *   <li>Option premium itself is breaking out</li>
 *   <li>Risk/reward: stop = broken level, target = level + pattern height, repriced with Black-Scholes</li>
 * </ol>
 */
@Component
public class SignalEngine {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final double RATE = 0.065;
    private static final int ATR_PERIOD = 14;
    private static final double TICK = 0.05;

    private final MarketDataProvider market;
    private final ScreenerProperties p;

    public SignalEngine(MarketDataProvider market, ScreenerProperties p) {
        this.market = market;
        this.p = p;
    }

    public UnderlyingScan scan(Underlying u, int tf, Instant now) {
        return scan(u, tf, now, p.getBreakoutValidCandles());
    }

    /** @param window the breakout must have happened within the last {@code window} closed candles */
    public UnderlyingScan scan(Underlying u, int tf, Instant now, int window) {
        try {
            return doScan(u, tf, now, window);
        } catch (RuntimeException e) {
            return UnderlyingScan.idle(u, 0, "NEUTRAL", "Market data unavailable: " + e.getMessage());
        }
    }

    private UnderlyingScan doScan(Underlying u, int tf, Instant now, int window) {
        if (!market.isMarketOpen(now)) {
            return UnderlyingScan.idle(u, 0, "NEUTRAL", "Market is closed");
        }
        if (MarketHours.minutesToClose(now) < p.getNoEntryLastMinutes()) {
            return UnderlyingScan.idle(u, 0, "NEUTRAL", "Last " + p.getNoEntryLastMinutes()
                    + " minutes before the close - no new entries");
        }
        List<Candle> candles = CandleAggregator.aggregate(market.indexCandles(u), tf, now);
        int need = Math.max(p.getBreakoutLookback() + window + 2, ATR_PERIOD + 2);
        if (candles.size() < need) {
            return UnderlyingScan.idle(u, 0, "NEUTRAL", "Not enough candle history yet");
        }
        double spot = market.spot(u);

        int n = candles.size();
        Candle last = candles.get(n - 1);
        double atr = Indicators.atr(candles, ATR_PERIOD);
        double[] closes = Indicators.closes(candles);
        double rsi = Indicators.rsi(closes, ATR_PERIOD);
        double[] ema9 = Indicators.ema(closes, 9);
        double[] ema21 = Indicators.ema(closes, 21);
        double vwap = Indicators.vwap(sessionCandles(candles));

        int dir = trend(last.close(), ema9[n - 1], ema21[n - 1], ema21[n - 4], vwap);
        String trendName = dir > 0 ? "BULLISH" : dir < 0 ? "BEARISH" : "NEUTRAL";
        if (dir == 0 || atr <= 0) {
            return new UnderlyingScan(u, u.displayName, spot, trendName, atr, rsi, null, "IDLE",
                    "Index trend is not aligned (EMA9/EMA21/VWAP disagree) - no trade", 0, Map.of(), List.of());
        }

        Breakout bo = findBreakout(candles, dir, atr, window);
        if (bo == null) {
            return new UnderlyingScan(u, u.displayName, spot, trendName, atr, rsi, null, "WAIT",
                    "Trend is " + trendName.toLowerCase() + " but no confirmed breakout in the last "
                            + window + (window == 1 ? " candle" : " candles"), 0, Map.of(), List.of());
        }

        double extension = dir * (last.close() - bo.level) / atr;
        if (extension > p.getMaxExtensionAtr()) {
            return scanWait(u, spot, trendName, atr, rsi, bo.level, String.format(
                    "Breakout confirmed but price is %.2f ATR beyond the level (max %.1f) - chasing, wait for a pullback",
                    extension, p.getMaxExtensionAtr()));
        }
        double heightLimit = p.getMaxExtensionHeightPct() * bo.height;
        if (bo.height > 0 && dir * (last.close() - bo.level) > heightLimit) {
            return scanWait(u, spot, trendName, atr, rsi, bo.level, String.format(
                    "Breakout confirmed but price is beyond %.0f%% of the %.2f pattern height - chasing, wait for a pullback",
                    p.getMaxExtensionHeightPct() * 100, bo.height));
        }
        boolean overheated = dir > 0 ? rsi > p.getMaxRsi() : rsi < 100 - p.getMaxRsi();
        if (overheated) {
            return scanWait(u, spot, trendName, atr, rsi, bo.level,
                    String.format("Breakout confirmed but RSI %.0f is stretched - chasing", rsi));
        }

        // stop = the broken level, target = level + consolidation height (ATR-based fallback for a zero-height range)
        double indexStop = bo.height > 0 ? bo.level : bo.level - dir * p.getStopAtr() * atr;
        double indexTarget = bo.height > 0 ? bo.level + dir * bo.height : spot + dir * p.getTargetAtr() * atr;

        Map<String, Integer> rejections = new LinkedHashMap<>();
        List<Recommendation> found = new ArrayList<>();
        LocalDate expiry = market.nearestExpiry(u);
        OptionType wanted = dir > 0 ? OptionType.CE : OptionType.PE;
        List<OptionQuote> chain = market.optionChain(u, expiry, wanted);

        for (OptionQuote q : chain) {
            Recommendation r = evaluate(q, u, tf, now, spot, dir, bo, indexStop, indexTarget, extension, atr, window,
                    rejections);
            if (r != null) {
                found.add(r);
            }
        }
        found.sort(Comparator.comparingDouble(Recommendation::getScore).reversed());
        List<Recommendation> top = found.size() > p.getMaxResultsPerUnderlying()
                ? new ArrayList<>(found.subList(0, p.getMaxResultsPerUnderlying())) : found;

        String state = top.isEmpty() ? "WAIT" : "SIGNAL";
        String msg = top.isEmpty()
                ? "Valid " + trendName.toLowerCase() + " breakout but no contract passed liquidity / freshness / risk checks"
                : top.size() + " buyable " + wanted + " contract(s)";
        return new UnderlyingScan(u, u.displayName, spot, trendName, atr, rsi, bo.level, state, msg,
                chain.size(), rejections, top);
    }

    // -------------------------------------------------------------- index logic

    private int trend(double close, double ema9, double ema21, double ema21Before, double vwap) {
        if (close > ema21 && ema9 > ema21 && ema21 > ema21Before && close > vwap) {
            return 1;
        }
        if (close < ema21 && ema9 < ema21 && ema21 < ema21Before && close < vwap) {
            return -1;
        }
        return 0;
    }

    /** Candles of the latest IST trading day (VWAP anchor); falls back to the last 30 candles. */
    private List<Candle> sessionCandles(List<Candle> candles) {
        LocalDate day = candles.get(candles.size() - 1).time().atZone(IST).toLocalDate();
        Instant open = day.atTime(LocalTime.of(9, 15)).atZone(IST).toInstant();
        List<Candle> s = candles.stream().filter(c -> !c.time().isBefore(open)).toList();
        return s.size() >= 5 ? s : candles.subList(Math.max(0, candles.size() - 30), candles.size());
    }

    private record Breakout(double level, double height, Instant candleTime, int index) {
    }

    private Breakout findBreakout(List<Candle> c, int dir, double atr, int window) {
        int n = c.size();
        for (int b = n - 1; b > n - 1 - window; b--) {
            int from = b - p.getBreakoutLookback();
            if (from < 0) {
                break;
            }
            double level = dir > 0 ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            double far = -level; // opposite edge of the consolidation range
            double vol = 0;
            for (int i = from; i < b; i++) {
                level = dir > 0 ? Math.max(level, c.get(i).high()) : Math.min(level, c.get(i).low());
                far = dir > 0 ? Math.min(far, c.get(i).low()) : Math.max(far, c.get(i).high());
                vol += c.get(i).volume();
            }
            vol /= p.getBreakoutLookback();
            Candle k = c.get(b);
            double range = k.high() - k.low();
            double body = range == 0 ? 0 : dir * (k.close() - k.open()) / range;
            boolean closedBeyond = dir * (k.close() - level) > p.getBreakoutBufferAtr() * atr;
            boolean strong = body >= p.getMinBodyRatio();
            boolean volume = vol == 0 || k.volume() >= p.getVolumeMultiple() * vol; // vol == 0: feed has no index volume
            // breakout must still hold on the latest closed candle
            boolean holding = dir * (c.get(n - 1).close() - level) > 0;
            if (closedBeyond && strong && volume && holding) {
                return new Breakout(level, Math.abs(level - far), k.time(), b);
            }
        }
        return null;
    }

    private UnderlyingScan scanWait(Underlying u, double spot, String trend, double atr, double rsi,
                                    double level, String msg) {
        return new UnderlyingScan(u, u.displayName, spot, trend, atr, rsi, level, "WAIT", msg, 0, Map.of(), List.of());
    }

    // ----------------------------------------------------------- contract logic

    private Recommendation evaluate(OptionQuote q, Underlying u, int tf, Instant now, double spot, int dir,
                                    Breakout bo, double indexStop, double indexTarget, double indexExt, double indexAtr,
                                    int window, Map<String, Integer> rej) {
        boolean call = q.type() == OptionType.CE;

        // 1. freshness: last tick no older than N candles of the chosen timeframe
        long ageSec = Math.max(0, Duration.between(q.lastTickTime(), now).getSeconds());
        long maxAge = (long) p.getMaxStaleCandles() * tf * 60;
        if (ageSec > maxAge) {
            return reject(rej, "Stale tick (older than " + p.getMaxStaleCandles() + " candles)");
        }
        // 2. cheap / not a penny lottery
        double ask = q.ask();
        double bid = q.bid();
        if (bid <= 0 || ask <= 0) {
            return reject(rej, "No two-sided quote");
        }
        double mid = (bid + ask) / 2;
        if (mid < p.getMinPremium()) {
            return reject(rej, "Premium below " + p.getMinPremium() + " (lottery ticket)");
        }
        if (ask * q.lotSize() > p.getMaxCapitalPerLot()) {
            return reject(rej, "Capital per lot above " + (long) p.getMaxCapitalPerLot());
        }
        // 3. liquid
        if (!q.modeled() && q.volume() < p.getMinVolume()) {
            return reject(rej, "Volume below " + p.getMinVolume());
        }
        if (!q.modeled() && q.openInterest() >= 0 && q.openInterest() < p.getMinOpenInterest()) {
            return reject(rej, "Open interest below " + p.getMinOpenInterest());
        }
        double spreadPct = (ask - bid) / ask * 100;
        if (spreadPct > p.getMaxSpreadPct()) {
            return reject(rej, "Bid-ask spread above " + p.getMaxSpreadPct() + "%");
        }
        // 4. delta window (avoids deep OTM / deep ITM)
        double t = yearsTo(q.expiry(), now);
        double iv = BlackScholes.impliedVol(call, mid, spot, q.strike(), t, RATE);
        if (Double.isNaN(iv)) {
            return reject(rej, "Implied vol not solvable");
        }
        double delta = BlackScholes.delta(call, spot, q.strike(), t, RATE, iv);
        if (Math.abs(delta) < p.getMinDelta() || Math.abs(delta) > p.getMaxDelta()) {
            return reject(rej, "Delta outside " + p.getMinDelta() + "-" + p.getMaxDelta());
        }

        // 5. premium breakout confirmed + not chased
        List<Candle> pc = CandleAggregator.aggregate(market.optionCandles(q), tf, now);
        PremiumBreakout pb = premiumBreakout(pc, window);
        if (pb == null) {
            return reject(rej, "Premium not breaking out");
        }
        double premAtr = Indicators.atr(pc, ATR_PERIOD);
        if (premAtr <= 0 || (ask - pb.level) / premAtr > p.getMaxPremiumExtensionAtr()) {
            return reject(rej, "Premium already extended (chasing)");
        }

        // 6. risk / reward from index stop & target, repriced with Black-Scholes
        double tAhead = Math.max(t - Duration.ofMinutes((long) tf * 3).getSeconds() / (365.0 * 86_400), 1e-6);
        double now0 = BlackScholes.price(call, spot, q.strike(), tAhead, RATE, iv);
        double atStop = BlackScholes.price(call, indexStop, q.strike(), tAhead, RATE, iv);
        double atTarget = BlackScholes.price(call, indexTarget, q.strike(), tAhead, RATE, iv);
        double entry = roundTick(ask);
        double sl = entry + (atStop - now0);
        double slPct = (entry - sl) / entry;
        if (slPct < p.getMinSlPct()) {
            sl = entry * (1 - p.getMinSlPct());
        } else if (slPct > p.getMaxSlPct()) {
            return reject(rej, "Stop-loss wider than " + (int) (p.getMaxSlPct() * 100) + "% of premium");
        }
        sl = Math.floor(sl / TICK) * TICK;
        double target = roundTick(entry + (atTarget - now0));
        double risk = entry - sl;
        double reward = target - entry;
        if (risk <= 0 || reward <= 0 || reward / risk < p.getMinRewardRisk()) {
            return reject(rej, "Reward:risk below " + p.getMinRewardRisk());
        }
        double rr = reward / risk;
        double maxBuy = Math.floor((target + p.getMinRewardRisk() * sl) / (1 + p.getMinRewardRisk()) / TICK) * TICK;

        // score: reward:risk, tight spread, depth, early entry
        double earlyEntry = 1 - Math.max(0, indexExt) / p.getMaxExtensionAtr();
        double score = q.modeled()
                ? 55 * Math.min(rr / 3, 1) + 45 * earlyEntry // no real spread / depth to score
                : 40 * Math.min(rr / 3, 1)
                + 25 * (1 - spreadPct / p.getMaxSpreadPct())
                + 20 * (q.openInterest() < 0 ? 0.5 : Math.min(q.openInterest() / (3.0 * p.getMinOpenInterest()), 1))
                + 15 * earlyEntry;

        Recommendation r = new Recommendation();
        r.setSignalKey(q.symbol() + "|" + tf + "|" + bo.candleTime.getEpochSecond());
        r.setUnderlying(u);
        r.setSymbol(q.symbol());
        r.setOptionType(q.type());
        r.setStrike(q.strike());
        r.setExpiry(q.expiry());
        r.setLotSize(q.lotSize());
        r.setTimeframeMinutes(tf);
        r.setGeneratedAt(now);
        r.setValidUntil(nextCandleClose(now, tf));
        r.setSpot(round2(spot));
        r.setBreakoutLevel(round2(bo.level));
        r.setIndexStop(round2(indexStop));
        r.setIndexTarget(round2(indexTarget));
        r.setLtp(q.ltp());
        r.setBid(bid);
        r.setAsk(ask);
        r.setSpreadPct(round2(spreadPct));
        r.setEntryPrice(entry);
        r.setMaxBuyPrice(round2(maxBuy));
        r.setStopLoss(round2(sl));
        r.setTarget(target);
        r.setRewardRisk(round2(rr));
        r.setRiskPerLot(round2(risk * q.lotSize()));
        r.setRewardPerLot(round2(reward * q.lotSize()));
        r.setCapitalPerLot(round2(entry * q.lotSize()));
        r.setDelta(round2(delta));
        r.setIv(round2(iv * 100));
        r.setVolume(q.volume());
        r.setOpenInterest(q.openInterest());
        r.setLastTickTime(q.lastTickTime());
        r.setTickAgeSeconds(ageSec);
        r.setModeled(q.modeled());
        r.setScore(round2(score));
        r.setChecks(String.join("\n",
                "Index trend " + (dir > 0 ? "bullish" : "bearish") + " (EMA9/EMA21/VWAP aligned)",
                String.format("Index breakout of %.2f confirmed on a closed candle (body + volume)", bo.level),
                String.format("Not chasing: index %.2f ATR from level, premium %.2f ATR from its breakout",
                        indexExt, (ask - pb.level) / premAtr),
                (q.modeled() ? "Last index tick " : "Last tick ") + ageSec + "s old (limit " + maxAge + "s = "
                        + p.getMaxStaleCandles() + " candles of " + tf + "m)",
                q.modeled()
                        ? "Premium is MODELED (Black-Scholes on live index + India VIX): liquidity, spread and OI could not be verified"
                        : String.format("Liquid: vol %,d, OI %s, spread %.2f%%", q.volume(),
                        q.openInterest() < 0 ? "n/a" : String.format("%,d", q.openInterest()), spreadPct),
                String.format("Cheap: premium %.2f, %,.0f per lot, delta %.2f", mid, entry * q.lotSize(), delta),
                "Premium breakout above " + String.format("%.2f", pb.level)));
        return r;
    }

    private record PremiumBreakout(double level) {
    }

    private PremiumBreakout premiumBreakout(List<Candle> pc, int window) {
        int n = pc.size();
        int lb = p.getPremiumLookback();
        if (n < lb + window + 1) {
            return null;
        }
        for (int b = n - 1; b > n - 1 - window; b--) {
            double level = Double.NEGATIVE_INFINITY;
            for (int i = b - lb; i < b; i++) {
                level = Math.max(level, pc.get(i).high());
            }
            if (pc.get(b).close() > level && pc.get(n - 1).close() >= level) {
                return new PremiumBreakout(level);
            }
        }
        return null;
    }

    private Recommendation reject(Map<String, Integer> rej, String reason) {
        rej.merge(reason, 1, Integer::sum);
        return null;
    }

    private static Instant nextCandleClose(Instant now, int tf) {
        long step = tf * 60L;
        return Instant.ofEpochSecond((now.getEpochSecond() / step + 1) * step);
    }

    private static double yearsTo(LocalDate expiry, Instant at) {
        Instant exp = expiry.atTime(15, 30).atZone(IST).toInstant();
        return Math.max(60, exp.getEpochSecond() - at.getEpochSecond()) / (365.0 * 86_400);
    }

    private static double roundTick(double v) {
        return Math.round(v / TICK) * TICK;
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
