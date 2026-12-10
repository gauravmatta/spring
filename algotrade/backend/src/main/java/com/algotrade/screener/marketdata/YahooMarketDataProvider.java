package com.algotrade.screener.marketdata;

import com.algotrade.screener.analysis.BlackScholes;
import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.model.Candle;
import com.algotrade.screener.model.OptionQuote;
import com.algotrade.screener.model.OptionType;
import com.algotrade.screener.model.Underlying;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Live index data from Yahoo Finance (public chart endpoint - Yahoo has no official Java SDK).
 *
 * <p>Yahoo provides index candles (^NSEI, ^NSEBANK, ^BSESN) and India VIX, but <b>no NSE/BSE option
 * quotes</b>. Option premiums are therefore <b>modeled</b>: Black-Scholes on the live index level
 * with implied volatility taken from India VIX. Bid/ask, volume and open interest do not exist in
 * this feed, so those checks cannot be applied and every quote is flagged {@code modeled}.
 * Yahoo index volume is always 0 as well.
 */
@Component
@ConditionalOnProperty(name = "screener.market-data", havingValue = "yahoo", matchIfMissing = true)
public class YahooMarketDataProvider implements MarketDataProvider {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    static final String VIX = "^INDIAVIX";
    private static final double RATE = 0.065;
    private static final double YEAR_SECONDS = 365.0 * 86_400;
    private static final String URL =
            "https://query1.finance.yahoo.com/v8/finance/chart/%s?interval=1m&range=5d";

    private final ScreenerProperties props;
    private final Clock clock;
    private final Function<String, String> fetcher;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, Cached> cache = new HashMap<>();

    @Autowired
    public YahooMarketDataProvider(ScreenerProperties props, Clock clock) {
        this(props, clock, new HttpFetcher());
    }

    /** Test seam: supply raw Yahoo chart JSON per symbol. */
    public YahooMarketDataProvider(ScreenerProperties props, Clock clock, Function<String, String> fetcher) {
        this.props = props;
        this.clock = clock;
        this.fetcher = fetcher;
    }

    static String symbol(Underlying u) {
        return switch (u) {
            case NIFTY -> "^NSEI";
            case BANKNIFTY -> "^NSEBANK";
            case SENSEX -> "^BSESN";
        };
    }

    // ------------------------------------------------------------ interface

    @Override
    public boolean isMarketOpen(Instant now) {
        return MarketHours.isOpen(now);
    }

    @Override
    public List<Candle> indexCandles(Underlying u) {
        return series(symbol(u)).candles();
    }

    @Override
    public double spot(Underlying u) {
        return series(symbol(u)).price();
    }

    @Override
    public LocalDate nearestExpiry(Underlying u) {
        return ExpiryCalendar.nearest(u, ZonedDateTime.now(clock.withZone(IST)));
    }

    @Override
    public List<OptionQuote> optionChain(Underlying u, LocalDate expiry) {
        Series idx = series(symbol(u));
        double iv = impliedVol(u);
        Instant now = clock.instant();
        double t = yearsTo(expiry, now);
        int atm = (int) (Math.round(idx.price() / u.strikeStep) * u.strikeStep);
        List<OptionQuote> out = new ArrayList<>();
        for (int i = -props.getStrikesEachSide(); i <= props.getStrikesEachSide(); i++) {
            int strike = atm + i * u.strikeStep;
            for (OptionType type : OptionType.values()) {
                double px = tick(BlackScholes.price(type == OptionType.CE, idx.price(), strike, t, RATE, iv));
                if (px < 0.05) {
                    continue;
                }
                // modeled: no spread, volume or OI exist; "last tick" is the index's last trade time
                out.add(new OptionQuote(u, type, strike, expiry, u.name() + expiry + strike + type,
                        u.lotSize, px, px, px, 0, 0, idx.lastTick(), true));
            }
        }
        return out;
    }

    @Override
    public List<Candle> optionCandles(OptionQuote q) {
        boolean call = q.type() == OptionType.CE;
        double iv = impliedVol(q.underlying());
        List<Candle> out = new ArrayList<>();
        for (Candle c : series(symbol(q.underlying())).candles()) {
            double t = yearsTo(q.expiry(), c.time().plusSeconds(60));
            double o = price(call, c.open(), q, t, iv);
            double cl = price(call, c.close(), q, t, iv);
            double hi = price(call, call ? c.high() : c.low(), q, t, iv);
            double lo = price(call, call ? c.low() : c.high(), q, t, iv);
            out.add(new Candle(c.time(), o, Math.max(hi, Math.max(o, cl)), Math.min(lo, Math.min(o, cl)), cl, 0));
        }
        return out;
    }

