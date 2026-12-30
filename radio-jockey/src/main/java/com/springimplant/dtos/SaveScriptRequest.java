package com.springimplant.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.springimplant.constants.ScriptConstants;

/** @param projectSongId the {@code project_songs} id of the song the script belongs to */
public record SaveScriptRequest(
        @NotNull Long projectSongId,
        @NotBlank @Size(max = ScriptConstants.MAX_SCRIPT_LENGTH) String script) {
}
