package com.springimplant.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.dtos.FileType;
import com.springimplant.dtos.SongEntry;
import com.springimplant.dtos.SongListContent;
import com.springimplant.dtos.StoredFileInfo;
import com.springimplant.dtos.SongListUploadResponse;
import com.springimplant.dtos.SongUploadResponse;

class FileStorageServiceImplTest {

    @TempDir
    Path tempDir;

    @Test
    void storesFileUnderTimestampNameKeepingExtension() throws IOException {
        FileStorageServiceImpl service = new FileStorageServiceImpl(tempDir.resolve("playlist").toString());
        byte[] bytes = "audio".getBytes();

        SongUploadResponse response = service.storeSong(
                new MockMultipartFile("file", "My Song.MP3", "audio/mpeg", bytes));

        assertEquals("My Song.MP3", response.originalFilename());
        assertTrue(response.storedFilename().endsWith(".mp3"));
        assertTrue(response.storedFilename().matches("\\d{8}-\\d{6}-\\d{3}\\.mp3"));
        assertEquals(bytes.length, response.size());
        assertEquals("audio", Files.readString(tempDir.resolve("playlist").resolve(response.storedFilename())));
    }

    @Test
    void rapidUploadsGetDistinctNamesAndNothingIsOverwritten() throws IOException {
        FileStorageServiceImpl service = new FileStorageServiceImpl(tempDir.toString());
        MockMultipartFile file = new MockMultipartFile("file", "a.wav", "audio/wav", new byte[] {1});

        Set<String> names = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            names.add(service.storeSong(file).storedFilename());
        }

        assertEquals(50, names.size());
        try (var files = Files.list(tempDir)) {
            assertEquals(50, files.count());
        }
    }

    @Test
    void rejectsNonAudioExtension() {
        FileStorageServiceImpl service = new FileStorageServiceImpl(tempDir.toString());

        assertThrows(ResponseStatusException.class, () -> service.storeSong(
                new MockMultipartFile("file", "evil.jsp", "text/plain", new byte[] {1})));
    }

    @Test
    void pathTraversalInNameCannotEscapeDirectory() throws IOException {
        Path dir = tempDir.resolve("playlist");
        FileStorageServiceImpl service = new FileStorageServiceImpl(dir.toString());

        SongUploadResponse response = service.storeSong(
                new MockMultipartFile("file", "../../x.mp3", "audio/mpeg", new byte[] {1}));

        assertTrue(Files.exists(dir.resolve(response.storedFilename())));
    }

    @Test
    void rejectsEmptyFile() {
        FileStorageServiceImpl service = new FileStorageServiceImpl(tempDir.toString());

        assertThrows(ResponseStatusException.class, () -> service.storeSong(
                new MockMultipartFile("file", "a.mp3", "audio/mpeg", new byte[0])));
    }

    @Test
    void storesSongListAndReturnsParsedEntries() throws IOException {
        Path dir = tempDir.resolve("playlist");
        FileStorageServiceImpl service = new FileStorageServiceImpl(dir.toString());
        String csv = "Tum Hi Ho-Aashiqui 2,Kal Ho Naa Ho-Kal Ho Naa Ho\nbroken";

        SongListUploadResponse response = service.storeSongList(
                new MockMultipartFile("file", "songs.CSV", "text/csv", csv.getBytes()));

        assertEquals(List.of(new SongEntry("Tum Hi Ho", "Aashiqui 2"),
                new SongEntry("Kal Ho Naa Ho", "Kal Ho Naa Ho")), response.songs());
        assertEquals(List.of("broken"), response.invalidEntries());
        assertTrue(response.storedFilename().endsWith(".csv"));
        assertEquals(csv, Files.readString(dir.resolve(response.storedFilename())));
    }

    @Test
    void rejectsSongListWithoutValidEntriesAndStoresNothing() {
        Path dir = tempDir.resolve("playlist");
        FileStorageServiceImpl service = new FileStorageServiceImpl(dir.toString());

        assertThrows(ResponseStatusException.class, () -> service.storeSongList(
                new MockMultipartFile("file", "songs.csv", "text/csv", "no separator here".getBytes())));
        assertTrue(Files.notExists(dir));
    }

    @Test
    void rejectsSongListWithWrongExtension() {
        FileStorageServiceImpl service = new FileStorageServiceImpl(tempDir.toString());

        assertThrows(ResponseStatusException.class, () -> service.storeSongList(
                new MockMultipartFile("file", "songs.txt", "text/plain", "a-b".getBytes())));
    }

    @Test
    void listFilesReturnsSupportedFilesNewestFirst() throws IOException {
        Files.writeString(tempDir.resolve("old.csv"), "A-B");
        Files.write(tempDir.resolve("new.mp3"), new byte[] {1, 2, 3});
        Files.writeString(tempDir.resolve(".gitkeep"), "");
        Files.writeString(tempDir.resolve("notes.txt"), "ignored");
        Files.setLastModifiedTime(tempDir.resolve("old.csv"), FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));
        Files.setLastModifiedTime(tempDir.resolve("new.mp3"), FileTime.from(Instant.parse("2026-02-01T00:00:00Z")));

        List<StoredFileInfo> files = new FileStorageServiceImpl(tempDir.toString()).listFiles();

        assertEquals(List.of(
                new StoredFileInfo("new.mp3", FileType.AUDIO, 3, Instant.parse("2026-02-01T00:00:00Z")),
                new StoredFileInfo("old.csv", FileType.SONG_LIST, 3, Instant.parse("2026-01-01T00:00:00Z"))),
                files);
    }

    @Test
    void listFilesIsEmptyWhenFolderMissing() {
        assertEquals(List.of(), new FileStorageServiceImpl(tempDir.resolve("missing").toString()).listFiles());
    }

    @Test
    void readSongListParsesStoredFileAndSkipsHeader() throws IOException {
        Files.writeString(tempDir.resolve("list.csv"), "songname-movie-name\nTujhko-Cocktail 2\nbroken\n");

        SongListContent content = new FileStorageServiceImpl(tempDir.toString()).readSongList("list.csv");

        assertEquals(List.of(new SongEntry("Tujhko", "Cocktail 2")), content.songs());
        assertEquals(List.of("broken"), content.invalidEntries());
    }

    @Test
    void readSongListRejectsAudioFile() throws IOException {
        Files.write(tempDir.resolve("a.mp3"), new byte[] {1});

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> new FileStorageServiceImpl(tempDir.toString()).readSongList("a.mp3"));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    @Test
    void cannotReadOutsidePlaylistFolder() throws IOException {
        Path dir = Files.createDirectory(tempDir.resolve("playlist"));
        Files.writeString(tempDir.resolve("secret.csv"), "Secret-Data");
        FileStorageServiceImpl service = new FileStorageServiceImpl(dir.toString());

        for (String name : List.of("../secret.csv", "..%2Fsecret.csv", "/etc/passwd.csv", ".gitkeep", "missing.csv")) {
            ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.loadFile(name), name);
            assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode(), name);
            assertThrows(ResponseStatusException.class, () -> service.readSongList(name), name);
        }
    }

    @Test
    void loadFileReturnsStoredFile() throws IOException {
        Files.write(tempDir.resolve("a.mp3"), new byte[] {7, 8});

        assertEquals(2, new FileStorageServiceImpl(tempDir.toString()).loadFile("a.mp3").contentLength());
    }
}
