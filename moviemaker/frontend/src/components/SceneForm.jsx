import { useState } from "react";
import { api, SCENE_MAX_SECONDS, SCENE_MIN_SECONDS } from "../api.js";
import { formatDuration } from "./SceneCard.jsx";
import { CLIP_SECONDS, clipsFor, lengthThatFits, speechSeconds, videoSeconds } from "../sceneTiming.js";

const PRESETS = [5, 15, 30, 60, 120, 300];
const SLIDER = { step: 5, max: SCENE_MAX_SECONDS };

/**
 * Warns when the dialogue probably won't fit in the video. It's an estimate (Bark's pace varies), so it never blocks
 * saving; the render itself voices the lines first and stops within seconds if they really don't fit.
 */
function dialogueFit(lines, seconds) {
  if (lines.length === 0) return null;
  const speech = speechSeconds(lines);
  const video = videoSeconds(seconds);
  if (speech.high <= video) return null;
  const fits = lengthThatFits(speech.high, SLIDER);
  const advice = fits ? ` Make the scene at least ${formatDuration(fits)} or shorten the lines.` : " Shorten the lines.";
  const est = `about ${speech.low.toFixed(0)}–${speech.high.toFixed(0)} s to speak`;
  return speech.low > video
    ? { level: "error", text: `The dialogue won't fit: it takes ${est}, but the video is ${video.toFixed(1)} s.${advice}` }
    : {
        level: "warn",
        text: `The dialogue might not fit: it takes ${est} (voices vary), and the video is ${video.toFixed(1)} s. If it runs over, the render stops after voicing.${advice}`,
      };
}

