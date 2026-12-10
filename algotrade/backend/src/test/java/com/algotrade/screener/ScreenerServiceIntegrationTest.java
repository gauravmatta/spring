package com.algotrade.screener;

import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.marketdata.YahooMarketDataProvider;
import com.algotrade.screener.persistence.RecommendationRepository;
import com.algotrade.screener.service.ScreenerService;
import com.algotrade.screener.service.ScreenerService.ScanResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Full stack against the local Postgres: scan -> persist -> de-duplicate -> history. */
@SpringBootTest(properties = "screener.yahoo-cache-seconds=0")
class ScreenerServiceIntegrationTest {

    @TestConfiguration
    static class Cfg {
        @Bean
        @Primary
        SignalEngineTest.MutableClock testClock() {
            return new SignalEngineTest.MutableClock(Instant.parse("2026-12-09T04:00:00Z"));
        }

        /** Replaces the live Yahoo fetch with the captured responses. */
        @Bean
        @Primary
        YahooMarketDataProvider fixtureProvider(ScreenerProperties props, SignalEngineTest.MutableClock clock) {
            return new YahooMarketDataProvider(props, clock, YahooProviderTest::fixture);
        }
    }

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    ScreenerService service;
    @Autowired
    RecommendationRepository repository;
    @Autowired
    SignalEngineTest.MutableClock clock;

    @Test
    void signalsArePersistedOnceAndAppearInHistory() {
        repository.deleteAll();
        ScanResponse found = null;
        for (LocalDate day = LocalDate.of(2026, 12, 7); !day.isAfter(LocalDate.of(2026, 12, 9)) && found == null; day = day.plusDays(1)) {
            for (ZonedDateTime t = day.atTime(9, 45).atZone(IST); t.toLocalTime().isBefore(LocalTime.of(15, 25)) && found == null;
                 t = t.plusMinutes(5)) {
                clock.set(t.toInstant().plusSeconds(20));
                ScanResponse r = service.scan(5);
                if (r.scans().stream().anyMatch(s -> !s.recommendations().isEmpty())) {
                    found = r;
                }
            }
        }
        assertTrue(found != null, "no signal produced in captured Yahoo sessions");
        long saved = repository.count();
        assertTrue(saved > 0);

        service.scan(5); // same candle -> same signal keys -> no duplicates
        assertEquals(saved, repository.count());
        assertEquals(Math.min(saved, 100), service.history().size());
    }
}
