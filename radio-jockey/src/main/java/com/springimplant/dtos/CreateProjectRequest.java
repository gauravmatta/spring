package com.springimplant.dtos;

import com.springimplant.constants.ProjectConstants;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateProjectRequest(
        @NotBlank @Size(max = ProjectConstants.MAX_NAME_LENGTH) String name,
        @Size(max = ProjectConstants.MAX_DESCRIPTION_LENGTH) String description,
        @Size(max = ProjectConstants.MAX_SPEECH_LENGTH) String opening,
        @Size(max = ProjectConstants.MAX_SPEECH_LENGTH) String closing) {
}
