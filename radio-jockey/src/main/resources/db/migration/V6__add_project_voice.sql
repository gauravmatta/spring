-- the voice sample (file name in the voice samples folder) used to generate the project's episode; only one for now
ALTER TABLE projects ADD COLUMN voice VARCHAR(255);
