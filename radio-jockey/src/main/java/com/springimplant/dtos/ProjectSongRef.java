package com.springimplant.dtos;

/** A {@code project_songs} row together with the project name and song details needed to place its script. */
public record ProjectSongRef(long id, long projectId, String projectName, String songName, String movie) {
}
