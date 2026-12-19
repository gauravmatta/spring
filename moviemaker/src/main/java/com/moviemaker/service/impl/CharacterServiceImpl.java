package com.moviemaker.service.impl;

import com.moviemaker.ai.AiClient;
import com.moviemaker.dto.Story;
import com.moviemaker.dto.StoryCharacter;
import com.moviemaker.exception.ConflictException;
import com.moviemaker.exception.NotFoundException;
import com.moviemaker.repository.StoryCharacterRepository;
import com.moviemaker.repository.StoryRepository;
import com.moviemaker.service.CharacterService;
import com.moviemaker.storage.MediaStorage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Characters are created instantly; sprite and voice generation happen in separate calls because
 * they take seconds to minutes on the GPU. The AI call runs outside any DB transaction, so no
 * connection is held while the model works. Only the short "record the result" step is transactional.
 */
@Service
public class CharacterServiceImpl implements CharacterService {

    private final StoryRepository stories;
    private final StoryCharacterRepository characters;
    private final AiClient ai;
    private final MediaStorage storage;
    private final TransactionTemplate tx;

    public CharacterServiceImpl(StoryRepository stories, StoryCharacterRepository characters, AiClient ai,
                                MediaStorage storage, TransactionTemplate tx) {
        this.stories = stories;
        this.characters = characters;
        this.ai = ai;
        this.storage = storage;
        this.tx = tx;
    }

    @Override
    public StoryCharacter create(UUID storyId, String name, String description, String voicePreset,
                                 String voiceSampleText) {
        String cleanName = name.strip();
        try {
            return tx.execute(status -> {
                Story story = stories.findById(storyId)
                        .orElseThrow(() -> new NotFoundException("Story " + storyId + " not found"));
                if (characters.existsByStoryIdAndNameIgnoreCase(storyId, cleanName)) {
                    throw duplicateName(cleanName);
                }
                return characters.saveAndFlush(new StoryCharacter(
                        story, cleanName, description.strip(), voicePreset, voiceSampleText.strip()));
            });
        } catch (DataIntegrityViolationException e) {
            throw duplicateName(cleanName);
        }
    }

    @Override
    public StoryCharacter generateSprite(UUID characterId, Long seed, String description) {
        StoryCharacter character = getWithStory(characterId);
        long useSeed = seed != null ? seed : ThreadLocalRandom.current().nextLong(0, Integer.MAX_VALUE);
        String look = description != null && !description.isBlank() ? description.strip() : character.getDescription();
        String prompt = character.getName() + ", " + look;

        byte[] png = ai.generateSprite(prompt, useSeed);
        String path = storage.saveSprite(character.getStory().getTitle(), character.getName(), png);

        return tx.execute(status -> {
            StoryCharacter fresh = get(characterId);
            fresh.updateDescription(look);
            fresh.spriteGenerated(prompt, useSeed, path);
            return fresh;
        });
    }

    @Override
    public StoryCharacter generateVoice(UUID characterId, String voicePreset, String sampleText) {
        StoryCharacter character = getWithStory(characterId);
        String preset = voicePreset != null ? voicePreset : character.getVoicePreset();
        String text = sampleText != null && !sampleText.isBlank() ? sampleText.strip() : character.getVoiceSampleText();

        byte[] wav = ai.generateVoice(text, preset);
        String path = storage.saveVoice(character.getStory().getTitle(), character.getName(), wav);

        return tx.execute(status -> {
            StoryCharacter fresh = get(characterId);
            fresh.updateVoice(preset, text);
            fresh.voiceGenerated(path);
            return fresh;
        });
    }

    @Override
    public StoryCharacter get(UUID characterId) {
        return characters.findById(characterId)
                .orElseThrow(() -> new NotFoundException("Character " + characterId + " not found"));
    }

    private StoryCharacter getWithStory(UUID characterId) {
        return characters.findWithStoryById(characterId)
                .orElseThrow(() -> new NotFoundException("Character " + characterId + " not found"));
    }

    @Override
    public void delete(UUID characterId) {
        StoryCharacter character = get(characterId);
        characters.delete(character);
        storage.deleteQuietly(character.getSpritePath());
        storage.deleteQuietly(character.getVoicePath());
    }

    private static ConflictException duplicateName(String name) {
        return new ConflictException("This story already has a character named \"" + name + "\".");
    }
}
