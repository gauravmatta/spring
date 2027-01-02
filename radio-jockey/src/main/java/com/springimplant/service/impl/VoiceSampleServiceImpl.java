package com.springimplant.service.impl;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.constants.FileConstants;
import com.springimplant.dtos.VoiceSampleInfo;
import com.springimplant.service.VoiceSampleService;

@Service
public class VoiceSampleServiceImpl implements VoiceSampleService {

    private final Path voiceDir;

    public VoiceSampleServiceImpl(@Value("${app.voice-samples.dir}") String voiceDir) {
        this.voiceDir = Path.of(voiceDir).toAbsolutePath().normalize();
    }

    @Override
    public VoiceSampleInfo store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No file provided or file is empty");
        }
        String original = StringUtils.getFilename(
                StringUtils.cleanPath(file.getOriginalFilename() == null ? "" : file.getOriginalFilename()));
        String extension = extensionOf(original == null ? "" : original);
        if (!FileConstants.ALLOWED_AUDIO_EXTENSIONS.contains(extension)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Unsupported file type. Allowed: " + FileConstants.ALLOWED_AUDIO_EXTENSIONS);
        }

        String base = sanitize(original.substring(0, original.length() - extension.length() - 1));
        if (base.isEmpty()) {
            base = "voice";
        }
        try {
            Files.createDirectories(voiceDir);
            for (int n = 0;; n++) {
                String name = base + (n == 0 ? "" : " (" + n + ")") + "." + extension;
                Path target = voiceDir.resolve(name).normalize();
                try (InputStream in = file.getInputStream()) {
                    Files.copy(in, target);
                    return toInfo(target);
                } catch (FileAlreadyExistsException taken) {
                    // try the next numbered name
                }
            }
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not store voice sample", e);
        }
    }

    @Override
    public List<VoiceSampleInfo> list() {
        if (!Files.isDirectory(voiceDir)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(voiceDir)) {
            return paths
                    .filter(Files::isRegularFile)
                    .filter(p -> isVoiceSample(p.getFileName().toString()))
                    .map(this::toInfo)
                    .sorted(Comparator.comparing(VoiceSampleInfo::uploadedAt)
                            .thenComparing(VoiceSampleInfo::filename)
                            .reversed())
                    .toList();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not list voice samples", e);
        }
    }

    @Override
    public Resource load(String filename) {
        if (!StringUtils.hasText(filename) || !isVoiceSample(filename)) {
            throw notFound(filename);
        }
        Path path = voiceDir.resolve(filename).normalize();
        if (!voiceDir.equals(path.getParent()) || !Files.isRegularFile(path)) {
            throw notFound(filename);
        }
        return new FileSystemResource(path);
    }

    private VoiceSampleInfo toInfo(Path path) {
        String name = path.getFileName().toString();
        try {
            return new VoiceSampleInfo(name, Files.size(path), Files.getLastModifiedTime(path).toInstant());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read " + name, e);
        }
    }

    private static ResponseStatusException notFound(String filename) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Voice sample not found: " + filename);
    }

    private static boolean isVoiceSample(String filename) {
        return !filename.startsWith(".") && FileConstants.ALLOWED_AUDIO_EXTENSIONS.contains(extensionOf(filename));
    }

    /** Keeps letters, digits, spaces, dots, dashes and underscores; everything else becomes an underscore. */
    private static String sanitize(String name) {
        return name.replaceAll("[^\\p{L}\\p{N} ._-]", "_").replaceAll("^\\.+", "").strip();
    }

    private static String extensionOf(String filename) {
        String extension = StringUtils.getFilenameExtension(filename);
        return extension == null ? "" : extension.toLowerCase(Locale.ROOT);
    }
}
