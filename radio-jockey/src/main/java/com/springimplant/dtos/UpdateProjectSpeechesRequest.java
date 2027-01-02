package com.springimplant.dtos;

import com.springimplant.constants.ProjectConstants;

import jakarta.validation.constraints.Size;

/** Both speeches are replaced; a blank or missing value clears that speech. */
public record UpdateProjectSpeechesRequest(
        @Size(max = ProjectConstants.MAX_SPEECH_LENGTH) String opening,
        @Size(max = ProjectConstants.MAX_SPEECH_LENGTH) String closing) {
}
