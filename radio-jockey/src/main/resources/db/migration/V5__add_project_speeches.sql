-- the opening and closing speech the radio jockey reads at the start and end of a project's show
ALTER TABLE projects ADD COLUMN opening TEXT;
ALTER TABLE projects ADD COLUMN closing TEXT;
