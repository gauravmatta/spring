import { useState } from "react";
import Library from "./components/Library.jsx";
import Project from "./components/Project.jsx";
import SongListUpload from "./components/SongListUpload.jsx";
import VoiceSamples from "./components/VoiceSamples.jsx";

const TABS = [
  { id: "upload", label: "Upload" },
  { id: "library", label: "Library" },
  { id: "project", label: "Project" },
  { id: "voices", label: "Voices" },
];

export default function App() {
  const [tab, setTab] = useState("upload");

  return (
    <>
      <header className="site-header">
        <h1>RagMala</h1>
        <p>Your songs, strung together by movie</p>
        <nav className="tabs" aria-label="Pages">
          {TABS.map(({ id, label }) => (
            <button
              key={id}
              type="button"
              className={tab === id ? "active" : ""}
              aria-current={tab === id ? "page" : undefined}
              onClick={() => setTab(id)}
            >
              {label}
            </button>
          ))}
        </nav>
      </header>
      <main className="app">
        {tab === "upload" && <SongListUpload />}
        {tab === "library" && <Library />}
        {tab === "project" && <Project />}
        {tab === "voices" && <VoiceSamples />}
      </main>
    </>
  );
}
