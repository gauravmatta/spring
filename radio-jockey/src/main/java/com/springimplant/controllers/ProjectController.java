package com.springimplant.controllers;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.springimplant.constants.ProjectConstants;
import com.springimplant.dtos.AddProjectSongsRequest;
import com.springimplant.dtos.CreateProjectRequest;
import com.springimplant.dtos.ProjectResponse;
import com.springimplant.dtos.ProjectSongResponse;
import com.springimplant.dtos.UpdateProjectSpeechesRequest;
import com.springimplant.dtos.UpdateProjectVoiceRequest;
import com.springimplant.service.ProjectService;

import jakarta.validation.Valid;

@RestController
@RequestMapping(ProjectConstants.API_PROJECTS)
public class ProjectController {

    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @PostMapping
    public ResponseEntity<ProjectResponse> create(@Valid @RequestBody CreateProjectRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(projectService.create(request.name(), request.description()));
    }

    @GetMapping
    public List<ProjectResponse> list() {
        return projectService.findAll();
    }

    @PutMapping(ProjectConstants.SPEECHES_PATH)
    public ProjectResponse updateSpeeches(@PathVariable long id,
            @Valid @RequestBody UpdateProjectSpeechesRequest request) {
        return projectService.updateSpeeches(id, request.opening(), request.closing());
    }

    @PutMapping(ProjectConstants.VOICE_PATH)
    public ProjectResponse updateVoice(@PathVariable long id, @Valid @RequestBody UpdateProjectVoiceRequest request) {
        return projectService.updateVoice(id, request.voice());
    }

    @GetMapping(ProjectConstants.SONGS_PATH)
    public List<ProjectSongResponse> listSongs(@PathVariable long id) {
        return projectService.findSongs(id);
    }

    @PostMapping(ProjectConstants.SONGS_PATH)
    public List<ProjectSongResponse> addSongs(@PathVariable long id, @Valid @RequestBody AddProjectSongsRequest request) {
        return projectService.addSongs(id, request.songIds());
    }
}
