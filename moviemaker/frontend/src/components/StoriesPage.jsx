import { useMemo, useState } from "react";
import { routes } from "../route.js";
import { castLabel } from "./TopMenu.jsx";

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: "medium" });

/** Full list of all stories, opened from the "Stories" menu. */
export default function StoriesPage({ stories, loading }) {
  const [query, setQuery] = useState("");

  const shown = useMemo(() => {
    const q = query.trim().toLowerCase();
    return q
      ? stories.filter((s) => s.title.toLowerCase().includes(q) || s.synopsis?.toLowerCase().includes(q))
      : stories;
  }, [stories, query]);

  return (
    <section className="panel stories-page">
      <div className="page-head">
        <h2>All stories</h2>
        <a className="button" href={routes.studio}>
          + New story
        </a>
      </div>

      {stories.length > 0 && (
        <input
          type="search"
          className="search"
          placeholder="Search by title or synopsis"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
      )}

      {loading ? (
        <p className="muted">Loading…</p>
      ) : stories.length === 0 ? (
        <p className="muted">
          No stories yet. <a href={routes.studio}>Start your first one.</a>
        </p>
      ) : shown.length === 0 ? (
        <p className="muted">No stories match "{query}".</p>
      ) : (
        <ul className="story-grid">
          {shown.map((s) => (
            <li key={s.id}>
              <a className="story-tile" href={routes.story(s.id)}>
                <h3>{s.title}</h3>
                <p className="muted synopsis">{s.synopsis || "No synopsis yet."}</p>
                <p className="meta muted small">
                  {castLabel(s.characterCount)} · started {dateFormat.format(new Date(s.createdAt))}
                </p>
              </a>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
