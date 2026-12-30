package com.springimplant.dtos;

import jakarta.validation.constraints.NotBlank;

public record ScriptRequest(@NotBlank String song, @NotBlank String movie) {
}
