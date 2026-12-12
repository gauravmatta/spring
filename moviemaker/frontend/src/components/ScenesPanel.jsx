import { useCallback, useEffect, useState } from "react";
import { api } from "../api.js";
import SceneForm from "./SceneForm.jsx";
import SceneCard from "./SceneCard.jsx";

const POLL_MS = 4000;

/** Scenes of a story: add them, pick their sprites and length, and render them into video. */
export default function ScenesPanel({ storyId, characters }) {
  const [scenes, setScenes] = useState(null);
  const [error, setError] = useState("");
  const [editing, setEditing] = useState(null); // scene being edited, or null

  const load = useCallback(
    () =>
      api
        .listScenes(storyId)
        .then((s) => {
          setScenes(s);
          setError("");
        })
        .catch((e) => setError(e.message)),
    [storyId]
  );

  useEffect(() => {
    load();
  }, [load]);

  // While anything is rendering, keep progress fresh
  const busy = scenes?.some((s) => s.status === "QUEUED" || s.status === "RENDERING");
  useEffect(() => {
    if (!busy) return;
    const t = setInterval(load, POLL_MS);
    return () => clearInterval(t);
  }, [busy, load]);

  const upsert = (scene) =>
    setScenes((list) =>
      [...list.filter((s) => s.id !== scene.id), scene].sort((a, b) => a.sceneIndex - b.sceneIndex)
    );
  const remove = (id) => setScenes((list) => list.filter((s) => s.id !== id));

  if (!scenes) return <p className="muted">{error || "Loading scenes…"}</p>;

  const usedIndexes = scenes.filter((s) => s.id !== editing?.id).map((s) => s.sceneIndex);
  const nextIndex = scenes.length ? Math.max(...scenes.map((s) => s.sceneIndex)) + 1 : 1;
  const withSprites = characters.filter((c) => c.spriteUrl);

  return (
    <div className="scenes">
      <h3 className="section-title">Scenes</h3>
      {withSprites.length === 0 ? (
        <p className="muted">Generate at least one character sprite above, then add scenes here.</p>
      ) : (
        <SceneForm
          key={editing?.id ?? "new"}
          storyId={storyId}
          characters={withSprites}
          scene={editing}
          defaultIndex={nextIndex}
          usedIndexes={usedIndexes}
          onSaved={(s) => {
            upsert(s);
            setEditing(null);
          }}
          onCancelEdit={() => setEditing(null)}
        />
      )}
      {error && <p className="error">{error}</p>}

      <div className="scene-list">
        {scenes.map((s) => (
          <SceneCard
            key={s.id}
            scene={s}
            characters={characters}
            onChange={upsert}
            onDeleted={remove}
            onEdit={() => setEditing(s)}
            editing={editing?.id === s.id}
          />
        ))}
      </div>
      {scenes.length === 0 && withSprites.length > 0 && <p className="muted">No scenes yet.</p>}
    </div>
  );
}
