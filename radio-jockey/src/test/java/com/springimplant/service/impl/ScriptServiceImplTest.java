package com.springimplant.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.dtos.ProjectResponse;
import com.springimplant.dtos.ProjectSongRef;
import com.springimplant.dtos.SegmentKind;
import com.springimplant.service.ProjectService;

class ScriptServiceImplTest {

    private static final ProjectSongRef TUJHKO = new ProjectSongRef(7, 1, "Morning Show", "Tujhko", "Cocktail 2");

    @TempDir
    Path tempDir;

    private MockRestServiceServer server;
    private ScriptServiceImpl service;
    private ProjectService projectService;
    private Path scriptDir;

    @BeforeEach
    void setUp() throws IOException {
        scriptDir = tempDir.resolve("script");
        projectService = mock(ProjectService.class);
        when(projectService.findProjectSong(7)).thenReturn(TUJHKO);
        when(projectService.findProjectSong(99))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Project song not found: 99"));

        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new ScriptServiceImpl(builder.baseUrl("http://ai.test").build(),
                projectService, scriptDir.toString());
    }

    // ---- generateSegment

    @Test
    void generatesSegmentFromProjectNameAndDescription() {
        when(projectService.findById(1)).thenReturn(new ProjectResponse(1, "New Year 2026", " Party hits ", null, null, null,
                java.time.OffsetDateTime.now()));
        server.expect(requestTo("http://ai.test/segment"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"kind\":\"opening\",\"project\":\"New Year 2026\",\"description\":\"Party hits\"}"))
                .andRespond(withSuccess("{\"script\":\"Welcome!\",\"model\":\"gemma4:12b\"}", MediaType.APPLICATION_JSON));

        assertEquals("Welcome!", service.generateSegment(1, SegmentKind.OPENING));
        server.verify();
    }

