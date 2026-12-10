package com.algotrade.screener.analysis;

import com.algotrade.screener.model.Candle;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class CandleAggregator {

    private CandleAggregator() {
    }

    /**
     * Aggregates 1-minute candles into {@code timeframe}-minute candles aligned to the epoch
     * (IST offset of 5h30 is a multiple of 1/3/5/15 minutes, so this matches exchange bars).
     * Only fully completed, fully populated buckets are returned - the forming candle is dropped.
     */
    public static List<Candle> aggregate(List<Candle> oneMinute, int timeframe, Instant now) {
        if (timeframe == 1) {
            return oneMinute;
        }
        long nowMinute = now.getEpochSecond() / 60;
        List<Candle> out = new ArrayList<>();
        long bucket = Long.MIN_VALUE;
        Candle acc = null;
        int count = 0;
        for (Candle c : oneMinute) {
            long minute = c.time().getEpochSecond() / 60;
            long b = Math.floorDiv(minute, timeframe);
            if (b != bucket) {
                flush(out, acc, count, timeframe);
                bucket = b;
                acc = null;
                count = 0;
            }
            if ((b + 1) * timeframe > nowMinute) {
                break;
            }
            acc = acc == null
                    ? new Candle(Instant.ofEpochSecond(b * timeframe * 60L), c.open(), c.high(), c.low(), c.close(), c.volume())
                    : new Candle(acc.time(), acc.open(), Math.max(acc.high(), c.high()),
                    Math.min(acc.low(), c.low()), c.close(), acc.volume() + c.volume());
            count++;
        }
        flush(out, acc, count, timeframe);
        return out;
    }

    private static void flush(List<Candle> out, Candle acc, int count, int timeframe) {
        if (acc != null && count == timeframe) {
            out.add(acc);
        }
    }
}
