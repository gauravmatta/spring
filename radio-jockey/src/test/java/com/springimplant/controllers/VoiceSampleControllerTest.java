package com.springimplant.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.dtos.VoiceSampleInfo;
import com.springimplant.service.VoiceSampleService;

@WebMvcTest(VoiceSampleController.class)
class VoiceSampleControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private VoiceSampleService voiceSampleService;

    @Test
    void uploadReturnsCreatedWithStoredSample() throws Exception {
        when(voiceSampleService.store(any()))
                .thenReturn(new VoiceSampleInfo("deep.mp3", 3, Instant.parse("2026-12-29T16:13:42Z")));

        mockMvc.perform(multipart("/api/voice-samples")
                        .file(new MockMultipartFile("file", "deep.mp3", "audio/mpeg", new byte[] {1, 2, 3})))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.filename").value("deep.mp3"))
                .andExpect(jsonPath("$.size").value(3));
    }

    @Test
    void missingFilePartIsBadRequest() throws Exception {
        mockMvc.perform(multipart("/api/voice-samples")).andExpect(status().isBadRequest());
    }

    @Test
    void unsupportedTypeIsRejected() throws Exception {
        when(voiceSampleService.store(any()))
                .thenThrow(new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported file type"));

        mockMvc.perform(multipart("/api/voice-samples")
                        .file(new MockMultipartFile("file", "a.txt", "text/plain", new byte[] {1})))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void listReturnsSamples() throws Exception {
        when(voiceSampleService.list()).thenReturn(List.of(
                new VoiceSampleInfo("deep.mp3", 3, Instant.parse("2026-12-29T16:13:42Z"))));

        mockMvc.perform(get("/api/voice-samples"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].filename").value("deep.mp3"))
                .andExpect(jsonPath("$[0].size").value(3));
    }

    @Test
    void getStreamsWithContentType() throws Exception {
        when(voiceSampleService.load("a.mp3")).thenReturn(new ByteArrayResource(new byte[] {1, 2}) {
            @Override
            public String getFilename() {
                return "a.mp3";
            }
        });

        mockMvc.perform(get("/api/voice-samples/a.mp3"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "audio/mpeg"))
                .andExpect(content().bytes(new byte[] {1, 2}));
    }

    @Test
    void getMissingSampleIsNotFound() throws Exception {
        when(voiceSampleService.load("nope.mp3"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "not found"));

        mockMvc.perform(get("/api/voice-samples/nope.mp3")).andExpect(status().isNotFound());
    }
}
