import { useState } from "react";
import { api } from "../api.js";

export default function StorySidebar({ stories, selectedId, onSelect, onCreated }) {
  const [title, setTitle] = useState("");
  const [synopsis, setSynopsis] = useState("");
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);

  // Instant feedback for duplicates; the server still enforces uniqueness
  const clash = stories.find((s) => s.title.trim().toLowerCase() === title.trim().toLowerCase());

  const submit = async (e) => {
    e.preventDefault();
    setError("");
    setSaving(true);
    try {
      const story = await api.createStory(title, synopsis);
      setTitle("");
      setSynopsis("");
      await onCreated(story);
    } catch (ex) {
      setError(ex.message);
    } finally {
      setSaving(false);
    }
  };

  return (
    <aside className="panel">
      <h2>Stories</h2>
      <form className="stack" onSubmit={submit}>
        <input
          value={title}
          onChange={(e) => setTitle(e.target.value)}
          placeholder="Unique story title"
          maxLength={200}
          required
        />
        <textarea
          value={synopsis}
          onChange={(e) => setSynopsis(e.target.value)}
          placeholder="What's it about? (optional)"
          rows={3}
          maxLength={4000}
        />
        <button type="submit" disabled={saving || !title.trim() || Boolean(clash)}>
          {saving ? "Starting…" : "Start story"}
        </button>
        <p className="error" role="alert">
          {clash ? `"${clash.title}" already exists. Pick a unique title.` : error}
        </p>
      </form>

      <ul className="story-list">
        {stories.map((s) => (
          <li key={s.id}>
            <button className={s.id === selectedId ? "active" : ""} onClick={() => onSelect(s.id)}>
              {s.title}
            </button>
          </li>
        ))}
        {stories.length === 0 && <li className="muted">No stories yet.</li>}
      </ul>
    </aside>
  );
}
