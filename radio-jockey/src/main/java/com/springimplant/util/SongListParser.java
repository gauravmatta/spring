package com.springimplant.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.springimplant.constants.FileConstants;
import com.springimplant.dtos.SongEntry;

/**
 * Parses a song list where every entry is {@code Song-Movie}. Entries are separated by commas
 * or new lines, and an entry may be wrapped in double quotes when it contains a comma.
 * The entry is split at its first {@code -}, so the movie name may itself contain hyphens.
 * A first entry that is a header such as {@code songname-movie-name} or {@code Song-Movie} is skipped.
 */
public final class SongListParser {

    private static final char UTF8_BOM = '\uFEFF';
    private static final Pattern HEADER = Pattern.compile("song(name)?movie(name)?");

    public record Result(List<SongEntry> songs, List<String> invalidEntries) {
    }

    private SongListParser() {
    }

    public static Result parse(String content) {
        List<SongEntry> songs = new ArrayList<>();
        List<String> invalid = new ArrayList<>();

        boolean first = true;
        for (String raw : tokenize(stripBom(content))) {
            String entry = raw.trim();
            if (entry.isEmpty()) {
                continue;
            }
            if (first) {
                first = false;
                if (isHeader(entry)) {
                    continue;
                }
            }
            int sep = entry.indexOf(FileConstants.SONG_MOVIE_SEPARATOR);
            String song = sep < 0 ? "" : entry.substring(0, sep).trim();
            String movie = sep < 0 ? "" : entry.substring(sep + 1).trim();
            if (song.isEmpty() || movie.isEmpty()) {
                invalid.add(entry);
            } else {
                songs.add(new SongEntry(song, movie));
            }
        }
        return new Result(songs, invalid);
    }

    private static boolean isHeader(String entry) {
        String letters = entry.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        return HEADER.matcher(letters).matches();
    }

    private static String stripBom(String content) {
        return !content.isEmpty() && content.charAt(0) == UTF8_BOM ? content.substring(1) : content;
    }

    private static List<String> tokenize(String content) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (inQuotes) {
                if (c == '"' && i + 1 < content.length() && content.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else if (c == '"') {
                    inQuotes = false;
                } else {
                    current.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == ',' || c == '\n' || c == '\r') {
                tokens.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        tokens.add(current.toString());
        return tokens;
    }
}
