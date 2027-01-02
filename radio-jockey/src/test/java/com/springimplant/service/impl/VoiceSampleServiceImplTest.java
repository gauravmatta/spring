package com.springimplant.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.dtos.VoiceSampleInfo;

class VoiceSampleServiceImplTest {

    @TempDir
    Path tempDir;

    private static MockMultipartFile audio(String name) {
        return new MockMultipartFile("file", name, "audio/mpeg", new byte[] {1, 2, 3});
    }

    @Test
    void storesFileKeepingItsName() throws IOException {
        Path dir = tempDir.resolve("voices");
        VoiceSampleInfo info = new VoiceSampleServiceImpl(dir.toString()).store(audio("Deep Voice.MP3"));

        assertEquals("Deep Voice.mp3", info.filename());
        assertEquals(3, info.size());
        assertTrue(Files.exists(dir.resolve(info.filename())));
    }

    @Test
    void sameNameIsNotOverwritten() throws IOException {
        VoiceSampleServiceImpl service = new VoiceSampleServiceImpl(tempDir.toString());

        assertEquals("a.wav", service.store(audio("a.wav")).filename());
        assertEquals("a (1).wav", service.store(audio("a.wav")).filename());
        assertEquals("a (2).wav", service.store(audio("a.wav")).filename());
        try (var files = Files.list(tempDir)) {
            assertEquals(3, files.count());
        }
    }

    @Test
    void pathTraversalInNameCannotEscapeFolder() {
        Path dir = tempDir.resolve("voices");
        VoiceSampleInfo info = new VoiceSampleServiceImpl(dir.toString()).store(audio("../../x.mp3"));

        assertEquals("x.mp3", info.filename());
        assertTrue(Files.exists(dir.resolve("x.mp3")));
        assertTrue(Files.notExists(tempDir.resolve("x.mp3")));
    }

    @Test
    void unsafeCharactersAreReplaced() {
        VoiceSampleInfo info = new VoiceSampleServiceImpl(tempDir.toString()).store(audio("a<b>:c?.mp3"));

        assertEquals("a_b__c_.mp3", info.filename());
    }

    @Test
    void rejectsNonAudioAndEmptyFiles() {
        VoiceSampleServiceImpl service = new VoiceSampleServiceImpl(tempDir.toString());

        ResponseStatusException type = assertThrows(ResponseStatusException.class,
                () -> service.store(new MockMultipartFile("file", "evil.jsp", "text/plain", new byte[] {1})));
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, type.getStatusCode());
        assertThrows(ResponseStatusException.class,
                () -> service.store(new MockMultipartFile("file", "a.mp3", "audio/mpeg", new byte[0])));
    }

    @Test
    void listReturnsOnlyAudioNewestFirst() throws IOException {
        Files.write(tempDir.resolve("old.mp3"), new byte[] {1});
        Files.write(tempDir.resolve("new.wav"), new byte[] {1, 2});
        Files.writeString(tempDir.resolve(".gitkeep"), "");
        Files.writeString(tempDir.resolve("notes.txt"), "ignored");
        Files.setLastModifiedTime(tempDir.resolve("old.mp3"), FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));
        Files.setLastModifiedTime(tempDir.resolve("new.wav"), FileTime.from(Instant.parse("2026-02-01T00:00:00Z")));

        assertEquals(List.of(
                new VoiceSampleInfo("new.wav", 2, Instant.parse("2026-02-01T00:00:00Z")),
                new VoiceSampleInfo("old.mp3", 1, Instant.parse("2026-01-01T00:00:00Z"))),
                new VoiceSampleServiceImpl(tempDir.toString()).list());
    }

    @Test
    void listIsEmptyWhenFolderMissing() {
        assertEquals(List.of(), new VoiceSampleServiceImpl(tempDir.resolve("missing").toString()).list());
    }

    @Test
    void loadCannotReadOutsideFolder() throws IOException {
        Path dir = Files.createDirectory(tempDir.resolve("voices"));
        Files.write(tempDir.resolve("secret.mp3"), new byte[] {1});
        VoiceSampleServiceImpl service = new VoiceSampleServiceImpl(dir.toString());

        for (String name : List.of("../secret.mp3", "/etc/passwd.mp3", ".gitkeep", "missing.mp3")) {
            ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.load(name), name);
            assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode(), name);
        }
    }

    @Test
    void loadReturnsStoredFile() throws IOException {
        Files.write(tempDir.resolve("a.mp3"), new byte[] {7, 8});

        assertEquals(2, new VoiceSampleServiceImpl(tempDir.toString()).load("a.mp3").contentLength());
    }
}
