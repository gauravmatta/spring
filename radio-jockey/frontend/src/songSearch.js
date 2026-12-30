// Lower-case, drop accents and punctuation so "O'Romeo" is found by "oromeo" and "Tujhko" by "TUJHKO".
function normalize(text) {
  return text
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, "")
    .replace(/\s+/g, " ")
    .trim();
}

// Lower is better: 0 song starts with the text, 1 a song word starts with it, 2 song contains it, 3 only the movie matches.
function rank(song, query, tokens) {
  const name = normalize(song.name);
  const movie = normalize(song.movie);
  if (!tokens.every((t) => name.includes(t) || movie.includes(t))) return -1;
  if (name.startsWith(query)) return 0;
  if (tokens.every((t) => name.split(" ").some((w) => w.startsWith(t)))) return 1;
  if (tokens.every((t) => name.includes(t))) return 2;
  return 3;
}

/**
 * Songs matching what was typed, best matches first. Every word typed must appear in the song name
 * or its movie, in any order. With nothing typed, all songs are returned unchanged.
 */
export function searchSongs(songs, text) {
  const query = normalize(text);
  if (!query) return songs;
  const tokens = query.split(" ");
  return songs
    .map((song, index) => ({ song, index, score: rank(song, query, tokens) }))
    .filter((r) => r.score >= 0)
    .sort((a, b) => a.score - b.score || a.index - b.index)
    .map((r) => r.song);
}
