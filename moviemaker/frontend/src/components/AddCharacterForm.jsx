import { useState } from "react";
import { api } from "../api.js";
import VoiceSelect from "./VoiceSelect.jsx";

const EMPTY = {
  name: "",
  description: "",
  voicePreset: "v2/en_speaker_7",
  voiceSampleText: "Hello! I'm not a cucumber, I'm a pickle. There's a difference! [laughs]",
};

export default function AddCharacterForm({ storyId, voices, existingNames, onAdded }) {
  const [form, setForm] = useState(EMPTY);
  const [generate, setGenerate] = useState(true);
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);

  const set = (field) => (e) => setForm((f) => ({ ...f, [field]: e.target.value }));
  const clash = existingNames.some((n) => n.trim().toLowerCase() === form.name.trim().toLowerCase());

  const submit = async (e) => {
    e.preventDefault();
    setError("");
    setSaving(true);
    try {
      const created = await api.addCharacter(storyId, form);
      onAdded(created, generate);
      // Keep voice choice and line: handy when casting several characters in a row
      setForm((f) => ({ ...f, name: "", description: "" }));
    } catch (ex) {
      setError(ex.message);
    } finally {
      setSaving(false);
    }
  };

  return (
    <details className="add-character" open>
      <summary>Add a character</summary>
      <form className="grid" onSubmit={submit}>
        <label>
          Name
          <input value={form.name} onChange={set("name")} maxLength={120} required placeholder="Gerald the Pickle" />
        </label>
        <label>
          Voice
          <VoiceSelect voices={voices} value={form.voicePreset} onChange={set("voicePreset")} />
        </label>
        <label className="wide">
          Look (age, build, face, hair, clothes: the more detail, the more lifelike the sprite)
          <textarea
            value={form.description}
            onChange={set("description")}
            rows={2}
            maxLength={2000}
            required
            placeholder="a grumpy green pickle wearing oversized sunglasses and a tiny top hat"
          />
        </label>
        <label className="wide">
          Signature line (used for the voice sample)
          <input value={form.voiceSampleText} onChange={set("voiceSampleText")} maxLength={500} required />
        </label>
        <label className="wide check">
          <input type="checkbox" checked={generate} onChange={(e) => setGenerate(e.target.checked)} />
          Generate sprite and voice right away
        </label>
        <button type="submit" className="wide" disabled={saving || clash}>
          {saving ? "Adding…" : "Add character"}
        </button>
        <p className="error wide" role="alert">
          {clash ? `This story already has a character named "${form.name.trim()}".` : error}
        </p>
      </form>
      <p className="hint">
        Voice tip: Bark understands <code>[laughs]</code>, <code>[sighs]</code>, <code>[gasps]</code>,{" "}
        <code>...</code> for hesitation and <code>♪</code> around sung words.
      </p>
    </details>
  );
}
