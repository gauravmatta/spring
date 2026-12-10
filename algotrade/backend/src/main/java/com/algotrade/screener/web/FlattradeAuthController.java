package com.algotrade.screener.web;

import com.algotrade.screener.marketdata.flattrade.FlattradeSession;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.util.Map;

/** Daily Flattrade login. Register {@code http://localhost:8090/api/flattrade/callback} as the redirect URL of the API key. */
@RestController
@RequestMapping("/api/flattrade")
@ConditionalOnProperty(name = "screener.market-data", havingValue = "flattrade")
public class FlattradeAuthController {

    private final FlattradeSession session;

    public FlattradeAuthController(FlattradeSession session) {
        this.session = session;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        boolean active = session.isActive();
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("active", active);
        if (!active) {
            try {
                m.put("loginUrl", session.loginUrl());
            } catch (IllegalStateException e) {
                m.put("error", e.getMessage());
            }
        }
        return m;
    }

    @GetMapping("/callback")
    public ResponseEntity<String> callback(@RequestParam("request_code") String requestCode) {
        try {
            String user = session.login(requestCode);
            return html(200, "Flattrade login successful" + (user == null ? "" : " for " + user)
                    + ". You can close this tab and return to the screener.");
        } catch (IllegalStateException e) {
            return html(502, e.getMessage());
        }
    }

    private static ResponseEntity<String> html(int status, String message) {
        return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML)
                .body("<!doctype html><meta charset=utf-8><body style=\"font-family:sans-serif;padding:2em\"><p>"
                        + HtmlUtils.htmlEscape(message) + "</p></body>");
    }
}
