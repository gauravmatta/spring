package com.springimplant.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.springimplant.dtos.SongEntry;

class SongListParserTest {

    @Test
    void parsesCommaSeparatedEntries() {
        SongListParser.Result result = SongListParser.parse("Tum Hi Ho-Aashiqui 2,Chaiyya Chaiyya-Dil Se");

        assertEquals(List.of(new SongEntry("Tum Hi Ho", "Aashiqui 2"), new SongEntry("Chaiyya Chaiyya", "Dil Se")),
                result.songs());
        assertEquals(List.of(), result.invalidEntries());
    }

    @Test
    void acceptsNewLinesBomBlanksAndTrimsWhitespace() {
        SongListParser.Result result = SongListParser.parse("\uFEFF Song A - Movie A \r\n\r\nSong B-Movie B,\n");

        assertEquals(List.of(new SongEntry("Song A", "Movie A"), new SongEntry("Song B", "Movie B")), result.songs());
    }

    @Test
    void splitsAtFirstHyphenSoMovieMayContainHyphens() {
        assertEquals(List.of(new SongEntry("Song", "Movie-Part 2")),
                SongListParser.parse("Song-Movie-Part 2").songs());
    }

    @Test
    void quotedEntryMayContainComma() {
        assertEquals(List.of(new SongEntry("Hello, World", "Some \"Film\"")),
                SongListParser.parse("\"Hello, World-Some \"\"Film\"\"\"").songs());
    }

    @Test
    void reportsEntriesWithoutSongOrMovie() {
        SongListParser.Result result = SongListParser.parse("NoSeparator,-Movie Only,Song Only-,Good-One");

        assertEquals(List.of(new SongEntry("Good", "One")), result.songs());
        assertEquals(List.of("NoSeparator", "-Movie Only", "Song Only-"), result.invalidEntries());
    }

    @Test
    void skipsHeaderRow() {
        for (String header : List.of("songname-movie-name", "Song-Movie", "Song Name - Movie Name", "song_name-movie")) {
            assertEquals(List.of(new SongEntry("Tujhko", "Cocktail 2")),
                    SongListParser.parse(header + "\nTujhko-Cocktail 2").songs(), header);
        }
    }

    @Test
    void headerLikeTextIsOnlySkippedOnFirstEntry() {
        assertEquals(List.of(new SongEntry("Tujhko", "Cocktail 2"), new SongEntry("Song", "Movie")),
                SongListParser.parse("Tujhko-Cocktail 2\nSong-Movie").songs());
    }
}
