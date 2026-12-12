package com.moviemaker.service;

import com.moviemaker.dto.StoryCharacter;

import java.util.UUID;

/**
 * Casting for a story: characters, their sprites and their voices. Sprite and voice generation run on
 * the GPU and can take from seconds to minutes, so they are separate calls from {@link #create}.
 */
public interface CharacterService {

    /**
     * Adds a character to a story. No media is generated yet.
     *
     * @throws com.moviemaker.exception.NotFoundException if the story does not exist
     * @throws com.moviemaker.exception.ConflictException if the story already has a character with that name
     */
    StoryCharacter create(UUID storyId, String name, String description, String voicePreset, String voiceSampleText);

    /**
     * Draws a new sprite with the Varo Pixel Art LoRA and saves it to
     * {@code stories/{Story Title}/sprite/{Character Name}.png}.
     *
     * @param seed {@code null} picks a random seed, so regenerating gives a new look
     */
    StoryCharacter generateSprite(UUID characterId, Long seed);

    /**
     * Records the character's voice sample, optionally switching preset and line first.
     * {@code null} arguments keep the character's current values.
     */
    StoryCharacter generateVoice(UUID characterId, String voicePreset, String sampleText);

    /**
     * @throws com.moviemaker.exception.NotFoundException if there is no such character
     */
    StoryCharacter get(UUID characterId);

    /** Removes the character and its sprite and voice files. */
    void delete(UUID characterId);
}
