package com.moviemaker.dto;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.UUID;

/** One spoken line of a scene: who says it and what they say. */
@Embeddable
public record DialogueLine(
        @Column(name = "character_id", nullable = false) UUID characterId,
        @Column(name = "line", nullable = false, length = MAX_LENGTH) String text) {

    public static final int MAX_LENGTH = 500;
    public static final int MAX_LINES = 30;
}
