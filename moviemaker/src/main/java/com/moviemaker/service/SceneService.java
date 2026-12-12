package com.moviemaker.service;

import com.moviemaker.dto.DialogueLine;
import com.moviemaker.dto.Scene;

import java.util.List;
import java.util.UUID;

/**
 * Scenes of a story. Rendering a scene into video takes a long time (Wan 2.2 on a laptop GPU), so
 * {@link #render} only queues it; progress is reported through the scene's status fields.
 */
public interface SceneService {

    /** All scenes of a story in index order. */
    List<Scene> list(UUID storyId);

    /**
     * @param characterIds sprites in the scene, left to right; each must belong to the story and have a sprite
     * @param dialogue spoken lines in order; each speaker must be one of the scene's characters. Empty for a silent scene
     * @throws com.moviemaker.exception.ConflictException if the story already has a scene with that index
     */
    Scene create(UUID storyId, int sceneIndex, String description, int durationSeconds, List<UUID> characterIds,
                 List<DialogueLine> dialogue);

    /** Edits a scene. A scene that is queued or rendering can't be edited until it finishes or is cancelled. */
    Scene update(UUID sceneId, int sceneIndex, String description, int durationSeconds, List<UUID> characterIds,
                 List<DialogueLine> dialogue);

    /** Queues the scene for rendering to {@code stories/{Story Title}/scenes/}. */
    Scene render(UUID sceneId);

    /** Stops a queued or running render. */
    Scene cancel(UUID sceneId);

    /** Removes the scene and its video file. */
    void delete(UUID sceneId);

    /**
     * @throws com.moviemaker.exception.NotFoundException if there is no such scene
     */
    Scene get(UUID sceneId);
}
