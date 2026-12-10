package com.algotrade.screener.marketdata.flattrade;

import com.algotrade.screener.config.FlattradeProperties;
import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.marketdata.MarketDataProvider;
import com.algotrade.screener.marketdata.MarketHours;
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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Real exchange data through the Flattrade Pi API: index 1-minute candles ({@code TPSeries}), index and
 * option quotes with best bid/ask, volume and last trade time ({@code GetQuotes}), option 1-minute
 * candles ({@code TPSeries}), and contracts/expiries/lot sizes from the public scrip master.
 *
 * <p>Needs a daily login (see {@link FlattradeSession}); without a session every scan reports
 * "market data unavailable". Open interest is taken from the quote's {@code oi} field when the API
 * returns it, otherwise it is reported as -1 (unknown) and the OI filter is skipped for that contract.
 */
@Component
@ConditionalOnProperty(name = "screener.market-data", havingValue = "flattrade")
public class FlattradeMarketDataProvider implements MarketDataProvider {

    static final ZoneId IST = MarketHours.IST;
    private static final DateTimeFormatter TP_TIME = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");
    private static final String[] DATE_FORMATS = {"dd-MM-yy", "dd-MM-yyyy", "dd-MMM-yyyy", "dd-MMM-yy"};

    /** Exchange and accepted GetIndexList names (lower-case) for an index. */
    private record IndexRef(String exch, String name, List<String> aliases) {
    }

    private static IndexRef indexRef(Underlying u) {
        return switch (u) {
            case NIFTY -> new IndexRef("NSE", "Nifty 50", List.of("nifty 50"));
            case BANKNIFTY -> new IndexRef("NSE", "Nifty Bank", List.of("nifty bank"));
            case SENSEX -> new IndexRef("BSE", "SENSEX", List.of("sensex", "bse sensex", "s&p bse sensex", "s&p bse-sensex"));
        };
    }

    private record Cached<T>(Instant at, T value) {
    }

    private final FlattradeApi api;
    private final FlattradeProperties fp;
    private final ScreenerProperties props;
    private final Clock clock;
    private final Function<String, String> csvFetcher;
    private final ObjectMapper mapper = new ObjectMapper();

    private final Map<Underlying, String> indexTokens = new HashMap<>();
    private final Map<String, Cached<List<Candle>>> candleCache = new HashMap<>();
    private final Map<String, Cached<Quote>> quoteCache = new HashMap<>();
    private ScripMaster scrips;
    private LocalDate scripsLoadedOn;

    @Autowired
    public FlattradeMarketDataProvider(FlattradeApi api, FlattradeProperties fp, ScreenerProperties props, Clock clock) {
        this(api, fp, props, clock, new CsvFetcher(fp.getScripMasterBase()));
    }

    public FlattradeMarketDataProvider(FlattradeApi api, FlattradeProperties fp, ScreenerProperties props,
                                       Clock clock, Function<String, String> csvFetcher) {
        this.api = api;
        this.fp = fp;
        this.props = props;
        this.clock = clock;
        this.csvFetcher = csvFetcher;
    }

    // ------------------------------------------------------------ interface

    @Override
    public boolean isMarketOpen(Instant now) {
        return MarketHours.isOpen(now);
    }

    @Override
    public List<Candle> indexCandles(Underlying u) {
        IndexRef ref = indexRef(u);
        return candles(ref.exch(), indexToken(u), fp.getHistoryDays());
    }

    @Override
    public double spot(Underlying u) {
        IndexRef ref = indexRef(u);
        Quote q = quote(ref.exch(), indexToken(u));
        if (q.lp <= 0) {
            throw new IllegalStateException("Flattrade returned no price for " + ref.name());
        }
        return q.lp;
    }

    @Override
    public LocalDate nearestExpiry(Underlying u) {
        return scrips().nearestExpiry(u.name(), ZonedDateTime.now(clock.withZone(IST)));
    }

    @Override
    public List<OptionQuote> optionChain(Underlying u, LocalDate expiry) {
        List<OptionQuote> out = new ArrayList<>(optionChain(u, expiry, OptionType.CE));
        out.addAll(optionChain(u, expiry, OptionType.PE));
        return out;
    }

