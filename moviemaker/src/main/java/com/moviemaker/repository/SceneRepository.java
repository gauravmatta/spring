package com.moviemaker.repository;

import com.moviemaker.dto.Scene;
import com.moviemaker.dto.SceneStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SceneRepository extends JpaRepository<Scene, UUID> {

    @EntityGraph(attributePaths = {"characters", "dialogue"})
    List<Scene> findByStoryIdOrderBySceneIndex(UUID storyId);

    /** Loads everything a render needs, so it can run outside a transaction. */
    @EntityGraph(attributePaths = {"story", "characters", "dialogue"})
    Optional<Scene> findWithDetailsById(UUID id);

    boolean existsByStoryIdAndSceneIndex(UUID storyId, int sceneIndex);

    List<Scene> findByStatusIn(Collection<SceneStatus> statuses);
}
