package com.springimplant.dtos;

import java.util.List;

import com.springimplant.constants.ProjectConstants;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AddProjectSongsRequest(
        @NotEmpty @Size(max = ProjectConstants.MAX_SONGS_PER_REQUEST) List<@NotNull Long> songIds) {
}
