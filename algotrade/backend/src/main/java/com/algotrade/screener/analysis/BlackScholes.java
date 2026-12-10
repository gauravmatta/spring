package com.algotrade.screener.analysis;

/** Black-Scholes pricing, delta and implied volatility (European, no dividends). */
public final class BlackScholes {

    private BlackScholes() {
    }

    public static double price(boolean call, double s, double k, double t, double r, double sigma) {
        if (t <= 0 || sigma <= 0) {
            return call ? Math.max(s - k, 0) : Math.max(k - s, 0);
        }
        double sq = sigma * Math.sqrt(t);
        double d1 = (Math.log(s / k) + (r + 0.5 * sigma * sigma) * t) / sq;
        double d2 = d1 - sq;
        double disc = Math.exp(-r * t);
        return call
                ? s * cdf(d1) - k * disc * cdf(d2)
                : k * disc * cdf(-d2) - s * cdf(-d1);
    }

    /** Call delta in (0,1); put delta in (-1,0). */
    public static double delta(boolean call, double s, double k, double t, double r, double sigma) {
        if (t <= 0 || sigma <= 0) {
            return call ? (s > k ? 1 : 0) : (s < k ? -1 : 0);
        }
        double d1 = (Math.log(s / k) + (r + 0.5 * sigma * sigma) * t) / (sigma * Math.sqrt(t));
        return call ? cdf(d1) : cdf(d1) - 1;
    }

    /** Bisection implied vol; returns NaN if the price is outside the no-arbitrage band. */
    public static double impliedVol(boolean call, double price, double s, double k, double t, double r) {
        double lo = 0.01;
        double hi = 3.0;
        if (price < price(call, s, k, t, r, lo) || price > price(call, s, k, t, r, hi)) {
            return Double.NaN;
        }
        for (int i = 0; i < 60; i++) {
            double mid = 0.5 * (lo + hi);
            if (price(call, s, k, t, r, mid) > price) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return 0.5 * (lo + hi);
    }

    /** Standard normal CDF (Zelen & Severo approximation, |error| < 7.5e-8). */
    static double cdf(double x) {
        double ax = Math.abs(x);
        double t = 1.0 / (1.0 + 0.2316419 * ax);
        double pdf = Math.exp(-0.5 * ax * ax) / Math.sqrt(2 * Math.PI);
        double poly = t * (0.319381530 + t * (-0.356563782 + t * (1.781477937
                + t * (-1.821255978 + t * 1.330274429))));
        double upper = pdf * poly;
        return x >= 0 ? 1 - upper : upper;
    }
}
