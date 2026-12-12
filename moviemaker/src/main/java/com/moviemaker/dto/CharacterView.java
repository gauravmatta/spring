package com.moviemaker.dto;

import java.util.UUID;

/** A character as the frontend sees it. Media is exposed as URLs, never as disk paths. */
public record CharacterView(UUID id, String name, String description, String voicePreset,
                            String voiceSampleText, Long spriteSeed, String spriteUrl, String voiceUrl) {

    public static CharacterView of(StoryCharacter c) {
        // updatedAt as a cache-buster so the browser shows a regenerated take immediately
        String v = "?v=" + c.getUpdatedAt().toEpochMilli();
        return new CharacterView(c.getId(), c.getName(), c.getDescription(), c.getVoicePreset(),
                c.getVoiceSampleText(), c.getSpriteSeed(),
                c.getSpritePath() == null ? null : "/media/characters/" + c.getId() + "/sprite" + v,
                c.getVoicePath() == null ? null : "/media/characters/" + c.getId() + "/voice" + v);
    }
}
