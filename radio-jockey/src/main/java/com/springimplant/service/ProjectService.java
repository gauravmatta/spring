package com.springimplant.service;

import java.util.List;
import java.util.Optional;

import com.springimplant.dtos.ProjectResponse;
import com.springimplant.dtos.ProjectSongRef;
import com.springimplant.dtos.ProjectSongResponse;

public interface ProjectService {

    /**
     * Saves a new project. The name is trimmed and must be unique, ignoring letter case. The
     * description is optional; a blank value is stored as empty.
     *
     * @throws org.springframework.web.server.ResponseStatusException 409 when the name is already taken
     */
    ProjectResponse create(String name, String description);

    /**
     * Replaces a project's opening and closing speeches. A blank or null value clears that speech.
     *
     * @return the updated project
     * @throws org.springframework.web.server.ResponseStatusException 404 when the project does not exist
     */
    ProjectResponse updateSpeeches(long projectId, String opening, String closing);

    /**
     * Sets the voice used to generate the project's episode. Only one voice can be chosen; choosing
     * another replaces it, and a blank or null value clears it.
     *
     * @param voice file name of an uploaded voice sample
     * @return the updated project
     * @throws org.springframework.web.server.ResponseStatusException 404 when the project does not
     *         exist, 400 when there is no voice sample with that file name
     */
    ProjectResponse updateVoice(long projectId, String voice);

    /**
     * Looks up one project.
     *
     * @throws org.springframework.web.server.ResponseStatusException 404 when the project does not exist
     */
    ProjectResponse findById(long projectId);

    /** All projects, newest first. */
    List<ProjectResponse> findAll();

    /**
     * The songs added to a project, in the order they were added.
     *
     * @throws org.springframework.web.server.ResponseStatusException 404 when the project does not exist
     */
    List<ProjectSongResponse> findSongs(long projectId);

    /**
     * Adds songs from the {@code songs} table to a project. A song that is already in the project is
     * skipped, so adding the same song twice changes nothing.
     *
     * @return the project's songs after the change
     * @throws org.springframework.web.server.ResponseStatusException 404 when the project does not
     *         exist, 400 when a song id does not exist
     */
    List<ProjectSongResponse> addSongs(long projectId, List<Long> songIds);

    /**
     * Saves the approved script of a song in a project, replacing an earlier one.
     *
     * @throws org.springframework.web.server.ResponseStatusException 404 when there is no such project song
     */
    void updateSongScript(long projectSongId, String script);

    /**
     * Returns the saved script of a song in a project; empty when none has been saved yet.
     *
     * @throws org.springframework.web.server.ResponseStatusException 404 when there is no such project song
     */
    Optional<String> findSongScript(long projectSongId);

    /**
     * Looks up one song of a project by its {@code project_songs} id.
     *
     * @throws org.springframework.web.server.ResponseStatusException 404 when there is no such row
     */
    ProjectSongRef findProjectSong(long projectSongId);
}
