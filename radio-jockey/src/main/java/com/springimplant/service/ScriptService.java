package com.springimplant.service;

import java.util.Optional;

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
     * Saves a script the user has approved to {@code <script folder>/<project id>-<project name>/<project_songs id>-<song name>.txt},
     * replacing an earlier script for the same project song.
     *
     * @param projectSongId the {@code project_songs} id of the song in its project
     * @return the saved path relative to the script folder
     * @throws org.springframework.web.server.ResponseStatusException 404 when the project song does not exist
     */
    String saveScript(long projectSongId, String script);

    /** Returns the saved script for a project song, if one has been saved. */
    Optional<String> findScript(long projectSongId);
}
