import { useCallback, useEffect, useState } from "react";
import { createProject, listProjects } from "../api.js";
import ProjectDetail from "./ProjectDetail.jsx";

const MAX_NAME = 100;
const MAX_DESCRIPTION = 1000;
const MAX_SPEECH = 5000;

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" });

export default function Project() {
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [opening, setOpening] = useState("");
  const [closing, setClosing] = useState("");
  const [status, setStatus] = useState("idle"); // idle | saving | done | error
  const [error, setError] = useState("");
  const [created, setCreated] = useState(null);

  const [projects, setProjects] = useState(null);
  const [listError, setListError] = useState("");
  const [open, setOpen] = useState(null);

  const load = useCallback(() => {
    setListError("");
    listProjects()
      .then(setProjects)
      .catch((err) => setListError(err.message));
  }, []);

  useEffect(load, [load]);

  function edit(setter) {
    return (event) => {
      setter(event.target.value);
      if (status !== "saving") setStatus("idle");
    };
  }

  async function submit(event) {
    event.preventDefault();
    if (!name.trim()) return;
    setStatus("saving");
    setError("");
    try {
      const project = await createProject(name.trim(), description.trim(), opening.trim(), closing.trim());
      setCreated(project);
      setStatus("done");
      setName("");
      setDescription("");
      setOpening("");
      setClosing("");
      setProjects((current) => [project, ...(current ?? [])]);
    } catch (err) {
      setError(err.message);
      setStatus("error");
    }
  }

  if (open) {
    return (
      <ProjectDetail
        key={open.id}
        project={open}
        onBack={() => setOpen(null)}
        onUpdated={(updated) => {
          setOpen(updated);
          setProjects((current) => current?.map((p) => (p.id === updated.id ? updated : p)) ?? current);
        }}
      />
    );
  }

  return (
    <>
      <section className="card">
        <h2>Project</h2>
        <p className="hint">Give your project a name. The description, opening and closing speeches are optional.</p>

        <form onSubmit={submit} className="project-form">
          <label>
            <span>Name</span>
            <input
              type="text"
              value={name}
              maxLength={MAX_NAME}
              required
              autoFocus
              onChange={edit(setName)}
            />
          </label>

          <label>
            <span>Description</span>
            <textarea rows={4} value={description} maxLength={MAX_DESCRIPTION} onChange={edit(setDescription)} />
          </label>

          <label>
            <span>Opening</span>
            <textarea
              rows={5}
              value={opening}
              maxLength={MAX_SPEECH}
              placeholder="What the radio jockey says to open the show"
              onChange={edit(setOpening)}
            />
          </label>

          <label>
            <span>Closing</span>
            <textarea
              rows={5}
              value={closing}
              maxLength={MAX_SPEECH}
              placeholder="What the radio jockey says to close the show"
              onChange={edit(setClosing)}
            />
          </label>

          <div className="form-actions">
            <button type="submit" disabled={!name.trim() || status === "saving"}>
              {status === "saving" ? "Saving…" : "Add project"}
            </button>
          </div>
        </form>

        {status === "error" && <p className="message error">{error}</p>}
        {status === "done" && created && (
          <p className="message success">
            Project <strong>{created.name}</strong> added.
          </p>
        )}
      </section>

      <section className="card">
        <div className="card-heading">
          <h2>Projects</h2>
          <button type="button" className="secondary" onClick={load}>
            Refresh
          </button>
        </div>

        {listError && <p className="message error">{listError}</p>}
        {!listError && projects === null && <p className="hint">Loading…</p>}
        {projects?.length === 0 && <p className="hint">No projects yet. Add your first one above.</p>}

        {projects?.length > 0 && (
          <ul className="file-list project-list">
            {projects.map((project) => (
              <li key={project.id}>
                <button type="button" className="project-item" onClick={() => setOpen(project)}>
                  <span className="project-name">{project.name}</span>
                  {project.description && <span className="project-description">{project.description}</span>}
                  <span className="file-meta">{dateFormat.format(new Date(project.createdAt))}</span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>
    </>
  );
}