    @Override
    public List<OptionQuote> optionChain(Underlying u, LocalDate expiry, OptionType side) {
        double spot = spot(u);
        List<ScripMaster.Contract> strikes = scrips().strikes(u.name(), expiry, side);
        if (strikes.isEmpty()) {
            throw new IllegalStateException("No " + u + " " + side + " contracts for " + expiry + " in the scrip master");
        }
        int atm = 0;
        for (int i = 1; i < strikes.size(); i++) {
            if (Math.abs(strikes.get(i).strike() - spot) < Math.abs(strikes.get(atm).strike() - spot)) {
                atm = i;
            }
        }
        int from = Math.max(0, atm - fp.getStrikesEachSide());
        int to = Math.min(strikes.size() - 1, atm + fp.getStrikesEachSide());
        List<OptionQuote> out = new ArrayList<>();
        for (ScripMaster.Contract k : strikes.subList(from, to + 1)) {
            Quote q = quote(k.exch(), k.token());
            if (q.lp <= 0) {
                continue; // never traded today
            }
            out.add(new OptionQuote(u, side, k.strike(), expiry, k.tradingSymbol(), k.lotSize(),
                    q.lp, q.bid, q.ask, q.volume, q.openInterest, q.lastTrade(clock.instant()), false));
        }
        return out;
    }

    @Override
    public List<Candle> optionCandles(OptionQuote quote) {
        ScripMaster.Contract k = scrips().bySymbol(quote.symbol());
        if (k == null) {
            throw new IllegalStateException("Unknown contract " + quote.symbol());
        }
        return candles(k.exch(), k.token(), 2);
    }

    // -------------------------------------------------------------- helpers

    /** Resolves the index token by name via GetIndexList (cached for the life of the process). */
    private synchronized String indexToken(Underlying u) {
        String t = indexTokens.get(u);
        if (t != null) {
            return t;
        }
        String override = fp.getIndexTokens().get(u.name());
        if (override != null && !override.isBlank()) {
            indexTokens.put(u, override.trim());
            return override.trim();
        }
        IndexRef ref = indexRef(u);
        JsonNode n = json(api.post("GetIndexList", Map.of("exch", ref.exch())), "GetIndexList");
        List<String> seen = new ArrayList<>();
        for (JsonNode v : n.path("values")) {
            String name = v.path("idxname").asText("").trim();
            seen.add(name);
            if (ref.aliases().contains(name.toLowerCase(java.util.Locale.ROOT))) {
                String token = v.path("token").asText();
                indexTokens.put(u, token);
                return token;
            }
        }
        throw new IllegalStateException("Index '" + ref.name() + "' not found in Flattrade GetIndexList for " + ref.exch()
                + " (available: " + seen + "). Set flattrade.index-tokens." + u.name() + " to its token.");
    }

    private synchronized ScripMaster scrips() {
        LocalDate today = LocalDate.now(clock.withZone(IST));
        if (scrips == null || !today.equals(scripsLoadedOn)) {
            ScripMaster m = new ScripMaster();
            m.addCsv(csvFetcher.apply("Nfo_Index_Derivatives.csv"));
            m.addCsv(csvFetcher.apply("Bfo_Index_Derivatives.csv"));
            if (m.isEmpty()) {
                throw new IllegalStateException("Flattrade scrip master contained no index options");
            }
            scrips = m;
            scripsLoadedOn = today;
        }
        return scrips;
    }

    private synchronized List<Candle> candles(String exch, String token, int days) {
        Instant now = clock.instant();
        String key = exch + ":" + token;
        Cached<List<Candle>> c = candleCache.get(key);
        if (c != null && Duration.between(c.at, now).getSeconds() < fp.getCandleCacheSeconds()) {
            return c.value;
        }
        String body = api.post("TPSeries", Map.of(
                "exch", exch, "token", token,
                "st", String.valueOf(now.minus(Duration.ofDays(days)).getEpochSecond()),
                "et", String.valueOf(now.getEpochSecond()),
                "intrv", "1"));
        List<Candle> parsed = parseCandles(body, now);
        candleCache.put(key, new Cached<>(now, parsed));
        return parsed;
    }

