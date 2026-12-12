CREATE TABLE story (
    id          UUID PRIMARY KEY,
    title       VARCHAR(200)  NOT NULL,
    synopsis    VARCHAR(4000),
    created_at  TIMESTAMPTZ   NOT NULL,
    updated_at  TIMESTAMPTZ   NOT NULL
);

-- Titles are unique regardless of case/surrounding whitespace
CREATE UNIQUE INDEX ux_story_title ON story (LOWER(TRIM(title)));

CREATE TABLE story_character (
    id                  UUID PRIMARY KEY,
    story_id            UUID          NOT NULL REFERENCES story (id) ON DELETE CASCADE,
    name                VARCHAR(120)  NOT NULL,
    description         VARCHAR(2000) NOT NULL,
    sprite_prompt       VARCHAR(4000),
    sprite_seed         BIGINT,
    sprite_path         VARCHAR(1000),
    voice_preset        VARCHAR(100)  NOT NULL,
    voice_sample_text   VARCHAR(1000) NOT NULL,
    voice_path          VARCHAR(1000),
    created_at          TIMESTAMPTZ   NOT NULL,
    updated_at          TIMESTAMPTZ   NOT NULL
);

CREATE UNIQUE INDEX ux_character_story_name ON story_character (story_id, LOWER(TRIM(name)));
CREATE INDEX ix_character_story ON story_character (story_id);
