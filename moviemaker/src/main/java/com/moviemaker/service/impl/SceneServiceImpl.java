package com.moviemaker.service.impl;

import com.moviemaker.ai.AiClient;
import com.moviemaker.ai.AiServiceException;
import com.moviemaker.dto.DialogueLine;
import com.moviemaker.dto.Scene;
import com.moviemaker.dto.SceneStatus;
import com.moviemaker.dto.Story;
import com.moviemaker.dto.StoryCharacter;
import com.moviemaker.exception.ConflictException;
import com.moviemaker.exception.NotFoundException;
import com.moviemaker.repository.SceneRepository;
import com.moviemaker.repository.StoryCharacterRepository;
import com.moviemaker.repository.StoryRepository;
import com.moviemaker.service.SceneService;
import com.moviemaker.storage.MediaStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Scenes are rendered by the AI service as background jobs. This service hands a job over, then a
 * scheduled poller copies the job's progress into Postgres so the UI can show it. The video file itself
 * is written by the AI service straight into {@code stories/{Story Title}/scenes/}.
 */
@Service
public class SceneServiceImpl implements SceneService {

    private static final Logger log = LoggerFactory.getLogger(SceneServiceImpl.class);
    private static final int MAX_CHARACTERS = 8;

    private final StoryRepository stories;
    private final StoryCharacterRepository characters;
    private final SceneRepository scenes;
    private final AiClient ai;
    private final MediaStorage storage;
    private final TransactionTemplate tx;

    /** Scene id to AI-service job id for renders in flight. Lost on restart; see {@link #pollRenders}. */
    private final Map<UUID, String> jobs = new ConcurrentHashMap<>();

    public SceneServiceImpl(StoryRepository stories, StoryCharacterRepository characters, SceneRepository scenes,
                            AiClient ai, MediaStorage storage, TransactionTemplate tx) {
        this.stories = stories;
        this.characters = characters;
        this.scenes = scenes;
        this.ai = ai;
        this.storage = storage;
        this.tx = tx;
    }

    @Override
    public List<Scene> list(UUID storyId) {
        if (!stories.existsById(storyId)) {
            throw new NotFoundException("Story " + storyId + " not found");
        }
        return scenes.findByStoryIdOrderBySceneIndex(storyId);
    }

    @Override
    public Scene create(UUID storyId, int sceneIndex, String description, int durationSeconds,
                        List<UUID> characterIds, List<DialogueLine> dialogue) {
        try {
            return tx.execute(status -> {
                Story story = stories.findById(storyId)
                        .orElseThrow(() -> new NotFoundException("Story " + storyId + " not found"));
                if (scenes.existsByStoryIdAndSceneIndex(storyId, sceneIndex)) {
                    throw duplicateIndex(sceneIndex);
                }
                List<StoryCharacter> cast = cast(storyId, characterIds);
                checkSpeakers(dialogue, cast);
                return scenes.saveAndFlush(
                        new Scene(story, sceneIndex, description.strip(), durationSeconds, cast, dialogue));
            });
        } catch (DataIntegrityViolationException e) {
            throw duplicateIndex(sceneIndex);
        }
    }

    @Override
    public Scene update(UUID sceneId, int sceneIndex, String description, int durationSeconds,
                        List<UUID> characterIds, List<DialogueLine> dialogue) {
        try {
            return tx.execute(status -> {
                Scene scene = get(sceneId);
                if (scene.getStatus().isActive()) {
                    throw new ConflictException("Scene " + scene.getSceneIndex()
                            + " is rendering. Cancel the render before editing it.");
                }
                UUID storyId = scene.getStory().getId();
                if (sceneIndex != scene.getSceneIndex() && scenes.existsByStoryIdAndSceneIndex(storyId, sceneIndex)) {
                    throw duplicateIndex(sceneIndex);
                }
                List<StoryCharacter> cast = cast(storyId, characterIds);
                checkSpeakers(dialogue, cast);
                scene.edit(sceneIndex, description.strip(), durationSeconds, cast, dialogue);
                return scenes.saveAndFlush(scene);
            });
        } catch (DataIntegrityViolationException e) {
            throw duplicateIndex(sceneIndex);
        }
    }

