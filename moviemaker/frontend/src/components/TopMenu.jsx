import { useEffect, useRef, useState } from "react";
import { routes } from "../route.js";

/**
 * Top navigation. "Stories" is a dropdown listing every story for quick switching,
 * with a link to the full Stories page at the bottom.
 */
export default function TopMenu({ route, stories, aiStatus }) {
  const [open, setOpen] = useState(false);
  const menuRef = useRef(null);

  // Close on outside click, Escape, or navigation
  useEffect(() => {
    if (!open) return;
    const onClick = (e) => !menuRef.current?.contains(e.target) && setOpen(false);
    const onKey = (e) => e.key === "Escape" && setOpen(false);
    document.addEventListener("mousedown", onClick);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("mousedown", onClick);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);
  useEffect(() => setOpen(false), [route]);

  const storiesActive = route.page === "stories" || Boolean(route.storyId);

  return (
    <header className="topbar">
      <a className="brand" href={routes.studio}>
        🎬 MovieMaker
      </a>

      <nav className="menu" aria-label="Main">
        <a href={routes.studio} className={route.page === "studio" && !route.storyId ? "active" : ""}>
          Studio
        </a>

        <div className="dropdown" ref={menuRef}>
          <button
            className={`menu-button ${storiesActive ? "active" : ""}`}
            aria-haspopup="true"
            aria-expanded={open}
            onClick={() => setOpen((o) => !o)}
          >
            Stories <span className="count">{stories.length}</span> ▾
          </button>
          {open && (
            <div className="dropdown-panel" role="menu">
              {stories.length === 0 ? (
                <p className="muted dropdown-empty">No stories yet.</p>
              ) : (
                <ul>
                  {stories.map((s) => (
                    <li key={s.id}>
                      <a
                        role="menuitem"
                        href={routes.story(s.id)}
                        className={s.id === route.storyId ? "active" : ""}
                      >
                        <span className="title">{s.title}</span>
                        <span className="muted small">{castLabel(s.characterCount)}</span>
                      </a>
                    </li>
                  ))}
                </ul>
              )}
              <a role="menuitem" className="dropdown-footer" href={routes.stories}>
                View all stories →
              </a>
            </div>
          )}
        </div>
      </nav>

      <AiStatus status={aiStatus} />
    </header>
  );
}

export function castLabel(n) {
  return n === 1 ? "1 character" : `${n ?? 0} characters`;
}

function AiStatus({ status }) {
  const text = { checking: "checking AI…", ok: "AI service ready", bad: "AI service offline" }[status.state];
  return (
    <span className={`pill ${status.state}`} title={status.message}>
      {text}
    </span>
  );
}
