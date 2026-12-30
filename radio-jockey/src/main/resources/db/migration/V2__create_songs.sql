CREATE TABLE songs (
    id    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name  VARCHAR(255) NOT NULL,
    movie VARCHAR(255) NOT NULL
);

-- the same song from the same movie is stored once, however many lists it appears in
CREATE UNIQUE INDEX songs_name_movie_lower_key ON songs (lower(name), lower(movie));
