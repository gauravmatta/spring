package com.algotrade.screener;

import com.algotrade.screener.analysis.BlackScholes;
import com.algotrade.screener.analysis.CandleAggregator;
import com.algotrade.screener.model.Candle;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalysisTest {

    @Test
    void blackScholesMatchesReferenceValue() {
        // S=100 K=100 T=1 r=5% sigma=20% -> call 10.4506
        assertEquals(10.4506, BlackScholes.price(true, 100, 100, 1, 0.05, 0.2), 1e-3);
    }

    @Test
    void impliedVolRoundTrips() {
        double px = BlackScholes.price(false, 24500, 24400, 0.02, 0.065, 0.15);
        assertEquals(0.15, BlackScholes.impliedVol(false, px, 24500, 24400, 0.02, 0.065), 1e-4);
    }

    @Test
    void callDeltaBetweenZeroAndOneAndPutNegative() {
        double c = BlackScholes.delta(true, 100, 100, 0.1, 0.05, 0.2);
        double p = BlackScholes.delta(false, 100, 100, 0.1, 0.05, 0.2);
        assertTrue(c > 0.4 && c < 0.7);
        assertEquals(c - 1, p, 1e-9);
    }

    @Test
    void aggregatorDropsFormingAndIncompleteBuckets() {
        long base = 1_700_000_100L - (1_700_000_100L % 300); // 5-minute aligned
        List<Candle> ones = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            ones.add(new Candle(Instant.ofEpochSecond(base + i * 60L), 10 + i, 20 + i, 5 + i, 11 + i, 100));
        }
        // "now" is inside the third 5-minute bucket -> only two closed candles
        List<Candle> out = CandleAggregator.aggregate(ones, 5, Instant.ofEpochSecond(base + 11 * 60L + 30));
        assertEquals(2, out.size());
        assertEquals(10, out.get(0).open());
        assertEquals(24, out.get(0).high());
        assertEquals(15, out.get(0).close());
        assertEquals(500, out.get(0).volume());
    }
}
