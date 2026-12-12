package com.moviemaker.storage;

import com.moviemaker.config.StorageProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;

/**
 * Stores generated media on the local drive, organised by story name:
 *
 * <pre>
 * {root}/stories/{Story Title}/sprite/{Character Name}.png
 * {root}/stories/{Story Title}/voice/{Character Name}.wav
 * </pre>
 *
 * Callers get back a path relative to the root, which is what gets persisted in Postgres,
 * so the root can be moved without a migration.
 */
@Component
public class MediaStorage {

    public static final String STORIES_DIR = "stories";
    public static final String SPRITE_DIR = "sprite";
    public static final String VOICE_DIR = "voice";
    public static final String SCENES_DIR = "scenes";

    /** Longest scene description kept in a file name; the full text stays in Postgres. */
    private static final int SCENE_TITLE_LENGTH = 60;

    private static final int MAX_NAME_LENGTH = 120;

    private final Path root;

    public MediaStorage(StorageProperties properties) {
        this.root = properties.root().toAbsolutePath().normalize();
    }

    public String saveSprite(String storyTitle, String characterName, byte[] png) {
        return save(storyDir(storyTitle).resolve(SPRITE_DIR).resolve(safeName(characterName) + ".png"), png);
    }

    public String saveVoice(String storyTitle, String characterName, byte[] wav) {
        return save(storyDir(storyTitle).resolve(VOICE_DIR).resolve(safeName(characterName) + ".wav"), wav);
    }

    /**
     * Where a scene's video goes: {@code stories/{Story Title}/scenes/03 - The pickle steals the bread.mp4}.
     * Zero-padding the index keeps scenes in order in any file browser. The directory is created; the file
     * is written by the AI service, which runs on the same machine.
     *
     * @return the path relative to the storage root, as stored in Postgres
     */
    public String scenePath(String storyTitle, int sceneIndex, String description) {
        String title = safeName(description);
        if (title.length() > SCENE_TITLE_LENGTH) {
            int cut = title.lastIndexOf(' ', SCENE_TITLE_LENGTH);
            title = title.substring(0, cut > 20 ? cut : SCENE_TITLE_LENGTH).strip();
        }
        Path relative = storyDir(storyTitle).resolve(SCENES_DIR)
                .resolve(String.format("%02d - %s.mp4", sceneIndex, title));
        try {
            Files.createDirectories(resolve(relative.toString()).getParent());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create " + relative.getParent(), e);
        }
        return relative.toString();
    }

    private Path storyDir(String storyTitle) {
        return Path.of(STORIES_DIR, safeName(storyTitle));
    }

    private String save(Path relative, byte[] content) {
        Path target = resolve(relative.toString());
        try {
            Files.createDirectories(target.getParent());
            // Write to a temp file then move, so a half-written file is never served
            Path tmp = Files.createTempFile(target.getParent(), ".tmp-", ".part");
            Files.write(tmp, content);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store " + relative, e);
        }
        return relative.toString();
    }

    /**
     * Turns a story title or character name into a folder/file name that is valid on Linux, macOS
     * and Windows, keeping it as readable as possible ("The Pickle Heist" stays "The Pickle Heist").
     */
    static String safeName(String name) {
        String s = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFC)
                .replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]", " ") // characters filesystems reject
                .replaceAll("\\.{2,}", ".")                   // no ".." anywhere
                .replaceAll("\\s+", " ")
                .replaceAll("^[.\\s]+|[.\\s]+$", "");         // no hidden files, no trailing dot (Windows)
        if (s.length() > MAX_NAME_LENGTH) {
            s = s.substring(0, MAX_NAME_LENGTH).strip();
        }
        return s.isEmpty() ? "untitled" : s;
    }

    public Path resolve(String relativePath) {
        Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("Path escapes storage root: " + relativePath);
        }
        return resolved;
    }

    public void deleteQuietly(String relativePath) {
        if (relativePath == null) {
            return;
        }
        try {
            Files.deleteIfExists(resolve(relativePath));
        } catch (IOException ignored) {
            // An orphaned old take on disk is harmless
        }
    }

    public Path root() {
        return root;
    }
}
