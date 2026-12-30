package com.springimplant.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.dtos.FileType;
import com.springimplant.dtos.SongEntry;
import com.springimplant.dtos.SongListContent;
import com.springimplant.dtos.StoredFileInfo;
import com.springimplant.dtos.SongListUploadResponse;
import com.springimplant.dtos.SongUploadResponse;
import com.springimplant.service.FileStorageService;
import com.springimplant.service.SongService;

@WebMvcTest(FileController.class)
class FileControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FileStorageService fileStorageService;

    @MockitoBean
    private SongService songService;

    @Test
    void uploadReturnsCreatedWithStoredName() throws Exception {
        when(fileStorageService.storeSong(any()))
                .thenReturn(new SongUploadResponse("song.mp3", "abc.mp3", 3, "audio/mpeg"));

        mockMvc.perform(multipart("/api/files/upload")
                        .file(new MockMultipartFile("file", "song.mp3", "audio/mpeg", new byte[] {1, 2, 3})))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.storedFilename").value("abc.mp3"))
                .andExpect(jsonPath("$.originalFilename").value("song.mp3"));
    }

    @Test
    void missingFilePartIsBadRequest() throws Exception {
        mockMvc.perform(multipart("/api/files/upload"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void uploadSongListReturnsParsedSongs() throws Exception {
        when(fileStorageService.storeSongList(any())).thenReturn(new SongListUploadResponse(
                "songs.csv", "abc.csv", List.of(new SongEntry("Tum Hi Ho", "Aashiqui 2")), List.of()));

        mockMvc.perform(multipart("/api/files/upload-song-list")
                        .file(new MockMultipartFile("file", "songs.csv", "text/csv", "Tum Hi Ho-Aashiqui 2".getBytes())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.storedFilename").value("abc.csv"))
                .andExpect(jsonPath("$.songs[0].song").value("Tum Hi Ho"))
                .andExpect(jsonPath("$.songs[0].movie").value("Aashiqui 2"));

        verify(songService).saveAll(List.of(new SongEntry("Tum Hi Ho", "Aashiqui 2")));
    }

    @Test
    void rejectedSongListIsNotSavedToDatabase() throws Exception {
        when(fileStorageService.storeSongList(any()))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "No valid Song-Movie entries found"));

        mockMvc.perform(multipart("/api/files/upload-song-list")
                        .file(new MockMultipartFile("file", "songs.csv", "text/csv", "junk".getBytes())))
                .andExpect(status().isBadRequest());

        verify(songService, never()).saveAll(any());
    }

    @Test
    void listFilesReturnsStoredFiles() throws Exception {
        when(fileStorageService.listFiles()).thenReturn(List.of(
                new StoredFileInfo("20261229-214342-702.csv", FileType.SONG_LIST, 636, Instant.parse("2026-12-29T16:13:42Z"))));

        mockMvc.perform(get("/api/files"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].filename").value("20261229-214342-702.csv"))
                .andExpect(jsonPath("$[0].type").value("SONG_LIST"))
                .andExpect(jsonPath("$[0].size").value(636));
    }

    @Test
    void readSongListReturnsParsedSongs() throws Exception {
        when(fileStorageService.readSongList("a.csv")).thenReturn(
                new SongListContent("a.csv", List.of(new SongEntry("Tujhko", "Cocktail 2")), List.of()));

        mockMvc.perform(get("/api/files/a.csv/songs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.songs[0].song").value("Tujhko"))
                .andExpect(jsonPath("$.songs[0].movie").value("Cocktail 2"));
    }

    @Test
    void getFileStreamsWithContentType() throws Exception {
        when(fileStorageService.loadFile("a.mp3")).thenReturn(new ByteArrayResource(new byte[] {1, 2}) {
            @Override
            public String getFilename() {
                return "a.mp3";
            }
        });

        mockMvc.perform(get("/api/files/a.mp3"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "audio/mpeg"))
                .andExpect(content().bytes(new byte[] {1, 2}));
    }

    @Test
    void getMissingFileIsNotFound() throws Exception {
        when(fileStorageService.loadFile("nope.mp3"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));

        mockMvc.perform(get("/api/files/nope.mp3")).andExpect(status().isNotFound());
    }
}
