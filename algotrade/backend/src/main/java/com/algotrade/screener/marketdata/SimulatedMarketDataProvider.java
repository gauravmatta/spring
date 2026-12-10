package com.algotrade.screener.marketdata;

import com.algotrade.screener.analysis.BlackScholes;
import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.model.Candle;
import com.algotrade.screener.model.OptionQuote;
import com.algotrade.screener.model.OptionType;
import com.algotrade.screener.model.Underlying;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Synthetic market. Index prices follow a regime-switching random walk (trend up / trend down /
 * consolidation) and option premiums are Black-Scholes values off that path, with realistic
 * bid/ask spreads, volume, open interest and tick ages. It exists so the portal runs end-to-end
 * without a broker account. It is NOT real market data - never trade on its output.
 */
@Component
@ConditionalOnProperty(name = "screener.market-data", havingValue = "simulated", matchIfMissing = false)
public class SimulatedMarketDataProvider implements MarketDataProvider {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final double RATE = 0.065;
    private static final double YEAR_SECONDS = 365.0 * 86_400;

    private final ScreenerProperties props;
    private final Clock clock;
    private final Map<Underlying, IndexState> states = new EnumMap<>(Underlying.class);

    public SimulatedMarketDataProvider(ScreenerProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    @Override
    public boolean isMarketOpen(Instant now) {
        return true; // simulator trades around the clock so the demo always has data
    }

    @Override
    public List<Candle> indexCandles(Underlying u) {
        return state(u).snapshot();
    }

    @Override
    public double spot(Underlying u) {
        List<Candle> c = state(u).snapshot();
        return c.get(c.size() - 1).close();
    }

    @Override
    public LocalDate nearestExpiry(Underlying u) {
        return ExpiryCalendar.nearest(u, ZonedDateTime.now(clock.withZone(IST)));
    }

    @Override
    public List<OptionQuote> optionChain(Underlying u, LocalDate expiry) {
        Instant now = clock.instant();
        double spot = spot(u);
        int atm = (int) (Math.round(spot / u.strikeStep) * u.strikeStep);
        int n = props.getStrikesEachSide();
        List<OptionQuote> out = new ArrayList<>();
        for (int i = -n; i <= n; i++) {
            int strike = atm + i * u.strikeStep;
            for (OptionType type : OptionType.values()) {
                out.add(quote(u, type, strike, expiry, spot, i, now));
            }
        }
        return out;
    }

    @Override
    public List<Candle> optionCandles(OptionQuote q) {
        boolean call = q.type() == OptionType.CE;
        List<Candle> idx = state(q.underlying()).snapshot();
        List<Candle> out = new ArrayList<>(idx.size());
        Random rnd = new Random(q.symbol().hashCode() * 31L + props.getSimulatorSeed());
        double liq = Math.exp(-0.3 * Math.abs(strikesFromAtm(q)));
        for (Candle c : idx) {
            Instant end = c.time().plusSeconds(60);
            double t = yearsTo(q.expiry(), end);
            double o = premium(call, c.open(), q, t);
            double cl = premium(call, c.close(), q, t);
            double hi = premium(call, call ? c.high() : c.low(), q, t);
            double lo = premium(call, call ? c.low() : c.high(), q, t);
            long vol = (long) (q.underlying().atmOpenInterest * 0.004 * liq * (0.5 + rnd.nextDouble()));
            out.add(new Candle(c.time(), o, Math.max(hi, Math.max(o, cl)), Math.min(lo, Math.min(o, cl)), cl, vol));
        }
        return out;
    }

    // ---------------------------------------------------------------- helpers

    private OptionQuote quote(Underlying u, OptionType type, int strike, LocalDate expiry,
                              double spot, int stepsFromAtm, Instant now) {
        boolean call = type == OptionType.CE;
        String symbol = u.name() + expiry + strike + type;
        double t = yearsTo(expiry, now);
        double ltp = tick(Math.max(0.05, BlackScholes.price(call, spot, strike, t, RATE, iv(u, strike, spot))));
        Random rnd = new Random(symbol.hashCode() * 131L + now.getEpochSecond() / 60 + props.getSimulatorSeed());
        double liq = Math.exp(-0.3 * Math.abs(stepsFromAtm));

        // spread widens for cheap / far-OTM contracts
        double spread = Math.max(0.05, ltp * (0.004 + 0.012 * Math.abs(stepsFromAtm) / 10.0) * (0.7 + 0.6 * rnd.nextDouble()));
        double bid = Math.max(0.05, tick(ltp - spread / 2));
        double ask = Math.max(bid + 0.05, tick(ltp + spread / 2));

        long volume = (long) (u.atmOpenInterest * 0.4 * liq * (0.7 + 0.6 * rnd.nextDouble()));
        long oi = (long) (u.atmOpenInterest * Math.exp(-0.2 * Math.abs(stepsFromAtm)) * (0.8 + 0.4 * rnd.nextDouble()));

        // last tick age: mostly a few seconds for liquid strikes, occasionally stale for far strikes
        double meanAge = 4 + 20 * Math.abs(stepsFromAtm);
        long ageSec = (long) (-Math.log(1 - rnd.nextDouble()) * meanAge);
        return new OptionQuote(u, type, strike, expiry, symbol, u.lotSize, ltp, bid, ask, volume, oi, now.minusSeconds(ageSec), false);
    }

    private double premium(boolean call, double spot, OptionQuote q, double t) {
        return tick(Math.max(0.05, BlackScholes.price(call, spot, q.strike(), t, RATE, iv(q.underlying(), q.strike(), spot))));
    }

    private int strikesFromAtm(OptionQuote q) {
        double spot = spot(q.underlying());
        return (int) Math.round((q.strike() - spot) / q.underlying().strikeStep);
    }

    /** Smile: base vol plus a little curvature away from the money. */
    private double iv(Underlying u, int strike, double spot) {
        double base = u == Underlying.BANKNIFTY ? 0.17 : 0.14;
        double m = Math.log(strike / spot);
        return base + 6 * m * m;
    }

    private static double yearsTo(LocalDate expiry, Instant at) {
        Instant expiryTime = expiry.atTime(15, 30).atZone(IST).toInstant();
        double secs = Math.max(60, expiryTime.getEpochSecond() - at.getEpochSecond());
        return secs / YEAR_SECONDS;
    }

    private static double tick(double price) {
        return Math.round(price / 0.05) * 0.05;
    }

    private synchronized IndexState state(Underlying u) {
        IndexState s = states.computeIfAbsent(u,
                k -> new IndexState(k, props.getSimulatorSeed() + k.ordinal() * 7919L));
        s.advanceTo(clock.instant(), props.getSimulatorHistoryMinutes());
        return s;
    }

    /** Regime-switching 1-minute index path. */
    private static final class IndexState {
        private final Underlying u;
        private final Random rnd;
        private final List<Candle> candles = new ArrayList<>();
        private double drift;
        private double vol;
        private int regimeLeft;

        IndexState(Underlying u, long seed) {
            this.u = u;
            this.rnd = new Random(seed);
        }

        synchronized List<Candle> snapshot() {
            return new ArrayList<>(candles);
        }

        synchronized void advanceTo(Instant now, int historyMinutes) {
            long lastDone = now.getEpochSecond() / 60 - 1;
            long next = candles.isEmpty()
                    ? lastDone - historyMinutes + 1
                    : candles.get(candles.size() - 1).time().getEpochSecond() / 60 + 1;
            if (lastDone - next > historyMinutes) {
                next = lastDone - historyMinutes + 1;
            }
            for (long m = next; m <= lastDone; m++) {
                candles.add(nextCandle(m));
            }
            while (candles.size() > historyMinutes + 120) {
                candles.remove(0);
            }
        }

        private Candle nextCandle(long minute) {
            if (regimeLeft-- <= 0) {
                regimeLeft = 25 + rnd.nextInt(60);
                double r = rnd.nextDouble();
                double base = 0.00008;
                if (r < 0.3) {
                    drift = base * (1 + rnd.nextDouble());
                    vol = 0.00035;
                } else if (r < 0.6) {
                    drift = -base * (1 + rnd.nextDouble());
                    vol = 0.00035;
                } else {
                    drift = 0;
                    vol = 0.00015;
                }
            }
            double open = candles.isEmpty() ? u.basePrice : candles.get(candles.size() - 1).close();
            double ret = drift + vol * rnd.nextGaussian();
            double close = open * (1 + ret);
            double high = Math.max(open, close) * (1 + Math.abs(rnd.nextGaussian()) * vol * 0.4);
            double low = Math.min(open, close) * (1 - Math.abs(rnd.nextGaussian()) * vol * 0.4);
            long volume = (long) (100_000 * (1 + 3 * Math.abs(ret) / 0.0004) * Math.exp(0.3 * rnd.nextGaussian()));
            return new Candle(Instant.ofEpochSecond(minute * 60), round2(open), round2(high), round2(low), round2(close), volume);
        }

        private static double round2(double v) {
            return Math.round(v * 100) / 100.0;
        }
    }
}
