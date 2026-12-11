package com.algotrade.screener.web;

import com.algotrade.screener.config.ScreenerProperties;
import com.algotrade.screener.persistence.Recommendation;
import com.algotrade.screener.service.ScreenerService;
import com.algotrade.screener.service.ScreenerService.ScanResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ScreenerController {

    private final ScreenerService service;
    private final ScreenerProperties props;

    public ScreenerController(ScreenerService service, ScreenerProperties props) {
        this.service = service;
        this.props = props;
    }

    @GetMapping("/recommendations")
    public ScanResponse recommendations(@RequestParam(required = false) Integer timeframe,
                                        @RequestParam(required = false) Integer breakoutCandles) {
        return service.scan(timeframe, breakoutCandles);
    }

    @GetMapping("/recommendations/history")
    public List<Recommendation> history() {
        return service.history();
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        return Map.of(
                "defaultTimeframe", props.getDefaultTimeframe(),
                "supportedTimeframes", props.getSupportedTimeframes(),
                "defaultBreakoutCandles", props.getBreakoutValidCandles(),
                "breakoutCandleOptions", List.of(1, 2, 3),
                "maxStaleCandles", props.getMaxStaleCandles(),
                "dataSource", props.getMarketData());
    }
}
