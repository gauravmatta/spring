package com.springimplant.dtos;

/**
 * A song added to a project.
 *
 * @param id     the {@code project_songs} id, which names the song's script file
 * @param songId the id of the song in the {@code songs} table
 */
public record ProjectSongResponse(long id, long songId, String name, String movie) {
}
