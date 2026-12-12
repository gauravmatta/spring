package com.moviemaker.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A scene as the frontend sees it. The video is exposed as a URL, never as a disk path. */
public record SceneView(UUID id, int sceneIndex, String description, int durationSeconds,
                        List<UUID> characterIds, List<DialogueLine> dialogue, SceneStatus status, int progressDone, int progressTotal,
                        String statusMessage, String videoUrl, Instant renderStartedAt, Instant renderEndedAt) {

    public static SceneView of(Scene s) {
        String videoUrl = s.getVideoPath() == null ? null
                : "/media/scenes/" + s.getId() + "/video?v=" + s.getUpdatedAt().toEpochMilli();
        return new SceneView(s.getId(), s.getSceneIndex(), s.getDescription(), s.getDurationSeconds(),
                s.getCharacters().stream().map(StoryCharacter::getId).toList(),
                List.copyOf(s.getDialogue()),
                s.getStatus(), s.getProgressDone(), s.getProgressTotal(), s.getStatusMessage(), videoUrl,
                s.getRenderStartedAt(), s.getRenderEndedAt());
    }
}
