package com.springimplant.constants;

import java.time.format.DateTimeFormatter;
import java.util.Set;

public final class FileConstants {

    public static final String API_FILES = "/api/files";
    public static final String UPLOAD_PATH = "/upload";
    public static final String UPLOAD_SONG_LIST_PATH = "/upload-song-list";
    public static final String FILE_PATH = "/{filename}";
    public static final String SONGS_PATH = "/{filename}/songs";
    public static final String FILE_PARAM = "file";

    /** Audio extensions accepted for upload (lower case, no dot). */
    public static final Set<String> ALLOWED_AUDIO_EXTENSIONS = Set.of("mp3", "wav", "ogg", "flac", "m4a", "aac");

    /** Extension accepted for song-list uploads. */
    public static final String CSV_EXTENSION = "csv";

    /** Separates the song from the movie inside one entry, e.g. "Tum Hi Ho-Aashiqui 2". */
    public static final char SONG_MOVIE_SEPARATOR = '-';

    /** Stored files are named with the time they were saved, e.g. 20261229-210401-123.mp3 */
    public static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private FileConstants() {
    }
}
