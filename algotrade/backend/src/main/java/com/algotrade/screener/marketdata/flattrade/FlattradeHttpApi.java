package com.algotrade.screener.marketdata.flattrade;

import com.algotrade.screener.config.FlattradeProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "screener.market-data", havingValue = "flattrade")
public class FlattradeHttpApi implements FlattradeApi {

    private final FlattradeProperties props;
    private final FlattradeSession session;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper mapper = new ObjectMapper();
    private long nextSlotNanos = System.nanoTime();

    public FlattradeHttpApi(FlattradeProperties props, FlattradeSession session) {
        this.props = props;
        this.session = session;
    }

    @Override
    public String post(String endpoint, Map<String, Object> fields) {
        Map<String, Object> jData = new LinkedHashMap<>();
        jData.put("uid", session.userId());
        jData.putAll(fields);
        String token = session.token();
        throttle();
        try {
            // Wire format exactly as in the Flattrade docs: jData=<json>&jKey=<token>
            String body = "jData=" + mapper.writeValueAsString(jData) + "&jKey=" + token;
            HttpRequest req = HttpRequest.newBuilder(URI.create(props.getBaseUrl() + "/" + endpoint))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 400) {
                throw new IllegalStateException("Flattrade " + endpoint + " HTTP " + res.statusCode());
            }
            if (res.body().contains("Session Expired") || res.body().contains("Invalid Session")) {
                session.invalidate();
                throw new IllegalStateException("Flattrade session expired - log in again via /api/flattrade/status");
            }
            return res.body();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot encode Flattrade request", e);
        } catch (IOException e) {
            throw new IllegalStateException("Flattrade unreachable: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted calling Flattrade " + endpoint, e);
        }
    }

    /** Simple global rate limiter: at most {@code maxRequestsPerSecond} calls per second. */
    private synchronized void throttle() {
        long gap = 1_000_000_000L / Math.max(1, props.getMaxRequestsPerSecond());
        long now = System.nanoTime();
        long wait = nextSlotNanos - now;
        nextSlotNanos = Math.max(now, nextSlotNanos) + gap;
        if (wait > 0) {
            try {
                Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
