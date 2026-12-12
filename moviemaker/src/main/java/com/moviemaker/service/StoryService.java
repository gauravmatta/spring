package com.moviemaker.service;

import com.moviemaker.dto.Story;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface StoryService {

    /**
     * Starts a new story.
     *
     * @throws com.moviemaker.exception.ConflictException if the title is already taken (case-insensitive)
     */
    Story create(String title, String synopsis);

    /** All stories, newest first. */
    List<Story> list();

    /** Number of characters per story id. Stories without characters are absent. */
    Map<UUID, Long> countCharactersByStory();

    /**
     * @throws com.moviemaker.exception.NotFoundException if there is no such story
     */
    Story getWithCharacters(UUID id);
}