    @Override
    public Scene render(UUID sceneId) {
        Scene scene = scenes.findWithDetailsById(sceneId)
                .orElseThrow(() -> new NotFoundException("Scene " + sceneId + " not found"));
        if (scene.getStatus().isActive()) {
            throw new ConflictException("Scene " + scene.getSceneIndex() + " is already rendering.");
        }
        List<String> spritePaths = scene.getCharacters().stream()
                .map(c -> {
                    if (c.getSpritePath() == null) {
                        throw new ConflictException(c.getName() + " has no sprite yet. Generate one first.");
                    }
                    return storage.resolve(c.getSpritePath()).toString();
                })
                .toList();
        Map<UUID, StoryCharacter> byId = new HashMap<>();
        scene.getCharacters().forEach(c -> byId.put(c.getId(), c));
        List<AiClient.SpokenLine> spoken = scene.getDialogue().stream()
                .map(d -> new AiClient.SpokenLine(byId.get(d.characterId()).getVoicePreset(), d.text()))
                .toList();
        String relative = storage.scenePath(scene.getStory().getTitle(), scene.getSceneIndex(), scene.getDescription());

        // The AI call happens outside a transaction; only recording the job id is transactional
        AiClient.RenderJob job = ai.submitScene(prompt(scene), scene.getDurationSeconds(), spritePaths,
                storage.resolve(relative).toString(), ThreadLocalRandom.current().nextLong(0, Integer.MAX_VALUE),
                spoken, backgroundPrompt(scene.getDescription(),
                        scene.getCharacters().stream().map(StoryCharacter::getName).toList()));
        jobs.put(sceneId, job.id());
        return tx.execute(status -> {
            Scene fresh = get(sceneId);
            fresh.queue(job.clipsTotal(), relative);
            fresh.progress(0, job.message());
            return fresh;
        });
    }

    @Override
    public Scene cancel(UUID sceneId) {
        String jobId = jobs.remove(sceneId);
        if (jobId != null) {
            try {
                ai.cancelScene(jobId);
            } catch (AiServiceException e) {
                log.warn("Cancelling render of scene {} in the AI service failed: {}", sceneId, e.getMessage());
            }
        }
        return tx.execute(status -> {
            Scene scene = get(sceneId);
            if (scene.getStatus().isActive()) {
                scene.cancelled();
            }
            return scene;
        });
    }

    @Override
    public void delete(UUID sceneId) {
        Scene scene = get(sceneId);
        if (scene.getStatus().isActive()) {
            cancel(sceneId);
        }
        scenes.deleteById(sceneId);
        storage.deleteQuietly(scene.getVideoPath());
    }

    @Override
    public Scene get(UUID sceneId) {
        // Loads the story and sprites too: callers read them after the transaction has closed
        return scenes.findWithDetailsById(sceneId)
                .orElseThrow(() -> new NotFoundException("Scene " + sceneId + " not found"));
    }

    /**
     * Copies render progress from the AI service into Postgres every few seconds. A scene that is still
     * marked as rendering but whose job is unknown (either app restarted) is marked failed, so it can be
     * rendered again instead of showing progress forever.
     */
    @Scheduled(fixedDelayString = "${moviemaker.scenes.poll-interval:3s}")
    public void pollRenders() {
        List<Scene> active = scenes.findByStatusIn(EnumSet.of(SceneStatus.QUEUED, SceneStatus.RENDERING));
        for (Scene scene : active) {
            UUID sceneId = scene.getId();
            String jobId = jobs.get(sceneId);
            if (jobId == null) {
                markFailed(sceneId, "The render was interrupted because the app restarted. Render it again.");
                continue;
            }
            AiClient.RenderJob job;
            try {
                job = ai.sceneStatus(jobId);
            } catch (AiServiceException e) {
                if (ai.isNotFound(e)) {
                    jobs.remove(sceneId);
                    markFailed(sceneId, "The AI service restarted and lost this render. Render it again.");
                }
                continue; // AI service briefly unreachable: keep the scene as is and try next time
            }
            apply(sceneId, job);
        }
    }

    private void apply(UUID sceneId, AiClient.RenderJob job) {
        tx.executeWithoutResult(status -> scenes.findById(sceneId).ifPresent(scene -> {
            switch (job.status()) {
                case "QUEUED" -> scene.progress(job.clipsDone(), job.message());
                case "RENDERING" -> {
                    if (scene.getStatus() == SceneStatus.QUEUED) {
                        scene.startRendering();
                    }
                    scene.progress(job.clipsDone(), job.message());
                }
                case "DONE" -> {
                    if (scene.getRenderStartedAt() == null) {
                        scene.startRendering(); // finished between two polls, never seen as RENDERING
                    }
                    String stale = scene.finished();
                    jobs.remove(sceneId);
                    storage.deleteQuietly(stale); // index or description changed: drop the old file
                }
                case "FAILED" -> {
                    scene.failed(job.message());
                    jobs.remove(sceneId);
                }
                case "CANCELLED" -> {
                    scene.cancelled();
                    jobs.remove(sceneId);
                }
                default -> log.warn("Unknown render status {} for scene {}", job.status(), sceneId);
            }
        }));
    }

