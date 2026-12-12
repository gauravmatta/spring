-- Spoken lines of a scene, played one after another in `position` order. Each is voiced with the
-- speaking character's voice preset when the scene is rendered.
CREATE TABLE scene_dialogue (
    scene_id      UUID         NOT NULL REFERENCES scene (id) ON DELETE CASCADE,
    position      INT          NOT NULL,
    character_id  UUID         NOT NULL REFERENCES story_character (id) ON DELETE CASCADE,
    line          VARCHAR(500) NOT NULL,
    PRIMARY KEY (scene_id, position)
);