    // -------------------------------------------------------------- helpers

    private double impliedVol(Underlying u) {
        double vix = series(VIX).price() / 100.0;
        if (!(vix > 0.03 && vix < 1.5)) {
            throw new IllegalStateException("India VIX value " + vix + " looks invalid");
        }
        return u == Underlying.BANKNIFTY ? vix * props.getBankNiftyIvMultiplier() : vix;
    }

    private static double price(boolean call, double spot, OptionQuote q, double t, double iv) {
        return tick(Math.max(0.05, BlackScholes.price(call, spot, q.strike(), t, RATE, iv)));
    }

    private static double yearsTo(LocalDate expiry, Instant at) {
        Instant exp = expiry.atTime(15, 30).atZone(IST).toInstant();
        return Math.max(60, exp.getEpochSecond() - at.getEpochSecond()) / YEAR_SECONDS;
    }

    private static double tick(double price) {
        return Math.round(price / 0.05) * 0.05;
    }

    record Series(List<Candle> candles, double price, Instant lastTick) {
    }

    private record Cached(Instant fetchedAt, Series series) {
    }

    private synchronized Series series(String symbol) {
        Instant now = clock.instant();
        Cached c = cache.get(symbol);
        if (c != null && Duration.between(c.fetchedAt, now).getSeconds() < props.getYahooCacheSeconds()) {
            return c.series;
        }
        Series s = parse(symbol, fetcher.apply(symbol), now);
        cache.put(symbol, new Cached(now, s));
        return s;
    }

    /** Parses a Yahoo chart response; drops null rows and the still-forming minute. */
    Series parse(String symbol, String json, Instant now) {
        try {
            JsonNode root = mapper.readTree(json).path("chart");
            JsonNode err = root.path("error");
            if (!err.isMissingNode() && !err.isNull()) {
                throw new IllegalStateException("Yahoo error for " + symbol + ": " + err.path("description").asText());
            }
            JsonNode res = root.path("result").path(0);
            JsonNode ts = res.path("timestamp");
            JsonNode q = res.path("indicators").path("quote").path(0);
            if (!ts.isArray() || ts.isEmpty()) {
                throw new IllegalStateException("Yahoo returned no candles for " + symbol);
            }
            List<Candle> candles = new ArrayList<>();
            for (int i = 0; i < ts.size(); i++) {
                JsonNode o = q.path("open").path(i);
                JsonNode h = q.path("high").path(i);
                JsonNode l = q.path("low").path(i);
                JsonNode cl = q.path("close").path(i);
                if (o.isNull() || h.isNull() || l.isNull() || cl.isNull() || o.isMissingNode() || cl.isMissingNode()) {
                    continue;
                }
                Instant start = Instant.ofEpochSecond(ts.get(i).asLong());
                if (start.plusSeconds(60).isAfter(now)) {
                    continue; // still forming
                }
                candles.add(new Candle(start, o.asDouble(), h.asDouble(), l.asDouble(), cl.asDouble(),
                        Math.max(0, q.path("volume").path(i).asLong(0))));
            }
            JsonNode meta = res.path("meta");
            double price = meta.path("regularMarketPrice").asDouble(0);
            if (price <= 0 && !candles.isEmpty()) {
                price = candles.get(candles.size() - 1).close();
            }
            if (price <= 0) {
                throw new IllegalStateException("Yahoo returned no price for " + symbol);
            }
            Instant lastTick = meta.has("regularMarketTime")
                    ? Instant.ofEpochSecond(meta.path("regularMarketTime").asLong())
                    : (candles.isEmpty() ? now : candles.get(candles.size() - 1).time().plusSeconds(60));
            return new Series(candles, price, lastTick);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot parse Yahoo response for " + symbol, e);
        }
    }

    /** Plain HTTP fetch; Yahoo rejects requests without a browser-like User-Agent. */
    static final class HttpFetcher implements Function<String, String> {
        private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        @Override
        public String apply(String symbol) {
            String enc = symbol.replace("^", "%5E");
            HttpRequest req = HttpRequest.newBuilder(URI.create(URL.formatted(enc)))
                    .header("User-Agent", "Mozilla/5.0")
                    .timeout(Duration.ofSeconds(8)).GET().build();
            try {
                HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() != 200) {
                    throw new IllegalStateException("Yahoo HTTP " + r.statusCode() + " for " + symbol);
                }
                return r.body();
            } catch (IOException e) {
                throw new IllegalStateException("Yahoo unreachable: " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted fetching " + symbol, e);
            }
        }
    }
}
