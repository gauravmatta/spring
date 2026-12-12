package com.moviemaker.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/** Connection settings for the Python HuggingFace sidecar in {@code ai-service/}. */
@Validated
@ConfigurationProperties(prefix = "moviemaker.ai")
public record AiProperties(
        @NotBlank String baseUrl,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout,
        // "wan" (Wan 2.2 image-to-video) or "preview" (fast sprite animation); blank = AI service default
        String videoEngine) {
}
