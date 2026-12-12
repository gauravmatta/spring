package com.moviemaker.controller;

import com.moviemaker.dto.CharacterView;
import com.moviemaker.dto.Story;
import com.moviemaker.service.StoryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/stories")
public class StoryController {

    private final StoryService storyService;

    public StoryController(StoryService storyService) {
        this.storyService = storyService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StorySummary createStory(@Valid @RequestBody CreateStory req) {
        return StorySummary.of(storyService.create(req.title(), req.synopsis()), 0);
    }

    /** All stories, newest first. Backs the "Stories" menu. */
    @GetMapping
    public List<StorySummary> listStories() {
        Map<UUID, Long> counts = storyService.countCharactersByStory();
        return storyService.list().stream()
                .map(s -> StorySummary.of(s, counts.getOrDefault(s.getId(), 0L)))
                .toList();
    }

    @GetMapping("/{id}")
    public StoryDetail getStory(@PathVariable UUID id) {
        Story s = storyService.getWithCharacters(id);
        return new StoryDetail(s.getId(), s.getTitle(), s.getSynopsis(), s.getCreatedAt(),
                s.getCharacters().stream().map(CharacterView::of).toList());
    }

    public record CreateStory(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 4000) String synopsis) {
    }

    public record StorySummary(UUID id, String title, String synopsis, Instant createdAt, long characterCount) {
        static StorySummary of(Story s, long characterCount) {
            return new StorySummary(s.getId(), s.getTitle(), s.getSynopsis(), s.getCreatedAt(), characterCount);
        }
    }

    public record StoryDetail(UUID id, String title, String synopsis, Instant createdAt,
                              List<CharacterView> characters) {
    }
}
