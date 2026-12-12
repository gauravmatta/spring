package com.moviemaker.repository;

import com.moviemaker.dto.StoryCharacter;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface StoryCharacterRepository extends JpaRepository<StoryCharacter, UUID> {

    boolean existsByStoryIdAndNameIgnoreCase(UUID storyId, String name);

    /** Loads the story too, so its title is usable outside a transaction (it names the media folder). */
    @EntityGraph(attributePaths = "story")
    Optional<StoryCharacter> findWithStoryById(UUID id);
}
