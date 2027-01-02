package com.springimplant.service.impl;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springimplant.constants.AiConstants;
import com.springimplant.constants.ScriptConstants;
import com.springimplant.dtos.AiScriptResponse;
import com.springimplant.dtos.ProjectResponse;
import com.springimplant.dtos.ProjectSongRef;
import com.springimplant.dtos.SegmentKind;
import com.springimplant.service.ProjectService;
import com.springimplant.service.ScriptService;

@Service
public class ScriptServiceImpl implements ScriptService {

    private static final Logger log = LoggerFactory.getLogger(ScriptServiceImpl.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient aiClient;
    private final ProjectService projectService;
    private final Path scriptDir;

    @Autowired
    public ScriptServiceImpl(RestClient.Builder builder,
                             ProjectService projectService,
                             @Value("${app.ai.base-url}") String aiBaseUrl,
                             @Value("${app.ai.read-timeout}") Duration readTimeout,
                             @Value("${app.script.dir}") String scriptDir) {
        this(builder.baseUrl(aiBaseUrl).requestFactory(http11Factory(readTimeout))
                        .requestInterceptor(ScriptServiceImpl::logExternalCall).build(),
                projectService, scriptDir);
    }

    /** Lets tests supply a client bound to a mock server. */
    ScriptServiceImpl(RestClient aiClient, ProjectService projectService, String scriptDir) {
        this.aiClient = aiClient;
        this.projectService = projectService;
        this.scriptDir = Path.of(scriptDir).toAbsolutePath().normalize();
    }

    /** Logs every call this app makes to another service, such as the ai-service, then lets it go ahead. */
    private static ClientHttpResponse logExternalCall(HttpRequest request, byte[] body,
                                                      ClientHttpRequestExecution execution) throws IOException {
        log.info("[EXTERNAL] {} {}", request.getMethod(), request.getURI());
        return execution.execute(request, body);
    }

    /**
     * The ai-service runs on uvicorn, which speaks HTTP/1.1 only. Java's client first tries to upgrade a
     * plain-text connection to HTTP/2 and uvicorn then drops the request body (a 422 "body required"),
     * so HTTP/1.1 is forced.
     */
    static JdkClientHttpRequestFactory http11Factory(Duration readTimeout) {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(readTimeout);
        return factory;
    }

    @Override
    public String getInformation(String songName, String movieName) {
        if (!StringUtils.hasText(songName) || !StringUtils.hasText(movieName)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Song name and movie name are required");
        }

        return askAi(AiConstants.SCRIPT_PATH, Map.of("song", songName.trim(), "movie", movieName.trim()));
    }

    @Override
    public String generateSegment(long projectId, SegmentKind kind) {
        ProjectResponse project = projectService.findById(projectId);
        if (!StringUtils.hasText(project.description())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Add a description to the project first; the speech is written from it");
        }
        return askAi(AiConstants.SEGMENT_PATH, Map.of(
                "kind", kind.name().toLowerCase(Locale.ROOT),
                "project", project.name(),
                "description", project.description().trim()));
    }

    /** Posts a request to the ai-service and returns the script it wrote. */
    private String askAi(String path, Map<String, String> body) {
        AiScriptResponse response;
        try {
            response = aiClient.post()
                    .uri(path)
                    .body(body)
                    .retrieve()
                    .body(AiScriptResponse.class);
        } catch (RestClientResponseException e) {
            // The ai-service reports what went wrong (model missing, Ollama down, ...) in "detail".
            log.warn("ai-service rejected the request: HTTP {} {}", e.getStatusCode().value(), e.getResponseBodyAsString());
            throw new ResponseStatusException(gatewayStatus(e.getStatusCode()), detailOf(e), e);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "AI service is not reachable. Is ai-service running?", e);
        }

        if (response == null || !StringUtils.hasText(response.script())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI service returned an empty script");
        }
        return response.script();
    }

    @Override
    public String saveScript(long projectSongId, String script) {
        if (!StringUtils.hasText(script)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Script must not be empty");
        }
        if (script.length() > ScriptConstants.MAX_SCRIPT_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Script is longer than " + ScriptConstants.MAX_SCRIPT_LENGTH + " characters");
        }
        Path target = scriptPath(projectService.findProjectSong(projectSongId));
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, script.strip() + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save script", e);
        }
        return scriptDir.relativize(target).toString().replace('\\', '/');
    }

    @Override
    public Optional<String> findScript(long projectSongId) {
        Path path = scriptPath(projectService.findProjectSong(projectSongId));
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readString(path, StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read script", e);
        }
    }

    /**
     * Resolves {@code <script dir>/<project id>-<project name>/<project_songs id>-<song name>.txt}. The ids
     * come from the database and lead each name, so two projects or songs with the same name never share
     * a folder or file; the names are stripped of anything but letters, digits and a few safe symbols.
     */
    private Path scriptPath(ProjectSongRef ref) {
        String folder = safeName(ref.projectId() + "-" + ref.projectName());
        String file = safeName(ref.id() + "-" + ref.songName()) + "." + ScriptConstants.SCRIPT_EXTENSION;
        Path path = scriptDir.resolve(folder).resolve(file).normalize();
        if (!path.startsWith(scriptDir)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid name");
        }
        return path;
    }

    /** Keeps letters and combining marks (any language), digits, spaces and . _ ( ) ' -; everything else becomes an underscore. */
    static String safeName(String value) {
        String cleaned = value.trim()
                .replaceAll("[^\\p{L}\\p{M}\\p{N} ._()'-]+", "_")
                .replaceAll("\\s+", " ")
                .replaceAll("^[.\\s]+", "");
        if (cleaned.length() > ScriptConstants.MAX_NAME_PART_LENGTH) {
            cleaned = cleaned.substring(0, ScriptConstants.MAX_NAME_PART_LENGTH).trim();
        }
        return cleaned.isEmpty() ? "untitled" : cleaned;
    }

    /** Client mistakes become 400; availability problems keep their 503/504; anything else is a bad gateway. */
    private static HttpStatusCode gatewayStatus(HttpStatusCode upstream) {
        int code = upstream.value();
        if (code == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
            return HttpStatus.BAD_REQUEST;
        }
        if (code == HttpStatus.SERVICE_UNAVAILABLE.value() || code == HttpStatus.GATEWAY_TIMEOUT.value()) {
            return upstream;
        }
        return HttpStatus.BAD_GATEWAY;
    }

    private static String detailOf(RestClientResponseException e) {
        try {
            JsonNode detail = JSON.readTree(e.getResponseBodyAsString()).get("detail");
            if (detail != null && detail.isTextual()) {
                return detail.asText();
            }
        } catch (Exception ignored) {
            // fall through to the generic message
        }
        return "AI service failed with HTTP " + e.getStatusCode().value();
    }
}
