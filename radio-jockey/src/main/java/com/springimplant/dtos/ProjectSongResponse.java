package com.springimplant.dtos;

/**
 * A song added to a project.
 *
 * @param id     the {@code project_songs} id
 * @param songId the id of the song in the {@code songs} table
 * @param script the approved radio jockey script for the song in this project, or null when none is saved yet
 */
public record ProjectSongResponse(long id, long songId, String name, String movie, String script) {
}