    /** Parses a TPSeries response: array (newest first) of interval rows; drops the forming minute. */
    List<Candle> parseCandles(String body, Instant now) {
        JsonNode n = json(body, "TPSeries");
        if (!n.isArray()) {
            throw new IllegalStateException("Flattrade TPSeries: unexpected response");
        }
        List<Candle> out = new ArrayList<>();
        for (JsonNode r : n) {
            if (!"Ok".equals(r.path("stat").asText())) {
                continue;
            }
            Instant start = LocalDateTime.parse(r.path("time").asText(), TP_TIME).atZone(IST).toInstant();
            if (start.plusSeconds(60).isAfter(now)) {
                continue;
            }
            double o = num(r, "into");
            double h = num(r, "inth");
            double l = num(r, "intl");
            double c = num(r, "intc");
            if (c <= 0 || h <= 0 || l <= 0) {
                continue; // empty interval
            }
            out.add(new Candle(start, o, h, l, c, (long) num(r, "intv")));
        }
        out.sort(Comparator.comparing(Candle::time));
        return out;
    }

    private record Quote(double lp, double bid, double ask, long volume, long openInterest,
                         LocalDate lastTradeDate, LocalTime lastTradeTime) {
        Instant lastTrade(Instant now) {
            ZonedDateTime n = now.atZone(IST);
            if (lastTradeTime == null) {
                return now.minus(Duration.ofDays(1));
            }
            LocalDate d = lastTradeDate != null ? lastTradeDate : n.toLocalDate();
            ZonedDateTime t = d.atTime(lastTradeTime).atZone(IST);
            if (lastTradeDate == null && t.isAfter(n)) {
                t = t.minusDays(1); // time-of-day only, and it is in the future -> it was yesterday
            }
            return t.toInstant();
        }
    }

    private synchronized Quote quote(String exch, String token) {
        Instant now = clock.instant();
        String key = exch + ":" + token;
        Cached<Quote> c = quoteCache.get(key);
        if (c != null && Duration.between(c.at, now).getSeconds() < fp.getQuoteCacheSeconds()) {
            return c.value;
        }
        Quote q = parseQuote(api.post("GetQuotes", Map.of("exch", exch, "token", token)));
        quoteCache.put(key, new Cached<>(now, q));
        return q;
    }

    Quote parseQuote(String body) {
        JsonNode n = json(body, "GetQuotes");
        LocalTime ltt = null;
        String t = n.path("ltt").asText("");
        if (!t.isEmpty()) {
            try {
                ltt = LocalTime.parse(t);
            } catch (DateTimeParseException ignored) {
                // leave null -> treated as stale
            }
        }
        LocalDate ltd = null;
        String d = n.path("ltd").asText("");
        for (String f : DATE_FORMATS) {
            if (d.isEmpty() || ltd != null) {
                break;
            }
            try {
                ltd = LocalDate.parse(d, new java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive()
                        .appendPattern(f).toFormatter(java.util.Locale.ENGLISH));
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }
        long oi = n.has("oi") && !n.path("oi").asText("").isEmpty() ? (long) num(n, "oi") : -1;
        return new Quote(num(n, "lp"), num(n, "bp1"), num(n, "sp1"), (long) num(n, "v"), oi, ltd, ltt);
    }

    private JsonNode json(String body, String endpoint) {
        try {
            JsonNode n = mapper.readTree(body);
            if (n.isObject() && "Not_Ok".equals(n.path("stat").asText())) {
                throw new IllegalStateException("Flattrade " + endpoint + ": " + n.path("emsg").asText("request failed"));
            }
            return n;
        } catch (IOException e) {
            throw new IllegalStateException("Flattrade " + endpoint + ": cannot parse response", e);
        }
    }

    private static double num(JsonNode n, String field) {
        String s = n.path(field).asText("");
        if (s.isEmpty()) {
            return 0;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Downloads a scrip master CSV from the public bucket. */
    static final class CsvFetcher implements Function<String, String> {
        private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        private final String base;

        CsvFetcher(String base) {
            this.base = base;
        }

        @Override
        public String apply(String file) {
            try {
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(base + "/" + file))
                        .timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() != 200) {
                    throw new IllegalStateException("Scrip master " + file + " HTTP " + r.statusCode());
                }
                return r.body();
            } catch (IOException e) {
                throw new IllegalStateException("Cannot download scrip master " + file + ": " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted downloading " + file, e);
            }
        }
    }
}
