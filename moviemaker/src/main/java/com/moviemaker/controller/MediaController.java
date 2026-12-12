package com.moviemaker.controller;

import com.moviemaker.exception.NotFoundException;
import com.moviemaker.service.CharacterService;
import com.moviemaker.service.SceneService;
import com.moviemaker.storage.MediaStorage;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Serves generated files from the local drive by id, never by client-supplied path. */
@RestController
@RequestMapping("/media")
public class MediaController {

    private static final MediaType MP4 = MediaType.parseMediaType("video/mp4");

    private final CharacterService characters;
    private final SceneService scenes;
    private final MediaStorage storage;

    public MediaController(CharacterService characters, SceneService scenes, MediaStorage storage) {
        this.characters = characters;
        this.scenes = scenes;
        this.storage = storage;
    }

    @GetMapping("/characters/{id}/sprite")
    public ResponseEntity<Resource> sprite(@PathVariable UUID id) {
        return serve(characters.get(id).getSpritePath(), MediaType.IMAGE_PNG, "sprite");
    }

    @GetMapping("/characters/{id}/voice")
    public ResponseEntity<Resource> voice(@PathVariable UUID id) {
        return serve(characters.get(id).getVoicePath(), MediaType.parseMediaType("audio/wav"), "voice");
    }

    /** Spring serves byte ranges for a Resource body, so the browser can seek in a 5-minute video. */
    @GetMapping("/scenes/{id}/video")
    public ResponseEntity<Resource> sceneVideo(@PathVariable UUID id) {
        return serve(scenes.get(id).getVideoPath(), MP4, "video");
    }

    private ResponseEntity<Resource> serve(String relativePath, MediaType type, String what) {
        if (relativePath == null) {
            throw new NotFoundException("No " + what + " generated yet");
        }
        Path file = storage.resolve(relativePath);
        if (!Files.isRegularFile(file)) {
            throw new NotFoundException("The " + what + " file is missing from disk");
        }
        return ResponseEntity.ok().contentType(type).body(new FileSystemResource(file));
    }
}
