export default function VoiceSelect({ voices, value, onChange }) {
  return (
    <select value={value} onChange={onChange} required>
      {voices.map((v) => (
        <option key={v.id} value={v.id}>
          {v.label} ({v.id.split("_").pop()})
        </option>
      ))}
    </select>
  );
}