    private void markFailed(UUID sceneId, String message) {
        tx.executeWithoutResult(status -> scenes.findById(sceneId).ifPresent(s -> s.failed(message)));
    }

    /** Everyone who speaks has to be on screen, otherwise there is no sprite for the voice to come from. */
    private static void checkSpeakers(List<DialogueLine> dialogue, List<StoryCharacter> cast) {
        var inScene = cast.stream().map(StoryCharacter::getId).collect(java.util.stream.Collectors.toSet());
        for (DialogueLine line : dialogue) {
            if (!inScene.contains(line.characterId())) {
                throw new ConflictException("Every speaker must be one of the scene's sprites.");
            }
        }
    }

    /** The sprites chosen for a scene, in the order given, checked to belong to the story. */
    private List<StoryCharacter> cast(UUID storyId, List<UUID> characterIds) {
        var unique = new LinkedHashSet<>(characterIds);
        if (unique.isEmpty()) {
            throw new ConflictException("Choose at least one sprite for the scene.");
        }
        if (unique.size() > MAX_CHARACTERS) {
            throw new ConflictException("A scene can have at most " + MAX_CHARACTERS + " sprites.");
        }
        Map<UUID, StoryCharacter> found = new HashMap<>();
        characters.findAllById(unique).forEach(c -> found.put(c.getId(), c));
        return unique.stream().map(id -> {
            StoryCharacter c = found.get(id);
            if (c == null || !c.getStory().getId().equals(storyId)) {
                throw new NotFoundException("Character " + id + " is not part of this story");
            }
            return c;
        }).toList();
    }

    /**
     * Text prompt for the video model: the scene and who is in it. The AI service puts the art style's look in front
     * (ART_STYLE in ai-service/style.py), so it always matches the sprites.
     */
    static String prompt(Scene scene) {
        StringBuilder who = new StringBuilder();
        List<StoryCharacter> cast = scene.getCharacters();
        for (int i = 0; i < cast.size(); i++) {
            StoryCharacter c = cast.get(i);
            if (i > 0) {
                who.append(i == cast.size() - 1 ? " and " : ", ");
            }
            who.append(c.getName()).append(" (").append(c.getDescription()).append(")");
        }
        return scene.getDescription() + ". Characters: " + who + ". "
                + "Fixed camera, no zoom. Each character keeps exactly the same shape, size and colours throughout. "
                + "The characters act out the scene: they clearly perform the actions described, with visible body "
                + "language, hand movements, head turns and facial expressions, at a natural human pace. "
                + "Only the named characters appear. Background details move gently.";
    }

    private static final Pattern PRONOUNS =
            Pattern.compile("\\b(he|she|they|him|them|his|her|hers|their|theirs|himself|herself|themselves)\\b",
                    Pattern.CASE_INSENSITIVE);

    /**
     * The setting only, for the AI service to paint behind the sprites. Sentences about the characters ("Mother Queen is
     * sitting by the window", "She is sewing") are dropped: the sprite model paints such a person into the backdrop,
     * and the video model then animates her as an extra actor next to the real sprite. A sentence counts as being about
     * a character if it names one of the cast or uses a pronoun. If nothing is left, the whole description is used.
     */
    static String backgroundPrompt(String description, List<String> characterNames) {
        List<Pattern> names = characterNames.stream()
                .map(n -> Pattern.compile("\\b" + Pattern.quote(n) + "\\b", Pattern.CASE_INSENSITIVE))
                .toList();
        String setting = Arrays.stream(description.strip().split("(?<=[.!?])\\s+"))
                .filter(s -> !PRONOUNS.matcher(s).find() && names.stream().noneMatch(n -> n.matcher(s).find()))
                .collect(Collectors.joining(" "));
        return setting.isBlank() ? description : setting;
    }

    private static ConflictException duplicateIndex(int index) {
        return new ConflictException("This story already has a scene " + index + ". Pick another index.");
    }
}
