package com.springimplant.service.impl;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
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
import com.springimplant.dtos.FileType;
import com.springimplant.dtos.SongListContent;
import com.springimplant.dtos.SongListUploadResponse;
import com.springimplant.dtos.SongUploadResponse;
import com.springimplant.dtos.StoredFileInfo;
import com.springimplant.service.FileStorageService;
import com.springimplant.util.SongListParser;

@Service
public class FileStorageServiceImpl implements FileStorageService {

    private final Path playlistDir;

    public FileStorageServiceImpl(@Value("${app.playlist.dir}") String playlistDir) {
        this.playlistDir = Path.of(playlistDir).toAbsolutePath().normalize();
    }

    @Override
    public SongUploadResponse storeSong(MultipartFile file) {
        requireNonEmpty(file);
        String original = originalName(file);
        String extension = extensionOf(original);
        if (!FileConstants.ALLOWED_AUDIO_EXTENSIONS.contains(extension)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Unsupported file type. Allowed: " + FileConstants.ALLOWED_AUDIO_EXTENSIONS);
        }

        String storedName = write(file, extension);
        return new SongUploadResponse(original, storedName, file.getSize(), file.getContentType());
    }

    @Override
    public SongListUploadResponse storeSongList(MultipartFile file) {
        requireNonEmpty(file);
        String original = originalName(file);
        if (!FileConstants.CSV_EXTENSION.equals(extensionOf(original))) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Only .csv files are accepted");
        }

        SongListParser.Result parsed;
        try {
            parsed = SongListParser.parse(new String(file.getBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read file", e);
        }
        if (parsed.songs().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No valid Song-Movie entries found");
        }

        String storedName = write(file, FileConstants.CSV_EXTENSION);
        return new SongListUploadResponse(original, storedName, parsed.songs(), parsed.invalidEntries());
    }

    @Override
    public List<StoredFileInfo> listFiles() {
        if (!Files.isDirectory(playlistDir)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(playlistDir)) {
            return paths
                    .filter(Files::isRegularFile)
                    .filter(p -> typeOf(p.getFileName().toString()) != null)
                    .map(this::toInfo)
                    .sorted(Comparator.comparing(StoredFileInfo::uploadedAt)
                            .thenComparing(StoredFileInfo::filename)
                            .reversed())
                    .toList();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not list files", e);
        }
    }

    @Override
    public SongListContent readSongList(String filename) {
        Path path = resolveStored(filename);
        if (typeOf(filename) != FileType.SONG_LIST) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a song list: " + filename);
        }
        try {
            SongListParser.Result parsed = SongListParser.parse(Files.readString(path, StandardCharsets.UTF_8));
            return new SongListContent(filename, parsed.songs(), parsed.invalidEntries());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read file", e);
        }
    }

    @Override
    public Resource loadFile(String filename) {
        return new FileSystemResource(resolveStored(filename));
    }

    private StoredFileInfo toInfo(Path path) {
        String name = path.getFileName().toString();
        try {
            return new StoredFileInfo(name, typeOf(name), Files.size(path),
                    Files.getLastModifiedTime(path).toInstant());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read " + name, e);
        }
    }

    /**
     * Resolves a client-supplied name to a file directly inside the playlist folder. Anything else,
     * such as {@code ../x.csv}, hidden files or unsupported types, is reported as not found.
     */
    private Path resolveStored(String filename) {
        if (!StringUtils.hasText(filename) || filename.startsWith(".") || typeOf(filename) == null) {
            throw notFound(filename);
        }
        Path path = playlistDir.resolve(filename).normalize();
        if (!playlistDir.equals(path.getParent()) || !Files.isRegularFile(path)) {
            throw notFound(filename);
        }
        return path;
    }

    private static ResponseStatusException notFound(String filename) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found: " + filename);
    }

    private static FileType typeOf(String filename) {
        if (filename.startsWith(".")) {
            return null;
        }
        String extension = extensionOf(filename);
        if (FileConstants.CSV_EXTENSION.equals(extension)) {
            return FileType.SONG_LIST;
        }
        return FileConstants.ALLOWED_AUDIO_EXTENSIONS.contains(extension) ? FileType.AUDIO : null;
    }

    private static void requireNonEmpty(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No file provided or file is empty");
        }
    }

    private static String originalName(MultipartFile file) {
        return StringUtils.cleanPath(file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
    }

    private static String extensionOf(String filename) {
        String extension = StringUtils.getFilenameExtension(filename);
        return extension == null ? "" : extension.toLowerCase(Locale.ROOT);
    }

    /**
     * Writes the file under a timestamp name ({@code yyyyMMdd-HHmmss-SSS.ext}). Only the whitelisted
     * extension comes from the client, so the client cannot influence the target path. The file is
     * created with CREATE_NEW, and if that millisecond is already taken the timestamp moves forward
     * by one millisecond, so an existing file is never overwritten.
     */
    private String write(MultipartFile file, String extension) {
        try {
            Files.createDirectories(playlistDir);
            LocalDateTime timestamp = LocalDateTime.now();
            while (true) {
                String storedName = FileConstants.TIMESTAMP_FORMAT.format(timestamp) + "." + extension;
                Path target = playlistDir.resolve(storedName).normalize();
                try (InputStream in = file.getInputStream()) {
                    Files.copy(in, target);
                    return storedName;
                } catch (FileAlreadyExistsException taken) {
                    timestamp = timestamp.plusNanos(1_000_000);
                }
            }
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not store file", e);
        }
    }
}
