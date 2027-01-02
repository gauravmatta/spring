package com.springimplant.controllers;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.springimplant.constants.ScriptConstants;
import com.springimplant.dtos.SaveScriptRequest;
import com.springimplant.dtos.SavedScriptResponse;
import com.springimplant.dtos.ScriptRequest;
import com.springimplant.dtos.ScriptResponse;
import com.springimplant.dtos.SegmentScriptRequest;
import com.springimplant.service.ScriptService;

import jakarta.validation.Valid;

@RestController
@RequestMapping(ScriptConstants.API_SCRIPTS)
public class ScriptController {

    private final ScriptService scriptService;

    public ScriptController(ScriptService scriptService) {
        this.scriptService = scriptService;
    }

    /** Asks the AI for a draft script. Nothing is saved until the user approves it via {@code /save}. */
    @PostMapping(ScriptConstants.GENERATE_PATH)
    public ScriptResponse generate(@Valid @RequestBody ScriptRequest request) {
        return new ScriptResponse(scriptService.getInformation(request.song(), request.movie()));
    }

    /** Drafts a project's opening or closing speech from its description. Nothing is saved. */
    @PostMapping(ScriptConstants.GENERATE_SEGMENT_PATH)
    public ScriptResponse generateSegment(@Valid @RequestBody SegmentScriptRequest request) {
        return new ScriptResponse(scriptService.generateSegment(request.projectId(), request.kind()));
    }

    @PostMapping(ScriptConstants.SAVE_PATH)
    public ResponseEntity<SavedScriptResponse> save(@Valid @RequestBody SaveScriptRequest request) {
        String path = scriptService.saveScript(request.projectSongId(), request.script());
        return ResponseEntity.status(HttpStatus.CREATED).body(new SavedScriptResponse(path));
    }

    /** Returns the saved script for a project song, or 404 when none has been saved yet. */
    @GetMapping
    public ResponseEntity<ScriptResponse> find(@RequestParam long projectSongId) {
        return scriptService.findScript(projectSongId)
                .map(script -> ResponseEntity.ok(new ScriptResponse(script)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