    @Test
    void segmentNeedsAProjectDescriptionAndNeverCallsAi() {
        when(projectService.findById(2)).thenReturn(new ProjectResponse(2, "Empty", "  ", null, null, null,
                java.time.OffsetDateTime.now()));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.generateSegment(2, SegmentKind.CLOSING));

        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        server.verify(); // no request was expected, so none may have been made
    }

    @Test
    void segmentOfMissingProjectIsNotFound() {
        when(projectService.findById(99)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "missing"));

        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.generateSegment(99, SegmentKind.OPENING)).getStatusCode());
    }

    @Test
    void segmentSurfacesAiServiceFailure() {
        when(projectService.findById(1)).thenReturn(new ProjectResponse(1, "A", "B", null, null, null,
                java.time.OffsetDateTime.now()));
        server.expect(requestTo("http://ai.test/segment"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"Run: ollama pull gemma4:12b\"}"));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.generateSegment(1, SegmentKind.OPENING));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.getStatusCode());
        assertEquals("Run: ollama pull gemma4:12b", e.getReason());
    }

    // ---- getInformation

    @Test
    void returnsScriptFromAiService() {
        server.expect(requestTo("http://ai.test/script"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"song\":\"Tujhko\",\"movie\":\"Cocktail 2\"}"))
                .andRespond(withSuccess("{\"script\":\"Namaste RagMala!\",\"model\":\"gemma4:12b\"}",
                        MediaType.APPLICATION_JSON));

        assertEquals("Namaste RagMala!", service.getInformation("  Tujhko ", "Cocktail 2"));
        server.verify();
    }

    @Test
    void blankInputIsBadRequestAndAiServiceIsNotCalled() {
        for (String[] args : new String[][] {{"", "Movie"}, {"Song", "  "}, {null, "Movie"}, {"Song", null}}) {
            ResponseStatusException e = assertThrows(ResponseStatusException.class,
                    () -> service.getInformation(args[0], args[1]));
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        }
        server.verify();
    }

    @Test
    void modelMissingKeepsServiceUnavailableAndTheAiServiceMessage() {
        server.expect(requestTo("http://ai.test/script")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"detail\":\"Model 'gemma4:12b' is not available. Run: ollama pull gemma4:12b\"}"));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.getInformation("Song", "Movie"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.getStatusCode());
        assertTrue(e.getReason().contains("ollama pull gemma4:12b"));
    }

    @Test
    void unexpectedAiFailureIsBadGateway() {
        server.expect(requestTo("http://ai.test/script")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.getInformation("Song", "Movie"));

        assertEquals(HttpStatus.BAD_GATEWAY, e.getStatusCode());
    }

    @Test
    void unreachableAiServiceIsServiceUnavailable() {
        server.expect(requestTo("http://ai.test/script")).andRespond(request -> {
            throw new IOException("Connection refused");
        });

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.getInformation("Song", "Movie"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.getStatusCode());
    }

    @Test
    void emptyScriptIsBadGateway() {
        server.expect(requestTo("http://ai.test/script"))
                .andRespond(withSuccess("{\"script\":\"\",\"model\":\"m\"}", MediaType.APPLICATION_JSON));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.getInformation("Song", "Movie"));

        assertEquals(HttpStatus.BAD_GATEWAY, e.getStatusCode());
    }

    @Test
    void callsAiServiceOverPlainHttp11WithoutUpgradeSoUvicornKeepsTheBody() throws Exception {
        AtomicReference<String> upgrade = new AtomicReference<>("not asked");
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        http.createContext("/script", exchange -> {
            upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] reply = "{\"script\":\"Hello\",\"model\":\"m\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        http.start();
        try {
            RestClient client = RestClient.builder()
                    .baseUrl("http://127.0.0.1:" + http.getAddress().getPort())
                    .requestFactory(ScriptServiceImpl.http11Factory(Duration.ofSeconds(5)))
                    .build();
            ScriptServiceImpl real = new ScriptServiceImpl(client, projectService, scriptDir.toString());

            assertEquals("Hello", real.getInformation("Tujhko", "Cocktail 2"));
        } finally {
            http.stop(0);
        }

        assertEquals(null, upgrade.get(), "an h2c upgrade makes uvicorn drop the request body");
        assertTrue(body.get().contains("Tujhko"), body.get());
    }

    // ---- saveScript / findScript

    @Test
    void savesUnderProjectFolderAsProjectSongIdDashSongName() throws IOException {
        String path = service.saveScript(7, "  Namaste RagMala!  ");

        assertEquals("1-Morning Show/7-Tujhko.txt", path);
        assertEquals("Namaste RagMala!" + System.lineSeparator(), Files.readString(scriptDir.resolve(path)));
    }

    @Test
    void unsafeCharactersInNamesAreReplaced() {
        when(projectService.findProjectSong(8))
                .thenReturn(new ProjectSongRef(8, 2, "Late: Show/2026", "Jaan Se Guzarte Hain?", "Dhurandhar"));

        assertEquals("2-Late_ Show_2026/8-Jaan Se Guzarte Hain_.txt", service.saveScript(8, "Hi"));
    }

    @Test
    void sameSongNameInTwoProjectsGetsSeparateFiles() {
        when(projectService.findProjectSong(8)).thenReturn(new ProjectSongRef(8, 2, "Evening", "Tujhko", "Cocktail 2"));

        String first = service.saveScript(7, "morning");
        String second = service.saveScript(8, "evening");

        assertEquals("1-Morning Show/7-Tujhko.txt", first);
        assertEquals("2-Evening/8-Tujhko.txt", second);
        assertEquals(Optional.of("morning"), service.findScript(7));
        assertEquals(Optional.of("evening"), service.findScript(8));
    }

    @Test
    void savingAgainReplacesTheEarlierScript() throws IOException {
        service.saveScript(7, "first");
        String path = service.saveScript(7, "second");

        assertEquals("second" + System.lineSeparator(), Files.readString(scriptDir.resolve(path)));
        try (Stream<Path> files = Files.list(scriptDir.resolve("1-Morning Show"))) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void findScriptReturnsSavedScriptOrEmpty() {
        assertEquals(Optional.empty(), service.findScript(7));

        service.saveScript(7, "Namaste");

        assertEquals(Optional.of("Namaste"), service.findScript(7));
    }

    @Test
    void unknownProjectSongIsNotFoundAndNothingIsWritten() {
        ResponseStatusException save = assertThrows(ResponseStatusException.class, () -> service.saveScript(99, "x"));
        ResponseStatusException find = assertThrows(ResponseStatusException.class, () -> service.findScript(99));

        assertEquals(HttpStatus.NOT_FOUND, save.getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, find.getStatusCode());
        assertFalse(Files.exists(scriptDir));
    }

    @Test
    void projectNameCannotEscapeTheScriptFolder() {
        when(projectService.findProjectSong(9))
                .thenReturn(new ProjectSongRef(9, 3, "../../etc", "../passwd", "x"));

        String path = service.saveScript(9, "x");

        // the slashes become underscores, so the names stay one folder and one file inside the script folder
        assertEquals("3-.._.._etc/9-.._passwd.txt", path);
        assertEquals(scriptDir.resolve("3-.._.._etc"), scriptDir.resolve(path).normalize().getParent());
    }

    @Test
    void emptyOrTooLongScriptIsRejected() {
        for (String script : new String[] {"", "   ", null, "x".repeat(5001)}) {
            ResponseStatusException e = assertThrows(ResponseStatusException.class,
                    () -> service.saveScript(7, script));
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        }
    }

    @Test
    void safeNameCannotProducePathSeparatorsOrHiddenFiles() {
        assertEquals("_.._etc_passwd", ScriptServiceImpl.safeName("/../etc/passwd"));
        assertEquals("hidden", ScriptServiceImpl.safeName("...hidden"));
        assertEquals("untitled", ScriptServiceImpl.safeName("..."));
        assertEquals("गाना", ScriptServiceImpl.safeName(" गाना "));
        assertEquals(100, ScriptServiceImpl.safeName("a".repeat(300)).length());
    }
}
