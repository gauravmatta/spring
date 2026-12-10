package com.algotrade.screener;

import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.engine.SignalEngine;
import com.algotrade.screener.engine.UnderlyingScan;
import com.algotrade.screener.marketdata.ExpiryCalendar;
import com.algotrade.screener.marketdata.YahooMarketDataProvider;
import com.algotrade.screener.model.Candle;
import com.algotrade.screener.model.Underlying;
import com.algotrade.screener.persistence.Recommendation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Uses real Yahoo responses captured to src/test/resources/yahoo (5 sessions of 1-minute candles). */
class YahooProviderTest {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private static String load(String file) {
        try (InputStream in = YahooProviderTest.class.getResourceAsStream("/yahoo/" + file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static String fixture(String symbol) {
        return switch (symbol) {
            case "^NSEI" -> load("nsei.json");
            case "^NSEBANK" -> load("nsebank.json");
            case "^BSESN" -> load("bsesn.json");
            case "^INDIAVIX" -> load("indiavix.json");
            default -> throw new IllegalArgumentException(symbol);
        };
    }

    private static YahooMarketDataProvider provider(ScreenerProperties props, SignalEngineTest.MutableClock clock) {
        props.setYahooCacheSeconds(0);
        return new YahooMarketDataProvider(props, clock, YahooProviderTest::fixture);
    }

    @Test
    void parsesRealResponseAndDropsFormingMinute() {
        ScreenerProperties props = new ScreenerProperties();
        // 11:00:30 IST on the last captured session: the 11:00 candle is still forming
        Instant now = ZonedDateTime.of(2026, 12, 9, 11, 0, 30, 0, IST).toInstant();
        YahooMarketDataProvider p = provider(props, new SignalEngineTest.MutableClock(now));
        List<Candle> c = p.indexCandles(Underlying.NIFTY);
        Candle last = c.get(c.size() - 1);
        assertEquals(ZonedDateTime.of(2026, 12, 9, 10, 59, 0, 0, IST).toInstant(), last.time());
        assertTrue(c.size() > 1000, "expected several sessions of history");
        assertTrue(c.stream().allMatch(k -> k.high() >= k.low() && k.close() > 20_000));
        assertEquals(0, last.volume(), "Yahoo index volume is always 0");
    }

    @Test
    void optionChainIsModeledNotQuoted() {
        ScreenerProperties props = new ScreenerProperties();
        Instant now = ZonedDateTime.of(2026, 12, 9, 11, 0, 30, 0, IST).toInstant();
        YahooMarketDataProvider p = provider(props, new SignalEngineTest.MutableClock(now));
        var chain = p.optionChain(Underlying.NIFTY, p.nearestExpiry(Underlying.NIFTY));
        assertFalse(chain.isEmpty());
        assertTrue(chain.stream().allMatch(q -> q.modeled() && q.volume() == 0 && q.openInterest() == 0));
        // calls get cheaper and puts dearer as strike rises
        var calls = chain.stream().filter(q -> q.type().name().equals("CE")).toList();
        assertTrue(calls.get(0).ltp() > calls.get(calls.size() - 1).ltp());
    }

    @Test
    void malformedOrErrorResponsesFailLoudly() {
        ScreenerProperties props = new ScreenerProperties();
        props.setYahooCacheSeconds(0);
        var clock = new SignalEngineTest.MutableClock(Instant.parse("2026-12-09T06:00:00Z"));
        var err = new YahooMarketDataProvider(props, clock,
                s -> "{\"chart\":{\"result\":null,\"error\":{\"code\":\"Not Found\",\"description\":\"nope\"}}}");
        assertThrows(IllegalStateException.class, () -> err.indexCandles(Underlying.NIFTY));
        var junk = new YahooMarketDataProvider(props, clock, s -> "<html>rate limited</html>");
        assertThrows(IllegalStateException.class, () -> junk.indexCandles(Underlying.NIFTY));
    }

    @Test
    void engineDegradesToIdleWhenYahooFails() {
        ScreenerProperties props = new ScreenerProperties();
        props.setYahooCacheSeconds(0);
        Instant now = ZonedDateTime.of(2026, 12, 9, 11, 0, 30, 0, IST).toInstant();
        var p = new YahooMarketDataProvider(props, new SignalEngineTest.MutableClock(now), s -> {
            throw new IllegalStateException("Yahoo HTTP 429");
        });
        UnderlyingScan s = new SignalEngine(p, props).scan(Underlying.NIFTY, 5, now);
        assertEquals("IDLE", s.state());
        assertTrue(s.message().contains("429"));
    }

    @Test
    void marketClosedOutsideNseHours() {
        YahooMarketDataProvider p = provider(new ScreenerProperties(), new SignalEngineTest.MutableClock(Instant.now()));
        assertTrue(p.isMarketOpen(ZonedDateTime.of(2026, 12, 9, 10, 0, 0, 0, IST).toInstant()));
        assertFalse(p.isMarketOpen(ZonedDateTime.of(2026, 12, 9, 15, 30, 0, 0, IST).toInstant()));
        assertFalse(p.isMarketOpen(ZonedDateTime.of(2026, 12, 9, 9, 14, 0, 0, IST).toInstant()));
        assertFalse(p.isMarketOpen(ZonedDateTime.of(2026, 12, 12, 11, 0, 0, 0, IST).toInstant())); // Saturday
    }

    @Test
    void noNewEntriesInLastMinutesBeforeClose() {
        ScreenerProperties props = new ScreenerProperties();
        Instant now = ZonedDateTime.of(2026, 12, 9, 15, 20, 0, 0, IST).toInstant(); // 10 min to close
        var engine = new SignalEngine(provider(props, new SignalEngineTest.MutableClock(now)), props);
        UnderlyingScan s = engine.scan(Underlying.NIFTY, 5, now);
        assertEquals("IDLE", s.state());
        assertTrue(s.recommendations().isEmpty());
        assertTrue(s.message().contains("no new entries"));
    }

    @Test
    void expiryCalendar() {
        // Wed 2026-12-09 -> Nifty next Tuesday; Sensex next Thursday; Bank Nifty last Tuesday of Dec
        ZonedDateTime wed = ZonedDateTime.of(2026, 12, 9, 11, 0, 0, 0, IST);
        assertEquals(LocalDate.of(2026, 12, 15), ExpiryCalendar.nearest(Underlying.NIFTY, wed));
        assertEquals(LocalDate.of(2026, 12, 10), ExpiryCalendar.nearest(Underlying.SENSEX, wed));
        assertEquals(LocalDate.of(2026, 12, 29), ExpiryCalendar.nearest(Underlying.BANKNIFTY, wed));
        // expiry day after 15:15 rolls to the next series
        ZonedDateTime expiryEvening = ZonedDateTime.of(2026, 12, 15, 15, 20, 0, 0, IST);
        assertEquals(LocalDate.of(2026, 12, 22), ExpiryCalendar.nearest(Underlying.NIFTY, expiryEvening));
        // Bank Nifty after the last Tuesday of the month -> next month's last Tuesday
        assertEquals(LocalDate.of(2027, 1, 26), ExpiryCalendar.nearest(Underlying.BANKNIFTY,
                ZonedDateTime.of(2026, 12, 29, 16, 0, 0, 0, IST)));
    }

    /** Replays the engine minute by minute through the real captured sessions; every signal must obey the rules. */
    @Test
    void replayOverRealSessionsOnlyEmitsRuleCompliantSignals() {
        ScreenerProperties props = new ScreenerProperties();
        var clock = new SignalEngineTest.MutableClock(Instant.now());
        YahooMarketDataProvider provider = provider(props, clock);
        SignalEngine engine = new SignalEngine(provider, props);

        int signals = 0;
        int scans = 0;
        int idle = 0;
        // last 3 captured sessions (earlier days only serve as indicator warm-up)
        for (LocalDate day = LocalDate.of(2026, 12, 7); !day.isAfter(LocalDate.of(2026, 12, 9)); day = day.plusDays(1)) {
            for (ZonedDateTime t = day.atTime(9, 45).atZone(IST); t.toLocalTime().isBefore(java.time.LocalTime.of(15, 25));
                 t = t.plusMinutes(5)) {
                Instant now = t.toInstant().plusSeconds(20);
                clock.set(now);
                for (Underlying u : Underlying.values()) {
                    for (int tf : new int[]{5, 15}) {
                        UnderlyingScan s = engine.scan(u, tf, now);
                        scans++;
                        if (s.state().equals("IDLE")) {
                            idle++;
                        }
                        for (Recommendation r : s.recommendations()) {
                            signals++;
                            assertTrue(r.isModeled());
                            assertTrue(r.getStopLoss() < r.getEntryPrice());
                            assertTrue(r.getTarget() > r.getEntryPrice());
                            assertTrue(r.getRewardRisk() >= props.getMinRewardRisk() - 0.01);
                            assertTrue(r.getEntryPrice() >= props.getMinPremium() - 1);
                            assertTrue(r.getCapitalPerLot() <= props.getMaxCapitalPerLot() + 100);
                            assertTrue(r.getTickAgeSeconds() <= (long) props.getMaxStaleCandles() * tf * 60);
                            assertEquals("BULLISH".equals(s.trend()), r.getOptionType().name().equals("CE"));
                        }
                    }
                }
            }
        }
        System.out.println("YAHOO REPLAY scans=" + scans + " idle=" + idle + " signals=" + signals);
        assertTrue(scans > 0);
        assertTrue(idle < scans, "engine never got past 'no data' - provider/engine wiring is broken");
    }
}
