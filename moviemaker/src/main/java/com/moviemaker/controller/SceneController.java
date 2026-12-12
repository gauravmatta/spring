package com.moviemaker.controller;

import com.moviemaker.dto.DialogueLine;
import com.moviemaker.dto.Scene;
import com.moviemaker.dto.SceneView;
import com.moviemaker.service.SceneService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class SceneController {

    private final SceneService sceneService;

    public SceneController(SceneService sceneService) {
        this.sceneService = sceneService;
    }

    @GetMapping("/stories/{storyId}/scenes")
    public List<SceneView> list(@PathVariable UUID storyId) {
        return sceneService.list(storyId).stream().map(SceneView::of).toList();
    }

    @PostMapping("/stories/{storyId}/scenes")
    @ResponseStatus(HttpStatus.CREATED)
    public SceneView create(@PathVariable UUID storyId, @Valid @RequestBody SceneRequest req) {
        return SceneView.of(sceneService.create(storyId, req.sceneIndex(), req.description(),
                req.durationSeconds(), req.characterIds(), req.dialogueOrEmpty()));
    }

    @PutMapping("/scenes/{id}")
    public SceneView update(@PathVariable UUID id, @Valid @RequestBody SceneRequest req) {
        return SceneView.of(sceneService.update(id, req.sceneIndex(), req.description(),
                req.durationSeconds(), req.characterIds(), req.dialogueOrEmpty()));
    }

    @GetMapping("/scenes/{id}")
    public SceneView get(@PathVariable UUID id) {
        return SceneView.of(sceneService.get(id));
    }

    /** Queues the scene for video rendering. Poll {@code GET /api/scenes/{id}} for progress. */
    @PostMapping("/scenes/{id}/render")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SceneView render(@PathVariable UUID id) {
        return SceneView.of(sceneService.render(id));
    }

    @PostMapping("/scenes/{id}/cancel")
    public SceneView cancel(@PathVariable UUID id) {
        return SceneView.of(sceneService.cancel(id));
    }

    @DeleteMapping("/scenes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        sceneService.delete(id);
    }

    public record SceneRequest(
            @Min(1) @Max(999) int sceneIndex,
            @NotBlank @Size(max = 4000) String description,
            @Min(Scene.MIN_SECONDS) @Max(Scene.MAX_SECONDS) int durationSeconds,
            @NotEmpty @Size(max = 8) List<UUID> characterIds,
            @Size(max = DialogueLine.MAX_LINES) List<@Valid SpokenLine> dialogue) {

        List<DialogueLine> dialogueOrEmpty() {
            return dialogue == null ? List.of()
                    : dialogue.stream().map(d -> new DialogueLine(d.characterId(), d.text().strip())).toList();
        }
    }

    public record SpokenLine(
            @NotNull UUID characterId,
            @NotBlank @Size(max = DialogueLine.MAX_LENGTH) String text) {
    }
}
