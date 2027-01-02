package com.springimplant.service;

import java.util.Optional;

import com.springimplant.dtos.SegmentKind;

public interface ScriptService {

    /**
     * Generates a radio jockey script for a song. The script is written by the AI model behind
     * the {@code ai-service}; no AI code runs in this application.
     *
     * @param songName  name of the song
     * @param movieName name of the movie the song is from
     * @return the words the radio jockey speaks before the song is played
     */
    String getInformation(String songName, String movieName);

    /**
     * Generates a project's opening or closing speech from the project's name and description. Nothing
     * is saved; the user reviews the draft and saves it with the project's speeches.
     *
     * @throws org.springframework.web.server.ResponseStatusException 404 when the project does not exist,
     *         400 when it has no description to base the speech on
     */
    String generateSegment(long projectId, SegmentKind kind);

    /**
     * Saves a script the user has approved in the {@code script} column of {@code project_songs},
     * replacing an earlier script for the same project song.
     *
     * @param projectSongId the {@code project_songs} id of the song in its project
     * @return the script as saved (trimmed)
     * @throws org.springframework.web.server.ResponseStatusException 400 when the script is empty or too
     *         long, 404 when the project song does not exist
     */
    String saveScript(long projectSongId, String script);

    /**
     * Returns the saved script for a project song, if one has been saved.
     *
     * @throws org.springframework.web.server.ResponseStatusException 404 when the project song does not exist
     */
    Optional<String> findScript(long projectSongId);
}
