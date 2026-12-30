-- one project has many songs; a song may be in several projects
CREATE TABLE project_songs (
    project_id BIGINT      NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    song_id    BIGINT      NOT NULL REFERENCES songs (id) ON DELETE CASCADE,
    added_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (project_id, song_id)
);

CREATE INDEX project_songs_song_id_idx ON project_songs (song_id);
