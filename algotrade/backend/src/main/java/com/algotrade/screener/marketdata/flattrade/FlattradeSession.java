package com.algotrade.screener.marketdata.flattrade;

import com.algotrade.screener.config.FlattradeProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;

/**
 * Holds the daily Flattrade session token (jKey).
 *
 * <p>Login flow (per Flattrade docs): open {@link #loginUrl()} in a browser, sign in, Flattrade redirects
 * to the redirect URL registered for the API key with {@code ?request_code=...}; that code is exchanged
 * at the token endpoint with {@code api_secret = sha256(api_key + request_code + api_secret)}.
 * Tokens are held in memory only and expire daily - log in again after a restart or the next morning.
 * Flattrade only issues a token to requests coming from the static IP registered for the API key.
 */
@Component
@ConditionalOnProperty(name = "screener.market-data", havingValue = "flattrade")
public class FlattradeSession {

    private final FlattradeProperties props;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper mapper = new ObjectMapper();
    private volatile String token;
    private volatile String userId;

    public FlattradeSession(FlattradeProperties props) {
        this.props = props;
        this.token = blankToNull(props.getToken());
        this.userId = blankToNull(props.getUserId());
    }

    public boolean isActive() {
        return token != null && userId != null;
    }

    public String token() {
        if (token == null) {
            throw new IllegalStateException("Flattrade session missing - log in via the login link from /api/flattrade/status");
        }
        return token;
    }

    public String userId() {
        if (userId == null) {
            throw new IllegalStateException("Flattrade user id unknown - set FLATTRADE_USER_ID or log in");
        }
        return userId;
    }

    public void invalidate() {
        token = null;
    }

    public String loginUrl() {
        require(props.getApiKey(), "FLATTRADE_API_KEY");
        String base = props.getAuthUrl();
        return base + (base.contains("?") ? "&" : "?") + "app_key=" + props.getApiKey();
    }

    /** Exchanges the one-time request_code for a session token. Returns the client id. */
    public String login(String requestCode) {
        require(props.getApiKey(), "FLATTRADE_API_KEY");
        require(props.getApiSecret(), "FLATTRADE_API_SECRET");
        try {
            String body = mapper.writeValueAsString(Map.of(
                    "api_key", props.getApiKey(),
                    "request_code", requestCode,
                    "api_secret", sha256(props.getApiKey() + requestCode + props.getApiSecret())));
            HttpRequest req = HttpRequest.newBuilder(URI.create(props.getTokenUrl()))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode n = mapper.readTree(res.body());
            if (!"Ok".equalsIgnoreCase(n.path("status").asText(n.path("stat").asText()))
                    || n.path("token").asText("").isEmpty()) {
                throw new IllegalStateException("Flattrade login failed: "
                        + n.path("emsg").asText("HTTP " + res.statusCode()));
            }
            this.token = n.path("token").asText();
            String client = n.path("client").asText("");
            if (!client.isEmpty()) {
                this.userId = client;
            }
            return userId;
        } catch (IOException e) {
            throw new IllegalStateException("Flattrade login failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during Flattrade login", e);
        }
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void require(String value, String envName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(envName + " is not configured");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
