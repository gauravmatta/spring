package com.springimplant.dtos;

import jakarta.validation.constraints.NotNull;

public record SegmentScriptRequest(@NotNull Long projectId, @NotNull SegmentKind kind) {
}
