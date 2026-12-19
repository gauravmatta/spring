package com.moviemaker.ai;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.moviemaker.config.AiProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** HTTP client for the HuggingFace sidecar ({@code ai-service/app.py}). */
@Component
public class AiClient {

    private final RestClient http;
    private final String videoEngine;

    public AiClient(RestClient.Builder builder, AiProperties properties) {
        this.videoEngine = properties.videoEngine();
        var settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(properties.connectTimeout())
                .withReadTimeout(properties.readTimeout());
        // Force HTTP/1.1: the JDK client otherwise sends an "Upgrade: h2c" request over plain HTTP,
        // which uvicorn rejects, dropping the JSON body (the sidecar then answers 422 "body missing").
        var requestFactory = ClientHttpRequestFactoryBuilder.jdk()
                .withHttpClientCustomizer(client -> client.version(HttpClient.Version.HTTP_1_1))
                .build(settings);
        this.http = builder
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    /** Returns PNG bytes. */
    public byte[] generateSprite(String prompt, long seed) {
        return call(() -> http.post().uri("/sprite")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("prompt", prompt, "seed", seed))
                .retrieve()
                .body(byte[].class));
    }

    /** Returns WAV bytes. */
    public byte[] generateVoice(String text, String voicePreset) {
        return call(() -> http.post().uri("/voice")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("text", text, "voice_preset", voicePreset))
                .retrieve()
                .body(byte[].class));
    }

    public List<VoicePreset> voices() {
        return call(() -> http.get().uri("/voices")
                .retrieve()
                .body(new ParameterizedTypeReference<List<VoicePreset>>() {
                }));
    }

    /**
     * Queues a scene render. Both apps run on the same machine, so files are passed as absolute paths
     * instead of uploading sprites and downloading a video of up to 5 minutes.
     */
    public RenderJob submitScene(String prompt, int durationSeconds, List<String> spritePaths, String outPath,
                                 long seed, List<SpokenLine> dialogue, String backgroundPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("prompt", prompt);
        body.put("background_prompt", backgroundPrompt); // the setting to paint behind the sprites
        body.put("duration_seconds", durationSeconds);
        body.put("sprite_paths", spritePaths);
        body.put("out_path", outPath);
        body.put("seed", seed);
        body.put("dialogue", dialogue);
        if (videoEngine != null && !videoEngine.isBlank()) {
            body.put("engine", videoEngine); // otherwise the AI service's VIDEO_ENGINE decides
        }
        return call(() -> http.post().uri("/scenes")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(RenderJob.class));
    }

    public RenderJob sceneStatus(String jobId) {
        return call(() -> http.get().uri("/scenes/{id}", jobId).retrieve().body(RenderJob.class));
    }

    public RenderJob cancelScene(String jobId) {
        return call(() -> http.post().uri("/scenes/{id}/cancel", jobId).retrieve().body(RenderJob.class));
    }

    /** Whether the sidecar knows this job; false after it restarted and lost its queue. */
    public boolean isNotFound(AiServiceException e) {
        return e.getCause() instanceof RestClientResponseException r && r.getStatusCode().value() == 404;
    }

    public record RenderJob(String id, String status,
                            @JsonProperty("clips_done") int clipsDone,
                            @JsonProperty("clips_total") int clipsTotal,
                            String message) {
    }

    private <T> T call(Supplier<T> request) {
        try {
            T result = request.get();
            if (result == null) {
                throw new AiServiceException("AI service returned an empty response", null);
            }
            return result;
        } catch (ResourceAccessException e) {
            throw new AiServiceException("AI service is not reachable. Is ai-service running?", e);
        } catch (RestClientResponseException e) {
            throw new AiServiceException("AI service failed: " + e.getStatusCode() + " "
                    + e.getResponseBodyAsString(), e);
        }
    }

    public record VoicePreset(String id, String label) {
    }

    /** A line of dialogue to voice into the scene's audio track. */
    public record SpokenLine(@JsonProperty("voice_preset") String voicePreset, String text) {
    }
}
