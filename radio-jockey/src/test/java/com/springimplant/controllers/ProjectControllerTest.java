package com.springimplant.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.dtos.ProjectResponse;
import com.springimplant.dtos.ProjectSongResponse;
import com.springimplant.service.ProjectService;

@WebMvcTest(ProjectController.class)
class ProjectControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProjectService projectService;

    @Test
    void createReturnsCreatedProject() throws Exception {
        when(projectService.create("Morning Show", "Weekday 7am"))
                .thenReturn(new ProjectResponse(1, "Morning Show", "Weekday 7am", null, null, null, OffsetDateTime.now()));

        mockMvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Morning Show\",\"description\":\"Weekday 7am\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value("Morning Show"));
    }

    @Test
    void createWithBlankNameIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  \"}"))
                .andExpect(status().isBadRequest());

        verify(projectService, never()).create(any(), any());
    }

    @Test
    void createWithTooLongNameIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + "x".repeat(101) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createWithDuplicateNameIsConflict() throws Exception {
        when(projectService.create(any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "already exists"));

        mockMvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Morning Show\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void listReturnsProjects() throws Exception {
        when(projectService.findAll()).thenReturn(List.of(
                new ProjectResponse(2, "B", null, null, null, null, OffsetDateTime.now()),
                new ProjectResponse(1, "A", "first", null, null, null, OffsetDateTime.now())));

        mockMvc.perform(get("/api/projects"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("B"));
    }

    @Test
    void updateSpeechesReturnsUpdatedProject() throws Exception {
        when(projectService.updateSpeeches(1, "Hello", "Bye"))
                .thenReturn(new ProjectResponse(1, "A", null, "Hello", "Bye", null, OffsetDateTime.now()));

        mockMvc.perform(put("/api/projects/1/speeches").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"opening\":\"Hello\",\"closing\":\"Bye\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.opening").value("Hello"))
                .andExpect(jsonPath("$.closing").value("Bye"));
    }

    @Test
    void updateSpeechesOfMissingProjectIsNotFound() throws Exception {
        when(projectService.updateSpeeches(9, null, null))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "missing"));

        mockMvc.perform(put("/api/projects/9/speeches").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void updateVoiceReturnsUpdatedProject() throws Exception {
        when(projectService.updateVoice(1, "Voice_1.mp3"))
                .thenReturn(new ProjectResponse(1, "A", null, null, null, "Voice_1.mp3", OffsetDateTime.now()));

        mockMvc.perform(put("/api/projects/1/voice").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"voice\":\"Voice_1.mp3\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.voice").value("Voice_1.mp3"));
    }

    @Test
    void updateVoiceWithUnknownSampleIsBadRequest() throws Exception {
        when(projectService.updateVoice(1, "nope.mp3"))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Voice sample not found: nope.mp3"));

        mockMvc.perform(put("/api/projects/1/voice").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"voice\":\"nope.mp3\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void updateVoiceOfMissingProjectIsNotFound() throws Exception {
        when(projectService.updateVoice(9, null))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "missing"));

        mockMvc.perform(put("/api/projects/9/voice").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void tooLongSpeechIsBadRequest() throws Exception {
        mockMvc.perform(put("/api/projects/1/speeches").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"opening\":\"" + "x".repeat(5001) + "\"}"))
                .andExpect(status().isBadRequest());

        verify(projectService, never()).updateSpeeches(org.mockito.ArgumentMatchers.anyLong(), any(), any());
    }

    @Test
    void listSongsReturnsProjectSongs() throws Exception {
        when(projectService.findSongs(1)).thenReturn(List.of(new ProjectSongResponse(11, 5, "Tum Hi Ho", "Aashiqui 2", "Saved script")));

        mockMvc.perform(get("/api/projects/1/songs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(11))
                .andExpect(jsonPath("$[0].songId").value(5))
                .andExpect(jsonPath("$[0].name").value("Tum Hi Ho"))
                .andExpect(jsonPath("$[0].movie").value("Aashiqui 2"))
                .andExpect(jsonPath("$[0].script").value("Saved script"));
    }

    @Test
    void listSongsOfMissingProjectIsNotFound() throws Exception {
        when(projectService.findSongs(9)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "missing"));

        mockMvc.perform(get("/api/projects/9/songs")).andExpect(status().isNotFound());
    }

    @Test
    void addSongsReturnsUpdatedSongs() throws Exception {
        when(projectService.addSongs(1, List.of(5L, 6L))).thenReturn(List.of(
                new ProjectSongResponse(11, 5, "Tum Hi Ho", "Aashiqui 2", null),
                new ProjectSongResponse(12, 6, "Kabira", "Yeh Jawaani Hai Deewani", null)));

        mockMvc.perform(post("/api/projects/1/songs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"songIds\":[5,6]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void addSongsWithEmptyListIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/projects/1/songs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"songIds\":[]}"))
                .andExpect(status().isBadRequest());

        verify(projectService, never()).addSongs(org.mockito.ArgumentMatchers.anyLong(), any());
    }
}
