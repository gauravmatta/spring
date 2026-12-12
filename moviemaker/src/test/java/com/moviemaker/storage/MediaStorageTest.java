package com.moviemaker.storage;

import com.moviemaker.config.StorageProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaStorageTest {

    @TempDir
    Path root;

    @Test
    void savesSpriteUnderStoriesStoryNameSprite() throws Exception {
        var storage = new MediaStorage(new StorageProperties(root));

        String rel = storage.saveSprite("The Pickle Heist", "Gerald", new byte[]{1, 2, 3});

        assertThat(rel).isEqualTo("stories/The Pickle Heist/sprite/Gerald.png");
        assertThat(Files.readAllBytes(root.resolve(rel))).containsExactly(1, 2, 3);
    }

    @Test
    void allCharactersOfAStoryShareTheSpriteFolder() {
        var storage = new MediaStorage(new StorageProperties(root));

        storage.saveSprite("Space Llama Drama", "Luna", new byte[]{1});
        storage.saveSprite("Space Llama Drama", "Captain Fluff", new byte[]{2});

        assertThat(root.resolve("stories/Space Llama Drama/sprite"))
                .isDirectoryContaining(p -> p.getFileName().toString().equals("Luna.png"))
                .isDirectoryContaining(p -> p.getFileName().toString().equals("Captain Fluff.png"));
    }

    @Test
    void voiceGoesNextToTheSpritesFolder() {
        var storage = new MediaStorage(new StorageProperties(root));

        String rel = storage.saveVoice("The Pickle Heist", "Gerald", new byte[]{7});

        assertThat(rel).isEqualTo("stories/The Pickle Heist/voice/Gerald.wav");
    }

    @Test
    void overwritesPreviousTakeAndLeavesNoTempFiles() throws Exception {
        var storage = new MediaStorage(new StorageProperties(root));

        storage.saveSprite("S", "A", new byte[]{1});
        String rel = storage.saveSprite("S", "A", new byte[]{9, 9});

        assertThat(Files.readAllBytes(root.resolve(rel))).containsExactly(9, 9);
        try (var files = Files.list(root.resolve("stories/S/sprite"))) {
            assertThat(files).hasSize(1);
        }
    }

    @Test
    void unsafeCharactersInNamesCannotEscapeOrBreakThePath() {
        var storage = new MediaStorage(new StorageProperties(root));

        String rel = storage.saveSprite("../../etc", "a/b\\c:d*?\"<>|", new byte[]{1});

        assertThat(root.resolve(rel).normalize()).startsWith(root.resolve("stories"));
        assertThat(rel).doesNotContain("..");
        assertThat(Files.exists(root.resolve(rel))).isTrue();
    }

    @Test
    void safeNameKeepsReadableNamesAndFallsBackWhenEmpty() {
        assertThat(MediaStorage.safeName("The Pickle Heist")).isEqualTo("The Pickle Heist");
        assertThat(MediaStorage.safeName("  Snow White &  the 7 Dwarfs ")).isEqualTo("Snow White & the 7 Dwarfs");
        assertThat(MediaStorage.safeName("Crème Brûlée")).isEqualTo("Crème Brûlée");
        assertThat(MediaStorage.safeName("..")).isEqualTo("untitled");
        assertThat(MediaStorage.safeName("   ")).isEqualTo("untitled");
        assertThat(MediaStorage.safeName("x".repeat(500))).hasSize(120);
    }

    @Test
    void scenesGoInTheStoryScenesFolderNumberedByIndex() {
        var storage = new MediaStorage(new StorageProperties(root));

        String rel = storage.scenePath("The Pickle Heist", 3, "Gerald sneaks into the bakery");

        assertThat(rel).isEqualTo("stories/The Pickle Heist/scenes/03 - Gerald sneaks into the bakery.mp4");
        assertThat(root.resolve("stories/The Pickle Heist/scenes")).isDirectory();
    }

    @Test
    void longSceneDescriptionsAreCutAtAWordInTheFileName() {
        var storage = new MediaStorage(new StorageProperties(root));

        String rel = storage.scenePath("S", 12,
                "Gerald sneaks into the bakery at midnight and tries to steal the giant sandwich while everyone sleeps");

        String file = Path.of(rel).getFileName().toString();
        assertThat(file).startsWith("12 - Gerald sneaks into the bakery at midnight and tries").endsWith(".mp4");
        assertThat(file.length()).isLessThanOrEqualTo("12 - ".length() + 60 + ".mp4".length());
        assertThat(file).doesNotContain("  ").doesNotContain(" .mp4");
    }

    @Test
    void refusesPathsOutsideRoot() {
        var storage = new MediaStorage(new StorageProperties(root));

        assertThatThrownBy(() -> storage.resolve("../../etc/passwd"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
