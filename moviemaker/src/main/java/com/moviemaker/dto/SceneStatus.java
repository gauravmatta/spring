package com.moviemaker.dto;

public enum SceneStatus {
    /** Saved, never rendered (or edited since the last render). */
    DRAFT,
    /** Waiting for the GPU; another scene is rendering. */
    QUEUED,
    RENDERING,
    DONE,
    FAILED,
    CANCELLED;

    public boolean isActive() {
        return this == QUEUED || this == RENDERING;
    }
}
