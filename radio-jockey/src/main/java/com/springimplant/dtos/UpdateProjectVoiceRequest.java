package com.springimplant.dtos;

import com.springimplant.constants.ProjectConstants;

import jakarta.validation.constraints.Size;

/** @param voice file name of an uploaded voice sample; blank or missing clears the project's voice */
public record UpdateProjectVoiceRequest(@Size(max = ProjectConstants.MAX_VOICE_LENGTH) String voice) {
}
