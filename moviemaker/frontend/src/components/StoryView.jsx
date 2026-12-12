import { useEffect, useState } from "react";
import { api } from "../api.js";
import AddCharacterForm from "./AddCharacterForm.jsx";
import CharacterCard from "./CharacterCard.jsx";
import ScenesPanel from "./ScenesPanel.jsx";

export default function StoryView({ storyId, voices, onMissing, onCastChanged }) {
  const [story, setStory] = useState(null);
  const [error, setError] = useState("");
  // Characters just added with "generate right away" ticked; their cards kick off generation on mount
  const [autoGenerate, setAutoGenerate] = useState(() => new Set());

  useEffect(() => {
    let cancelled = false;
    api
      .getStory(storyId)
      .then((s) => !cancelled && setStory(s))
      .catch((e) => {
        if (cancelled) return;
        if (e.message.includes("not found")) onMissing();
        else setError(e.message);
      });
    return () => {
      cancelled = true;
    };
  }, [storyId, onMissing]);

  if (error) return <section className="panel error">{error}</section>;
  if (!story) return <section className="panel empty muted">Loading…</section>;

  const replaceCharacter = (updated) =>
    setStory((s) => ({ ...s, characters: s.characters.map((c) => (c.id === updated.id ? updated : c)) }));

  const removeCharacter = (id) => {
    setStory((s) => ({ ...s, characters: s.characters.filter((c) => c.id !== id) }));
    onCastChanged?.();
  };

  const addCharacter = (created, generate) => {
    if (generate) setAutoGenerate((set) => new Set(set).add(created.id));
    setStory((s) => ({ ...s, characters: [...s.characters, created] }));
    onCastChanged?.();
  };

  return (
    <section className="panel">
      <h2>{story.title}</h2>
      {story.synopsis && <p className="muted">{story.synopsis}</p>}

      <AddCharacterForm
        storyId={story.id}
        voices={voices}
        existingNames={story.characters.map((c) => c.name)}
        onAdded={addCharacter}
      />

      <div className="cast">
        {story.characters.map((c) => (
          <CharacterCard
            key={c.id}
            character={c}
            voices={voices}
            autoGenerate={autoGenerate.has(c.id)}
            onChange={replaceCharacter}
            onDeleted={removeCharacter}
          />
        ))}
      </div>
      {story.characters.length === 0 && <p className="muted">No characters yet. Add your first one above.</p>}

      <ScenesPanel storyId={story.id} characters={story.characters} />
    </section>
  );
}
