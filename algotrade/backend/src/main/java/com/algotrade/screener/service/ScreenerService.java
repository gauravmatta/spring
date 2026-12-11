package com.algotrade.screener.service;

import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.engine.SignalEngine;
import com.algotrade.screener.engine.UnderlyingScan;
import com.algotrade.screener.model.Underlying;
import com.algotrade.screener.persistence.Recommendation;
import com.algotrade.screener.persistence.RecommendationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

@Service
public class ScreenerService {

    public static final int MAX_BREAKOUT_CANDLES = 3;

    private final SignalEngine engine;
    private final RecommendationRepository repository;
    private final ScreenerProperties props;
    private final Clock clock;

    public ScreenerService(SignalEngine engine, RecommendationRepository repository,
                           ScreenerProperties props, Clock clock) {
        this.engine = engine;
        this.repository = repository;
        this.props = props;
        this.clock = clock;
    }

    public ScanResponse scan(Integer timeframe) {
        return scan(timeframe, null);
    }

    /** Scans all underlyings and records any signal not seen before. */
    public ScanResponse scan(Integer timeframe, Integer breakoutCandles) {
        int tf = timeframe == null ? props.getDefaultTimeframe() : timeframe;
        if (!props.getSupportedTimeframes().contains(tf)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported timeframe " + tf + ", use one of " + props.getSupportedTimeframes());
        }
        int window = breakoutCandles == null ? props.getBreakoutValidCandles() : breakoutCandles;
        if (window < 1 || window > MAX_BREAKOUT_CANDLES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported breakoutCandles " + window + ", use 1.." + MAX_BREAKOUT_CANDLES);
        }
        Instant now = clock.instant();
        List<UnderlyingScan> scans = Arrays.stream(Underlying.values())
                .map(u -> engine.scan(u, tf, now, window)).toList();
        scans.stream().flatMap(s -> s.recommendations().stream())
                .filter(r -> !repository.existsBySignalKey(r.getSignalKey()))
                .forEach(repository::save);
        return new ScanResponse(now, tf, props.getMaxStaleCandles(), props.getMarketData(), window, scans);
    }

    public List<Recommendation> history() {
        return repository.findTop100ByOrderByGeneratedAtDesc();
    }

    public record ScanResponse(Instant asOf, int timeframe, int maxStaleCandles, String dataSource,
                               int breakoutCandles, List<UnderlyingScan> scans) {
    }
}
