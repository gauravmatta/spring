-- A scene is one shot of the movie: a description, the characters (sprites) in it, and how long it runs.
CREATE TABLE scene (
    id                UUID PRIMARY KEY,
    story_id          UUID          NOT NULL REFERENCES story (id) ON DELETE CASCADE,
    scene_index       INT           NOT NULL CHECK (scene_index >= 1),
    description       VARCHAR(4000) NOT NULL,
    duration_seconds  INT           NOT NULL CHECK (duration_seconds BETWEEN 5 AND 300),

    -- Rendering is a long background job; these columns track it
    status            VARCHAR(20)   NOT NULL DEFAULT 'DRAFT',
    progress_done     INT           NOT NULL DEFAULT 0,
    progress_total    INT           NOT NULL DEFAULT 0,
    status_message    VARCHAR(2000),
    video_path        VARCHAR(1000),
    render_path       VARCHAR(1000),
    render_started_at TIMESTAMPTZ,
    render_ended_at   TIMESTAMPTZ,

    created_at        TIMESTAMPTZ   NOT NULL,
    updated_at        TIMESTAMPTZ   NOT NULL,

    CONSTRAINT ux_scene_story_index UNIQUE (story_id, scene_index)
);

CREATE INDEX ix_scene_story ON scene (story_id);

-- Which sprites appear in a scene, left to right in the order chosen
CREATE TABLE scene_character (
    scene_id      UUID NOT NULL REFERENCES scene (id) ON DELETE CASCADE,
    character_id  UUID NOT NULL REFERENCES story_character (id) ON DELETE CASCADE,
    position      INT  NOT NULL,
    PRIMARY KEY (scene_id, character_id)
);
