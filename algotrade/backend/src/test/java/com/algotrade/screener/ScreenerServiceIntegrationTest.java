package com.algotrade.screener;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Full stack against the local Postgres: scan -> persist -> de-duplicate -> history. */
@SpringBootTest(properties = "screener.market-data=simulated")
class ScreenerServiceIntegrationTest {

    @TestConfiguration
    static class Cfg {
        @Bean
        @Primary
        SignalEngineTest.MutableClock testClock() {
            return new SignalEngineTest.MutableClock(Instant.parse("2026-03-10T04:00:00Z"));
        }
    }

    @Autowired
    ScreenerService service;
    @Autowired
    RecommendationRepository repository;
    @Autowired
    SignalEngineTest.MutableClock clock;

    @Test
    void signalsArePersistedOnceAndAppearInHistory() {
        repository.deleteAll();
        Instant start = Instant.parse("2026-03-10T04:00:00Z");
        ScanResponse found = null;
        for (int step = 0; step < 600 && found == null; step++) {
            clock.set(start.plusSeconds(step * 150L + 17));
            ScanResponse r = service.scan(5);
            if (r.scans().stream().anyMatch(s -> !s.recommendations().isEmpty())) {
                found = r;
            }
        }
        assertTrue(found != null, "no signal produced in simulated session");
        long saved = repository.count();
        assertTrue(saved > 0);

        service.scan(5); // same candle -> same signal keys -> no duplicates
        assertEquals(saved, repository.count());
        assertEquals(Math.min(saved, 100), service.history().size());
    }
}