/** Add or edit a scene: index, what happens, how long, and which sprites appear (in order). */
export default function SceneForm({ storyId, characters, scene, defaultIndex, usedIndexes, onSaved, onCancelEdit }) {
  const [index, setIndex] = useState(scene?.sceneIndex ?? defaultIndex);
  const [description, setDescription] = useState(scene?.description ?? "");
  const [seconds, setSeconds] = useState(scene?.durationSeconds ?? 10);
  const [cast, setCast] = useState(scene?.characterIds ?? []);
  const [dialogue, setDialogue] = useState(scene?.dialogue ?? []); // [{characterId, text}], spoken in order
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);

  const clash = usedIndexes.includes(Number(index));
  const toggle = (id) => {
    setCast((c) => (c.includes(id) ? c.filter((x) => x !== id) : [...c, id]));
    setDialogue((d) => d.filter((l) => l.characterId !== id)); // lines of a removed sprite go with it
  };
  const speakers = cast.map((id) => characters.find((c) => c.id === id)).filter(Boolean);
  const addLine = () => setDialogue((d) => [...d, { characterId: speakers[0].id, text: "" }]);
  const editLine = (i, patch) => setDialogue((d) => d.map((l, n) => (n === i ? { ...l, ...patch } : l)));
  const removeLine = (i) => setDialogue((d) => d.filter((_, n) => n !== i));
  const moveLine = (i, by) =>
    setDialogue((d) => {
      const j = i + by;
      if (j < 0 || j >= d.length) return d;
      const next = [...d];
      [next[i], next[j]] = [next[j], next[i]];
      return next;
    });
  const lines = dialogue.filter((l) => l.text.trim());
  const clips = clipsFor(Number(seconds));
  const fit = dialogueFit(lines, Number(seconds));

  const submit = async (e) => {
    e.preventDefault();
    setError("");
    setSaving(true);
    const body = {
      sceneIndex: Number(index),
      description,
      durationSeconds: Number(seconds),
      characterIds: cast,
      dialogue: lines,
    };
    try {
      onSaved(scene ? await api.updateScene(scene.id, body) : await api.createScene(storyId, body));
      if (!scene) {
        setDescription("");
        setCast([]);
        setDialogue([]);
        setIndex((i) => Number(i) + 1);
      }
    } catch (ex) {
      setError(ex.message);
    } finally {
      setSaving(false);
    }
  };

  return (
    <details className="add-character" open>
      <summary>{scene ? `Edit scene ${scene.sceneIndex}` : "Add a scene"}</summary>
      <form className="grid" onSubmit={submit}>
        <label>
          Scene index
          <input
            type="number"
            min={1}
            max={999}
            value={index}
            onChange={(e) => setIndex(e.target.value)}
            required
          />
        </label>
        <label>
          Length: <strong>{formatDuration(Number(seconds))}</strong>
          <input
            type="range"
            min={SCENE_MIN_SECONDS}
            max={SCENE_MAX_SECONDS}
            step={5}
            value={seconds}
            onChange={(e) => setSeconds(Number(e.target.value))}
          />
          <span className="presets">
            {PRESETS.map((p) => (
              <button
                type="button"
                key={p}
                className={`chip ${Number(seconds) === p ? "on" : ""}`}
                onClick={() => setSeconds(p)}
              >
                {formatDuration(p)}
              </button>
            ))}
          </span>
        </label>
        <label className="wide">
          What happens in the scene
          <textarea
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            rows={3}
            maxLength={4000}
            required
            placeholder="Gerald sneaks into the bakery at midnight and tries to steal the giant sandwich while Captain Crumb stands guard"
          />
        </label>
        <fieldset className="wide sprite-picker">
          <legend>
            Sprites in this scene <span className="muted small">(click in the order they stand, left to right)</span>
          </legend>
          {characters.map((c) => {
            const pos = cast.indexOf(c.id);
            return (
              <button
                type="button"
                key={c.id}
                className={`sprite-option ${pos >= 0 ? "on" : ""}`}
                onClick={() => toggle(c.id)}
                aria-pressed={pos >= 0}
              >
                <img src={c.spriteUrl} alt="" />
                <span>{c.name}</span>
                {pos >= 0 && <span className="order">{pos + 1}</span>}
              </button>
            );
          })}
        </fieldset>
        <fieldset className="wide dialogue">
          <legend>
            Dialogue <span className="muted small">(optional, spoken in order in each sprite's voice)</span>
          </legend>
          {speakers.length === 0 && <p className="muted small">Pick the sprites above first.</p>}
          {dialogue.map((l, i) => (
            <div className="dialogue-line" key={i}>
              <select value={l.characterId} onChange={(e) => editLine(i, { characterId: e.target.value })}>
                {speakers.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
              </select>
              <input
                value={l.text}
                maxLength={500}
                placeholder="What they say"
                aria-label={`Line ${i + 1}`}
                onChange={(e) => editLine(i, { text: e.target.value })}
              />
              <button type="button" className="link" onClick={() => moveLine(i, -1)} disabled={i === 0} title="Move up">
                ↑
              </button>
              <button
                type="button"
                className="link"
                onClick={() => moveLine(i, 1)}
                disabled={i === dialogue.length - 1}
                title="Move down"
              >
                ↓
              </button>
              <button type="button" className="link" onClick={() => removeLine(i)} title="Remove line">
                ✕
              </button>
            </div>
          ))}
          <button type="button" className="link" onClick={addLine} disabled={speakers.length === 0}>
            + Add a line
          </button>
          {fit && (
            <p className={`fit-${fit.level} small`} role="status">
              {fit.text}
            </p>
          )}
        </fieldset>
        <p className="hint wide">
          Rendered as {clips} clip{clips === 1 ? "" : "s"} of {CLIP_SECONDS.toFixed(1)} s with Wan 2.2 (
          {videoSeconds(Number(seconds)).toFixed(1)} s of video). On this laptop's GPU
          each clip takes a long time, so a long scene can render for hours. You can leave the page while it runs.
        </p>
        <div className="wide row">
          <button type="submit" disabled={saving || clash || cast.length === 0 || !description.trim()}>
            {saving ? "Saving…" : scene ? "Save scene" : "Add scene"}
          </button>
          {scene && (
            <button type="button" className="link" onClick={onCancelEdit}>
              Cancel edit
            </button>
          )}
        </div>
        <p className="error wide" role="alert">
          {clash ? `Scene ${index} already exists. Pick another index.` : error}
        </p>
      </form>
    </details>
  );
}
