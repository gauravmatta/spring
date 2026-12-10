package com.algotrade.screener;

import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.engine.SignalEngine;
import com.algotrade.screener.engine.UnderlyingScan;
import com.algotrade.screener.marketdata.SimulatedMarketDataProvider;
import com.algotrade.screener.model.Underlying;
import com.algotrade.screener.persistence.Recommendation;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs the engine against the simulator over many minutes and asserts every emitted signal obeys the rules. */
class SignalEngineTest {

    @Test
    void everyEmittedSignalSatisfiesTheRules() {
        ScreenerProperties props = new ScreenerProperties();
        Instant start = Instant.parse("2026-03-10T04:00:00Z");
        int signals = 0;
        int scans = 0;
        MutableClock clock = new MutableClock(start);
        // one long-lived provider, like in the running app, so the simulated path evolves
        SimulatedMarketDataProvider market = new SimulatedMarketDataProvider(props, clock);
        SignalEngine engine = new SignalEngine(market, props);
        for (int step = 0; step < 600; step++) {
            Instant now = start.plusSeconds(step * 150L + 17);
            clock.set(now);
            for (Underlying u : Underlying.values()) {
                for (int tf : new int[]{1, 5, 15}) {
                    UnderlyingScan s = engine.scan(u, tf, now);
                    scans++;
                    assertNotNull(s.state());
                    for (Recommendation r : s.recommendations()) {
                        signals++;
                        long maxAge = (long) props.getMaxStaleCandles() * tf * 60;
                        assertTrue(r.getTickAgeSeconds() <= maxAge, "stale tick");
                        assertTrue(r.getStopLoss() < r.getEntryPrice(), "sl below entry");
                        assertTrue(r.getTarget() > r.getEntryPrice(), "target above entry");
                        assertTrue(r.getRewardRisk() >= props.getMinRewardRisk() - 0.01, "reward:risk");
                        assertTrue(r.getEntryPrice() >= props.getMinPremium() - 1, "penny option");
                        assertTrue(r.getSpreadPct() <= props.getMaxSpreadPct(), "spread");
                        assertTrue(r.getVolume() >= props.getMinVolume(), "volume");
                        assertTrue(r.getOpenInterest() >= props.getMinOpenInterest(), "oi");
                        assertTrue(r.getCapitalPerLot() <= props.getMaxCapitalPerLot() + 100, "capital");
                        assertTrue(r.getMaxBuyPrice() >= r.getEntryPrice() - 0.05, "max buy >= entry");
                        // bullish -> CE, bearish -> PE
                        assertEquals("BULLISH".equals(s.trend()), r.getOptionType().name().equals("CE"));
                    }
                }
            }
        }
        System.out.println("scans=" + scans + " signals=" + signals);
        assertTrue(signals > 0, "simulation produced no signals - rules cannot be exercised");
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void set(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
