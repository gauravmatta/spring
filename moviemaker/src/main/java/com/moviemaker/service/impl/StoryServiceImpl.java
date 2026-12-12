package com.moviemaker.service.impl;

import com.moviemaker.dto.Story;
import com.moviemaker.exception.ConflictException;
import com.moviemaker.exception.NotFoundException;
import com.moviemaker.repository.StoryRepository;
import com.moviemaker.service.StoryService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class StoryServiceImpl implements StoryService {

    private final StoryRepository stories;

    public StoryServiceImpl(StoryRepository stories) {
        this.stories = stories;
    }

    @Override
    @Transactional
    public Story create(String title, String synopsis) {
        String cleanTitle = title.strip();
        if (stories.existsByTitleIgnoreCase(cleanTitle)) {
            throw duplicateTitle(cleanTitle);
        }
        try {
            return stories.saveAndFlush(new Story(cleanTitle, blankToNull(synopsis)));
        } catch (DataIntegrityViolationException e) {
            // Lost a race with a concurrent create; the unique index is the source of truth
            throw duplicateTitle(cleanTitle);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Story> list() {
        return stories.findAllByOrderByCreatedAtDesc();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Long> countCharactersByStory() {
        return stories.countCharactersByStory().stream()
                .collect(Collectors.toMap(StoryRepository.CharacterCount::storyId,
                        StoryRepository.CharacterCount::count));
    }

    @Override
    @Transactional(readOnly = true)
    public Story getWithCharacters(UUID id) {
        return stories.findWithCharactersById(id)
                .orElseThrow(() -> new NotFoundException("Story " + id + " not found"));
    }

    private static ConflictException duplicateTitle(String title) {
        return new ConflictException("A story titled \"" + title + "\" already exists. Pick a unique title.");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
