package com.moviemaker.dto;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One scene of a story: what happens, which sprites are in it and how long it runs. Rendering turns it
 * into {@code stories/{Story Title}/scenes/{index} - {title}.mp4}.
 */
@Entity
@Table(name = "scene")
public class Scene {

    public static final int MIN_SECONDS = 5;
    public static final int MAX_SECONDS = 300;

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "story_id")
    private Story story;

    @Column(name = "scene_index", nullable = false)
    private int sceneIndex;

    @Column(nullable = false, length = 4000)
    private String description;

    @Column(name = "duration_seconds", nullable = false)
    private int durationSeconds;

    /** Sprites in the scene, in the order they stand left to right. */
    @ManyToMany
    @JoinTable(name = "scene_character",
            joinColumns = @JoinColumn(name = "scene_id"),
            inverseJoinColumns = @JoinColumn(name = "character_id"))
    @OrderColumn(name = "position")
    private List<StoryCharacter> characters = new ArrayList<>();

    /** What the characters say, in order. Empty means the scene is rendered silent. */
    @ElementCollection
    @CollectionTable(name = "scene_dialogue", joinColumns = @JoinColumn(name = "scene_id"))
    @OrderColumn(name = "position")
    private List<DialogueLine> dialogue = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SceneStatus status = SceneStatus.DRAFT;

    @Column(name = "progress_done", nullable = false)
    private int progressDone;

    @Column(name = "progress_total", nullable = false)
    private int progressTotal;

    @Column(name = "status_message", length = 2000)
    private String statusMessage;

    @Column(name = "video_path", length = 1000)
    private String videoPath;

    /** File the current render writes to; becomes {@link #videoPath} when the render succeeds. */
    @Column(name = "render_path", length = 1000)
    private String renderPath;

    @Column(name = "render_started_at")
    private Instant renderStartedAt;

    @Column(name = "render_ended_at")
    private Instant renderEndedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Scene() {
    }

    public Scene(Story story, int sceneIndex, String description, int durationSeconds,
                 List<StoryCharacter> characters, List<DialogueLine> dialogue) {
        this.id = UUID.randomUUID();
        this.story = story;
        edit(sceneIndex, description, durationSeconds, characters, dialogue);
    }

    @PrePersist
    void onCreate() {
        createdAt = updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    /** Changing what the scene is invalidates the old render, so it goes back to draft. */
    public void edit(int sceneIndex, String description, int durationSeconds, List<StoryCharacter> characters,
                     List<DialogueLine> dialogue) {
        this.sceneIndex = sceneIndex;
        this.description = description;
        this.durationSeconds = durationSeconds;
        this.characters.clear();
        this.characters.addAll(characters);
        this.dialogue.clear();
        this.dialogue.addAll(dialogue);
        if (!status.isActive()) {
            this.status = SceneStatus.DRAFT;
            this.progressDone = 0;
            this.progressTotal = 0;
            this.statusMessage = null;
        }
    }

    public void queue(int clips, String targetPath) {
        status = SceneStatus.QUEUED;
        renderPath = targetPath;
        progressDone = 0;
        progressTotal = clips;
        statusMessage = "Waiting for the GPU";
        renderStartedAt = null;
        renderEndedAt = null;
    }

    public void startRendering() {
        status = SceneStatus.RENDERING;
        renderStartedAt = Instant.now();
        statusMessage = "Starting";
    }

    public void progress(int done, String message) {
        progressDone = done;
        statusMessage = message;
    }

    /** @return the previous video, if the new one was written somewhere else and the old one is now stale */
    public String finished() {
        String previous = videoPath != null && !videoPath.equals(renderPath) ? videoPath : null;
        status = SceneStatus.DONE;
        progressDone = progressTotal;
        videoPath = renderPath;
        renderPath = null;
        statusMessage = null;
        renderEndedAt = Instant.now();
        return previous;
    }

    public void failed(String message) {
        status = SceneStatus.FAILED;
        renderPath = null;
        statusMessage = message;
        renderEndedAt = Instant.now();
    }

    public void cancelled() {
        status = SceneStatus.CANCELLED;
        renderPath = null;
        statusMessage = "Cancelled";
        renderEndedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Story getStory() {
        return story;
    }

    public int getSceneIndex() {
        return sceneIndex;
    }

    public String getDescription() {
        return description;
    }

    public int getDurationSeconds() {
        return durationSeconds;
    }

    public List<StoryCharacter> getCharacters() {
        return characters;
    }

    public List<DialogueLine> getDialogue() {
        return dialogue;
    }

    public SceneStatus getStatus() {
        return status;
    }

    public int getProgressDone() {
        return progressDone;
    }

    public int getProgressTotal() {
        return progressTotal;
    }

    public String getStatusMessage() {
        return statusMessage;
    }

    public String getVideoPath() {
        return videoPath;
    }

    public Instant getRenderStartedAt() {
        return renderStartedAt;
    }

    public Instant getRenderEndedAt() {
        return renderEndedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
