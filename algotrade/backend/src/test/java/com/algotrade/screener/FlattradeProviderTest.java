package com.algotrade.screener;

import com.algotrade.screener.analysis.BlackScholes;
import com.algotrade.screener.config.FlattradeProperties;
import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.engine.SignalEngine;
import com.algotrade.screener.engine.UnderlyingScan;
import com.algotrade.screener.marketdata.flattrade.FlattradeApi;
import com.algotrade.screener.marketdata.flattrade.FlattradeMarketDataProvider;
import com.algotrade.screener.marketdata.flattrade.ScripMaster;
import com.algotrade.screener.model.OptionQuote;
import com.algotrade.screener.model.OptionType;
import com.algotrade.screener.model.Underlying;
import com.algotrade.screener.persistence.Recommendation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No broker session is available in tests, so a fake {@link FlattradeApi} answers in the exact response
 * shapes from https://pi.flattrade.in/docs (GetIndexList, TPSeries, GetQuotes). Index candles are the real
 * captured Yahoo sessions; option prices are Black-Scholes. The scrip master files are real Flattrade data.
 */
class FlattradeProviderTest {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    static final DateTimeFormatter TP = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");
    static final ObjectMapper M = new ObjectMapper();

    static String res(String path) {
        try (InputStream in = FlattradeProviderTest.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static final Function<String, String> CSV = f -> res("/flattrade/" + f);

    /** Answers like Flattrade would. */
    static class FakeApi implements FlattradeApi {
        final SignalEngineTest.MutableClock clock;
        final Map<String, String[]> indexSeries = new HashMap<>(); // token -> [time-ordered] (ts, o,h,l,c)
        final Map<String, List<double[]>> idx = new HashMap<>();
        final Map<String, String[]> optionByToken = new HashMap<>(); // token -> [exch, type, strike, expiry]
        final List<String> calls = new ArrayList<>();
        boolean sessionExpired;
        long optionAgeSeconds = 10;
        double spreadPct = 0.6;
        long optionVolume = 400_000;

        FakeApi(SignalEngineTest.MutableClock clock) {
            this.clock = clock;
            load("26000", "/yahoo/nsei.json");
            load("26009", "/yahoo/nsebank.json");
            load("1", "/yahoo/bsesn.json");
            for (String file : new String[]{"Nfo_Index_Derivatives.csv", "Bfo_Index_Derivatives.csv"}) {
                String[] lines = res("/flattrade/" + file).split("\n");
                for (int i = 1; i < lines.length; i++) {
                    String[] c = lines[i].split(",");
                    optionByToken.put(c[1], new String[]{c[0], c[8], c[7], c[6], c[3]});
                }
            }
        }

        private void load(String token, String yahooFile) {
            try {
                JsonNode r = M.readTree(res(yahooFile)).path("chart").path("result").path(0);
                JsonNode ts = r.path("timestamp");
                JsonNode q = r.path("indicators").path("quote").path(0);
                List<double[]> rows = new ArrayList<>();
                for (int i = 0; i < ts.size(); i++) {
                    rows.add(new double[]{ts.get(i).asLong(), q.path("open").get(i).asDouble(), q.path("high").get(i).asDouble(),
                            q.path("low").get(i).asDouble(), q.path("close").get(i).asDouble()});
                }
                idx.put(token, rows);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public String post(String endpoint, Map<String, Object> f) {
            calls.add(endpoint);
            if (sessionExpired) {
                throw new IllegalStateException("Flattrade session expired - log in again");
            }
            Instant now = clock.instant();
            try {
                switch (endpoint) {
                    case "GetIndexList": {
                        boolean bse = "BSE".equals(f.get("exch"));
                        return bse
                                ? "{\"stat\":\"Ok\",\"values\":[{\"idxname\":\"SENSEX\",\"token\":\"1\"}]}"
                                : "{\"stat\":\"Ok\",\"values\":[{\"idxname\":\"India VIX\",\"token\":\"26017\"},"
                                + "{\"idxname\":\"Nifty 50\",\"token\":\"26000\"},{\"idxname\":\"Nifty Bank\",\"token\":\"26009\"}]}";
                    }
                    case "TPSeries":
                        return tpSeries(String.valueOf(f.get("token")), now);
                    case "GetQuotes":
                        return quote(String.valueOf(f.get("token")), now);
                    default:
                        throw new IllegalStateException("unexpected endpoint " + endpoint);
                }
            } catch (RuntimeException e) {
                throw e;
            }
        }

        private double spotAt(String indexToken, Instant t) {
            double last = 0;
            for (double[] r : idx.get(indexToken)) {
                if (r[0] + 60 > t.getEpochSecond()) {
                    break;
                }
                last = r[4];
            }
            return last;
        }

        private String indexTokenOf(String underlying) {
            return switch (underlying) {
                case "NIFTY" -> "26000";
                case "BANKNIFTY" -> "26009";
                default -> "1";
            };
        }

        private double bs(String[] o, double spot, Instant at) {
            LocalDate expiry = LocalDate.parse(o[3], new java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd-MMM-yyyy").toFormatter(java.util.Locale.ENGLISH));
            double t = Math.max(60, expiry.atTime(15, 30).atZone(IST).toInstant().getEpochSecond() - at.getEpochSecond()) / (365.0 * 86400);
            return Math.round(Math.max(0.05, BlackScholes.price("CE".equals(o[1]), spot, Double.parseDouble(o[2]), t, 0.065, 0.14)) / 0.05) * 0.05;
        }

        private String tpSeries(String token, Instant now) {
            List<String> rows = new ArrayList<>();
            List<double[]> src = idx.get(token.equals("26000") || token.equals("26009") || token.equals("1") ? token : indexTokenOf(optionByToken.get(token)[4]));
            String[] opt = optionByToken.get(token);
            for (int i = src.size() - 1; i >= 0; i--) { // newest first, like Flattrade
                double[] r = src.get(i);
                if (r[0] > now.getEpochSecond()) {
                    continue;
                }
                Instant st = Instant.ofEpochSecond((long) r[0]);
                double o = r[1], h = r[2], l = r[3], c = r[4];
                if (opt != null) {
                    boolean call = "CE".equals(opt[1]);
                    Instant end = st.plusSeconds(60);
                    o = bs(opt, o, end);
                    c = bs(opt, c, end);
                    h = bs(opt, call ? r[2] : r[3], end);
                    l = bs(opt, call ? r[3] : r[2], end);
                    h = Math.max(h, Math.max(o, c));
                    l = Math.min(l, Math.min(o, c));
                }
                rows.add(String.format("{\"stat\":\"Ok\",\"time\":\"%s\",\"into\":\"%.2f\",\"inth\":\"%.2f\",\"intl\":\"%.2f\","
                                + "\"intc\":\"%.2f\",\"intv\":\"%d\",\"v\":\"1000\",\"oi\":\"0\"}",
                        st.atZone(IST).format(TP), o, h, l, c, opt != null ? 5000 : 0));
            }
            return "[" + String.join(",", rows) + "]";
        }

        private String quote(String token, Instant now) {
            ZonedDateTime n = now.atZone(IST);
            String[] opt = optionByToken.get(token);
            if (opt == null) {
                return String.format("{\"stat\":\"Ok\",\"token\":\"%s\",\"lp\":\"%.2f\",\"v\":\"0\",\"ltt\":\"%s\",\"bp1\":\"0.00\",\"sp1\":\"0.00\"}",
                        token, spotAt(token, now), n.toLocalTime().withNano(0));
            }
            double spot = spotAt(indexTokenOf(opt[4]), now);
            double lp = bs(opt, spot, now);
            double half = Math.max(0.05, lp * spreadPct / 200);
            ZonedDateTime ltt = n.minusSeconds(optionAgeSeconds);
            return String.format("{\"stat\":\"Ok\",\"token\":\"%s\",\"lp\":\"%.2f\",\"v\":\"%d\",\"ltt\":\"%s\",\"ltd\":\"%s\","
                            + "\"bp1\":\"%.2f\",\"sp1\":\"%.2f\"}", token, lp, optionVolume, ltt.toLocalTime().withNano(0),
                    ltt.format(DateTimeFormatter.ofPattern("dd-MM-yyyy")),
                    Math.floor((lp - half) / 0.05) * 0.05, Math.ceil((lp + half) / 0.05) * 0.05);
        }
    }

    private static FlattradeMarketDataProvider provider(FakeApi api, SignalEngineTest.MutableClock clock) {
        FlattradeProperties fp = new FlattradeProperties();
        fp.setQuoteCacheSeconds(0);
        fp.setCandleCacheSeconds(0);
        return new FlattradeMarketDataProvider(api, fp, new ScreenerProperties(), clock, CSV);
    }

    static final Instant LIVE = ZonedDateTime.of(2026, 12, 9, 11, 0, 30, 0, IST).toInstant();

    @Test
    void scripMasterGivesRealExpiriesAndLotSizes() {
        ScripMaster m = new ScripMaster();
        m.addCsv(CSV.apply("Nfo_Index_Derivatives.csv"));
        m.addCsv(CSV.apply("Bfo_Index_Derivatives.csv"));
        ZonedDateTime wed = ZonedDateTime.of(2026, 12, 9, 11, 0, 0, 0, IST);
        assertEquals(LocalDate.of(2026, 12, 15), m.nearestExpiry("NIFTY", wed));
        assertEquals(LocalDate.of(2026, 12, 29), m.nearestExpiry("BANKNIFTY", wed));
        assertEquals(LocalDate.of(2026, 12, 10), m.nearestExpiry("SENSEX", wed));
        // expiry day after 15:15 rolls to the next one
        assertEquals(LocalDate.of(2026, 12, 17), m.nearestExpiry("SENSEX", ZonedDateTime.of(2026, 12, 10, 15, 20, 0, 0, IST)));
        var ce = m.strikes("NIFTY", LocalDate.of(2026, 12, 15), OptionType.CE);
        assertFalse(ce.isEmpty());
        assertEquals(65, ce.get(0).lotSize());
        assertEquals("NFO", ce.get(0).exch());
        // Sensex lot size differs by expiry in the real master (20 for Dec 2026, 25 from Jan 2027) -> must be per contract
        assertEquals(20, m.strikes("SENSEX", LocalDate.of(2026, 12, 10), OptionType.PE).get(0).lotSize());
        assertThrows(IllegalStateException.class, () -> new ScripMaster().addCsv("a,b\n1,2"));
    }

    @Test
    void parsesIndexCandlesQuotesAndBuildsRealChain() {
        var clock = new SignalEngineTest.MutableClock(LIVE);
        var api = new FakeApi(clock);
        var p = provider(api, clock);

        var candles = p.indexCandles(Underlying.NIFTY);
        assertTrue(candles.size() > 1000);
        assertEquals(ZonedDateTime.of(2026, 12, 9, 10, 59, 0, 0, IST).toInstant(), candles.get(candles.size() - 1).time(),
                "oldest-first, forming minute dropped");
        assertTrue(p.spot(Underlying.NIFTY) > 20_000);

        LocalDate expiry = p.nearestExpiry(Underlying.NIFTY);
        assertEquals(LocalDate.of(2026, 12, 15), expiry);
        List<OptionQuote> chain = p.optionChain(Underlying.NIFTY, expiry, OptionType.CE);
        assertFalse(chain.isEmpty());
        assertTrue(chain.size() <= 13);
        OptionQuote q = chain.get(chain.size() / 2);
        assertFalse(q.modeled());
        assertEquals(65, q.lotSize());
        assertTrue(q.ask() > q.bid() && q.bid() > 0);
        assertEquals(400_000, q.volume());
        assertEquals(-1, q.openInterest(), "GetQuotes in the docs has no oi field -> unknown");
        assertEquals(10, java.time.Duration.between(q.lastTickTime(), LIVE).getSeconds(), "ltt + ltd -> tick age");
        assertTrue(api.calls.contains("GetIndexList"));
        assertNotNull(p.optionCandles(q));
    }

    @Test
    void indexTokenOverrideSkipsNameLookup() {
        var clock = new SignalEngineTest.MutableClock(LIVE);
        var api = new FakeApi(clock);
        FlattradeProperties fp = new FlattradeProperties();
        fp.getIndexTokens().put("SENSEX", "1");
        var p = new FlattradeMarketDataProvider(api, fp, new ScreenerProperties(), clock, CSV);
        assertTrue(p.spot(Underlying.SENSEX) > 50_000);
        assertFalse(api.calls.contains("GetIndexList"));
    }

    @Test
    void unknownIndexNameListsWhatWasAvailable() {
        var clock = new SignalEngineTest.MutableClock(LIVE);
        FakeApi api = new FakeApi(clock) {
            @Override
            public String post(String endpoint, Map<String, Object> f) {
                return endpoint.equals("GetIndexList") ? "{\"stat\":\"Ok\",\"values\":[{\"idxname\":\"Something Else\",\"token\":\"9\"}]}" : super.post(endpoint, f);
            }
        };
        var ex = assertThrows(IllegalStateException.class, () -> provider(api, clock).spot(Underlying.SENSEX));
        assertTrue(ex.getMessage().contains("Something Else") && ex.getMessage().contains("flattrade.index-tokens.SENSEX"));
    }

    @Test
    void expiredSessionDegradesToIdle() {
        var clock = new SignalEngineTest.MutableClock(LIVE);
        var api = new FakeApi(clock);
        api.sessionExpired = true;
        UnderlyingScan s = new SignalEngine(provider(api, clock), new ScreenerProperties()).scan(Underlying.NIFTY, 5, LIVE);
        assertEquals("IDLE", s.state());
        assertTrue(s.message().contains("log in"));
    }

    @Test
    void staleOptionTickIsRejectedUsingRealLastTradeTime() {
        var clock = new SignalEngineTest.MutableClock(LIVE);
        var api = new FakeApi(clock);
        api.optionAgeSeconds = 3_600; // an hour-old last trade: older than 2 x 5m candles
        var props = new ScreenerProperties();
        var engine = new SignalEngine(provider(api, clock), props);
        int stale = 0;
        for (Instant now = ZonedDateTime.of(2026, 12, 8, 10, 0, 20, 0, IST).toInstant();
             now.isBefore(ZonedDateTime.of(2026, 12, 9, 15, 20, 0, 0, IST).toInstant()); now = now.plusSeconds(300)) {
            if (!new com.algotrade.screener.marketdata.flattrade.FlattradeMarketDataProvider(api, new FlattradeProperties(), props, clock, CSV).isMarketOpen(now)) {
                continue;
            }
            clock.set(now);
            for (Underlying u : Underlying.values()) {
                UnderlyingScan s = engine.scan(u, 5, now);
                assertTrue(s.recommendations().isEmpty(), "stale ticks must never produce a recommendation");
                stale += s.rejections().getOrDefault("Stale tick (older than 2 candles)", 0);
            }
        }
        assertTrue(stale > 0, "expected at least one scan to reach the freshness check");
    }

    @Test
    void replayOverRealSessionsWithQuotedPrices() {
        var clock = new SignalEngineTest.MutableClock(LIVE);
        var api = new FakeApi(clock);
        var props = new ScreenerProperties();
        var provider = provider(api, clock);
        var engine = new SignalEngine(provider, props);
        int signals = 0;
        int scans = 0;
        int idle = 0;
        Map<String, Integer> why = new java.util.TreeMap<>();
        for (LocalDate day = LocalDate.of(2026, 12, 7); !day.isAfter(LocalDate.of(2026, 12, 9)); day = day.plusDays(1)) {
            for (ZonedDateTime t = day.atTime(9, 45).atZone(IST); t.toLocalTime().isBefore(LocalTime.of(15, 25)); t = t.plusMinutes(5)) {
                Instant now = t.toInstant().plusSeconds(20);
                clock.set(now);
                for (Underlying u : Underlying.values()) {
                    UnderlyingScan s = engine.scan(u, 5, now);
                    scans++;
                    s.rejections().forEach((k, v) -> why.merge("REJ " + k, v, Integer::sum));
                    why.merge("MSG " + s.state() + " " + s.message().replaceAll("[0-9.]+", "#"), 1, Integer::sum);
                    if (s.state().equals("IDLE")) {
                        idle++;
                    }
                    for (Recommendation r : s.recommendations()) {
                        signals++;
                        assertFalse(r.isModeled(), "Flattrade quotes are real, not modeled");
                        assertTrue(r.getAsk() > r.getBid());
                        assertTrue(r.getSpreadPct() <= props.getMaxSpreadPct());
                        assertTrue(r.getVolume() >= props.getMinVolume());
                        assertTrue(r.getTickAgeSeconds() <= 2 * 5 * 60);
                        assertTrue(r.getEntryPrice() >= r.getAsk() - 0.051 && r.getEntryPrice() <= r.getAsk() + 0.051);
                        assertTrue(r.getStopLoss() < r.getEntryPrice() && r.getTarget() > r.getEntryPrice());
                        assertTrue(r.getRewardRisk() >= props.getMinRewardRisk() - 0.01);
                        assertEquals(r.getUnderlying() == Underlying.SENSEX ? 20 : r.getUnderlying() == Underlying.NIFTY ? 65 : 30, r.getLotSize());
                        assertEquals("BULLISH".equals(s.trend()), r.getOptionType() == OptionType.CE);
                    }
                }
            }
        }
        why.forEach((k, v) -> System.out.println("WHY " + v + " " + k));
        System.out.println("FLATTRADE REPLAY scans=" + scans + " idle=" + idle + " signals=" + signals);
        assertTrue(idle < scans, "engine never got past 'no data'");
    }
}
