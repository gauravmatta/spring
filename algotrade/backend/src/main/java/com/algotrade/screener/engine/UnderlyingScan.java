package com.algotrade.screener.engine;

import com.algotrade.screener.model.Underlying;
import com.algotrade.screener.persistence.Recommendation;

import java.util.List;
import java.util.Map;

/**
 * Result of scanning one underlying.
 *
 * @param state      SIGNAL, WAIT (trend ok but no valid setup) or IDLE (no trend / no data / closed)
 * @param message    human readable explanation of {@code state}
 * @param rejections reason -> number of contracts rejected for it (transparency for the UI)
 */
public record UnderlyingScan(
        Underlying underlying,
        String name,
        double spot,
        String trend,
        double atr,
        double rsi,
        Double breakoutLevel,
        String state,
        String message,
        int contractsEvaluated,
        Map<String, Integer> rejections,
        List<Recommendation> recommendations) {

    static UnderlyingScan idle(Underlying u, double spot, String trend, String message) {
        return new UnderlyingScan(u, u.displayName, spot, trend, 0, 0, null, "IDLE", message, 0, Map.of(), List.of());
    }
}
