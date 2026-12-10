package com.algotrade.screener.analysis;

import com.algotrade.screener.model.Candle;

import java.util.List;

public final class Indicators {

    private Indicators() {
    }

    public static double[] ema(double[] values, int period) {
        double[] out = new double[values.length];
        if (values.length == 0) {
            return out;
        }
        double k = 2.0 / (period + 1);
        out[0] = values[0];
        for (int i = 1; i < values.length; i++) {
            out[i] = values[i] * k + out[i - 1] * (1 - k);
        }
        return out;
    }

    public static double[] closes(List<Candle> candles) {
        return candles.stream().mapToDouble(Candle::close).toArray();
    }

    /** Wilder ATR of the whole series, value at the last candle. */
    public static double atr(List<Candle> candles, int period) {
        if (candles.size() < 2) {
            return 0;
        }
        double atr = 0;
        for (int i = 1; i < candles.size(); i++) {
            Candle c = candles.get(i);
            double prevClose = candles.get(i - 1).close();
            double tr = Math.max(c.high() - c.low(),
                    Math.max(Math.abs(c.high() - prevClose), Math.abs(c.low() - prevClose)));
            atr = i <= period ? atr + (tr - atr) / i : (atr * (period - 1) + tr) / period;
        }
        return atr;
    }

    /** Wilder RSI at the last value. */
    public static double rsi(double[] closes, int period) {
        if (closes.length <= period) {
            return 50;
        }
        double gain = 0;
        double loss = 0;
        for (int i = 1; i <= period; i++) {
            double d = closes[i] - closes[i - 1];
            gain += Math.max(d, 0);
            loss += Math.max(-d, 0);
        }
        gain /= period;
        loss /= period;
        for (int i = period + 1; i < closes.length; i++) {
            double d = closes[i] - closes[i - 1];
            gain = (gain * (period - 1) + Math.max(d, 0)) / period;
            loss = (loss * (period - 1) + Math.max(-d, 0)) / period;
        }
        if (loss == 0) {
            return 100;
        }
        return 100 - 100 / (1 + gain / loss);
    }

    public static double vwap(List<Candle> candles) {
        double pv = 0;
        double vol = 0;
        for (Candle c : candles) {
            pv += (c.high() + c.low() + c.close()) / 3 * c.volume();
            vol += c.volume();
        }
        if (vol == 0) { // no volume in the feed (e.g. Yahoo indices): equal-weighted typical price
            return candles.stream().mapToDouble(c -> (c.high() + c.low() + c.close()) / 3).average().orElse(0);
        }
        return pv / vol;
    }
}
