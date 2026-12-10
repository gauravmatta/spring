package com.algotrade.screener.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Flattrade "Pi" API settings (only used when {@code screener.market-data=flattrade}).
 * Credentials come from environment variables - never commit them.
 */
@Data
@ConfigurationProperties(prefix = "flattrade")
public class FlattradeProperties {

    private String baseUrl = "https://piconnect.flattrade.in/PiConnectAPI";
    private String authUrl = "https://auth.flattrade.in/";
    private String tokenUrl = "https://authapi.flattrade.in/trade/apitoken";
    private String scripMasterBase = "https://flattrade.s3.ap-south-1.amazonaws.com/scripmaster";

    /** Flattrade client id (UCC), e.g. FZ00000. Taken from the token response if blank. */
    private String userId = "";
    private String apiKey = "";
    private String apiSecret = "";
    /** Optional pre-obtained daily session token (jKey); skips the browser login. */
    private String token = "";

    private int maxRequestsPerSecond = 5;
    private int quoteCacheSeconds = 2;
    private int candleCacheSeconds = 10;
    /** Calendar days of 1-minute index history to request (covers weekends / EMA warm-up). */
    private int historyDays = 4;
    /** Strikes fetched on each side of ATM (one GetQuotes call per strike, so keep this modest). */
    private int strikesEachSide = 6;
    /**
     * Optional index token overrides keyed by NIFTY / BANKNIFTY / SENSEX (token from GetIndexList),
     * used instead of the name lookup, e.g. {@code flattrade.index-tokens.SENSEX=1}.
     */
    private java.util.Map<String, String> indexTokens = new java.util.HashMap<>();
}
