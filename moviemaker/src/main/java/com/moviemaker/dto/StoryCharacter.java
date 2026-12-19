package com.moviemaker.dto;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * An actor in a story: who they are, what their sprite looks like and how they sound.
 * Generated media lives on the local drive; only paths relative to the storage root are stored here.
 */
@Entity
@Table(name = "story_character")
public class StoryCharacter {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "story_id")
    private Story story;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 2000)
    private String description;

    @Column(name = "sprite_prompt", length = 4000)
    private String spritePrompt;

    @Column(name = "sprite_seed")
    private Long spriteSeed;

    @Column(name = "sprite_path", length = 1000)
    private String spritePath;

    @Column(name = "voice_preset", nullable = false, length = 100)
    private String voicePreset;

    @Column(name = "voice_sample_text", nullable = false, length = 1000)
    private String voiceSampleText;

    @Column(name = "voice_path", length = 1000)
    private String voicePath;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected StoryCharacter() {
    }

    public StoryCharacter(Story story, String name, String description, String voicePreset, String voiceSampleText) {
        this.id = UUID.randomUUID();
        this.story = story;
        this.name = name;
        this.description = description;
        this.voicePreset = voicePreset;
        this.voiceSampleText = voiceSampleText;
    }

    @PrePersist
    void onCreate() {
        createdAt = updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public void updateDescription(String description) {
        this.description = description;
    }

    public void spriteGenerated(String prompt, long seed, String path) {
        this.spritePrompt = prompt;
        this.spriteSeed = seed;
        this.spritePath = path;
    }

    public void voiceGenerated(String path) {
        this.voicePath = path;
    }

    public void updateVoice(String preset, String sampleText) {
        this.voicePreset = preset;
        this.voiceSampleText = sampleText;
    }

    public UUID getId() {
        return id;
    }

    public Story getStory() {
        return story;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getSpritePrompt() {
        return spritePrompt;
    }

    public Long getSpriteSeed() {
        return spriteSeed;
    }

    public String getSpritePath() {
        return spritePath;
    }

    public String getVoicePreset() {
        return voicePreset;
    }

    public String getVoiceSampleText() {
        return voiceSampleText;
    }

    public String getVoicePath() {
        return voicePath;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
