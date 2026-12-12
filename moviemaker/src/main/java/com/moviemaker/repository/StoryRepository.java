package com.moviemaker.repository;

import com.moviemaker.dto.Story;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StoryRepository extends JpaRepository<Story, UUID> {

    boolean existsByTitleIgnoreCase(String title);

    List<Story> findAllByOrderByCreatedAtDesc();

    @EntityGraph(attributePaths = "characters")
    Optional<Story> findWithCharactersById(UUID id);

    @Query("select new com.moviemaker.repository.StoryRepository$CharacterCount(c.story.id, count(c)) "
            + "from StoryCharacter c group by c.story.id")
    List<CharacterCount> countCharactersByStory();

    record CharacterCount(UUID storyId, long count) {
    }
}
