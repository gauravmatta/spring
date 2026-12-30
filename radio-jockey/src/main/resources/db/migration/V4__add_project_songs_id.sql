-- each song added to a project gets its own id; the saved radio jockey script is named after it
ALTER TABLE project_songs ADD COLUMN id BIGINT GENERATED ALWAYS AS IDENTITY;
ALTER TABLE project_songs ADD CONSTRAINT project_songs_id_key UNIQUE (id);
