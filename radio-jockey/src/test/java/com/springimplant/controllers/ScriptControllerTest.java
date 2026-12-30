package com.springimplant.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.service.ScriptService;

@WebMvcTest(ScriptController.class)
class ScriptControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ScriptService scriptService;

    @Test
    void generateReturnsScript() throws Exception {
        when(scriptService.getInformation("Tujhko", "Cocktail 2")).thenReturn("Namaste RagMala!");

        mockMvc.perform(post("/api/scripts/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"song\":\"Tujhko\",\"movie\":\"Cocktail 2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.script").value("Namaste RagMala!"));
    }

    @Test
    void generateWithBlankSongIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/scripts/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"song\":\" \",\"movie\":\"Cocktail 2\"}"))
                .andExpect(status().isBadRequest());

        verify(scriptService, never()).getInformation(any(), any());
    }

    @Test
    void generateSurfacesAiServiceFailure() throws Exception {
        when(scriptService.getInformation(any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Run: ollama pull gemma4:12b"));

        mockMvc.perform(post("/api/scripts/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"song\":\"A\",\"movie\":\"B\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void saveReturnsCreatedWithPath() throws Exception {
        when(scriptService.saveScript(7, "Hello")).thenReturn("1-Morning Show/7-Tujhko.txt");

        mockMvc.perform(post("/api/scripts/save").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectSongId\":7,\"script\":\"Hello\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.path").value("1-Morning Show/7-Tujhko.txt"));
    }

    @Test
    void saveWithoutScriptIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/scripts/save").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectSongId\":7,\"script\":\"\"}"))
                .andExpect(status().isBadRequest());

        verify(scriptService, never()).saveScript(anyLong(), any());
    }

    @Test
    void saveWithoutProjectSongIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/scripts/save").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"script\":\"Hello\"}"))
                .andExpect(status().isBadRequest());

        verify(scriptService, never()).saveScript(anyLong(), any());
    }

    @Test
    void saveForUnknownProjectSongIsNotFound() throws Exception {
        when(scriptService.saveScript(99, "Hello")).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "missing"));

        mockMvc.perform(post("/api/scripts/save").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectSongId\":99,\"script\":\"Hello\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void findReturnsSavedScriptOr404() throws Exception {
        when(scriptService.findScript(7)).thenReturn(Optional.of("Saved"));
        when(scriptService.findScript(8)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/scripts").param("projectSongId", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.script").value("Saved"));
        mockMvc.perform(get("/api/scripts").param("projectSongId", "8"))
                .andExpect(status().isNotFound());
    }
}
