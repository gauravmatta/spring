package com.moviemaker.controller;

import com.moviemaker.ai.AiClient;
import com.moviemaker.dto.CharacterView;
import com.moviemaker.service.CharacterService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class CharacterController {

    private static final String PRESET_PATTERN = "v2/en_speaker_[0-9]";

    private final CharacterService characters;
    private final AiClient ai;

    public CharacterController(CharacterService characters, AiClient ai) {
        this.characters = characters;
        this.ai = ai;
    }

    @PostMapping("/stories/{storyId}/characters")
    @ResponseStatus(HttpStatus.CREATED)
    public CharacterView addCharacter(@PathVariable UUID storyId, @Valid @RequestBody CreateCharacter req) {
        return CharacterView.of(characters.create(storyId, req.name(), req.description(),
                req.voicePreset(), req.voiceSampleText()));
    }

    @PostMapping("/characters/{id}/sprite")
    public CharacterView generateSprite(@PathVariable UUID id,
                                        @Valid @RequestBody(required = false) GenerateSprite req) {
        return CharacterView.of(characters.generateSprite(id, req == null ? null : req.seed(),
                req == null ? null : req.description()));
    }

    @PostMapping("/characters/{id}/voice")
    public CharacterView generateVoice(@PathVariable UUID id, @Valid @RequestBody(required = false) GenerateVoice req) {
        return CharacterView.of(characters.generateVoice(id,
                req == null ? null : req.voicePreset(), req == null ? null : req.sampleText()));
    }

    @DeleteMapping("/characters/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCharacter(@PathVariable UUID id) {
        characters.delete(id);
    }

    @GetMapping("/voices")
    public List<AiClient.VoicePreset> voices() {
        return ai.voices();
    }

    public record CreateCharacter(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 2000) String description,
            @NotBlank @Pattern(regexp = PRESET_PATTERN) String voicePreset,
            @NotBlank @Size(max = 500) String voiceSampleText) {
    }

    public record GenerateSprite(Long seed, @Size(max = 2000) String description) {
    }

    public record GenerateVoice(
            @Pattern(regexp = PRESET_PATTERN) String voicePreset,
            @Size(max = 500) String sampleText) {
    }
}
