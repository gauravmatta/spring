/** Logs each call the UI makes to the backend, so the browser console shows which endpoints are hit. */
function logCall(method, url) {
  console.info(`[API] ${method} ${url}`);
}

async function request(url, options) {
  logCall(options?.method ?? "GET", url);
  const res = await fetch(url, options);
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    throw new Error(data?.message || data?.error || `Request failed (HTTP ${res.status})`);
  }
  return data;
}

export function uploadSongList(file) {
  const body = new FormData();
  body.append("file", file);
  return request("/api/files/upload-song-list", { method: "POST", body });
}

export function listFiles() {
  return request("/api/files");
}

export function getSongs(filename) {
  return request(`/api/files/${encodeURIComponent(filename)}/songs`);
}

export function fileUrl(filename) {
  return `/api/files/${encodeURIComponent(filename)}`;
}

function postJson(url, payload) {
  return request(url, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
}

export function generateScript(song, movie) {
  return postJson("/api/scripts/generate", { song, movie });
}

/** Drafts a project's opening or closing speech from its description; kind is "OPENING" or "CLOSING". */
export function generateSegment(projectId, kind) {
  return postJson("/api/scripts/generate-segment", { projectId, kind });
}

export function saveScript(projectSongId, script) {
  return postJson("/api/scripts/save", { projectSongId, script });
}

/** Returns the saved script text, or null when none has been saved for this project song yet. */
export async function getSavedScript(projectSongId) {
  const params = new URLSearchParams({ projectSongId });
  logCall("GET", `/api/scripts?${params}`);
  const res = await fetch(`/api/scripts?${params}`);
  if (res.status === 404) return null;
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    throw new Error(data?.message || data?.error || `Request failed (HTTP ${res.status})`);
  }
  return data.script;
}

export function createProject(name, description) {
  return postJson("/api/projects", { name, description });
}

export function updateProjectSpeeches(projectId, opening, closing) {
  return request(`/api/projects/${projectId}/speeches`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ opening, closing }),
  });
}

export function updateProjectVoice(projectId, voice) {
  return request(`/api/projects/${projectId}/voice`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ voice }),
  });
}

export function listProjects() {
  return request("/api/projects");
}

export function listSongs() {
  return request("/api/songs");
}

export function listProjectSongs(projectId) {
  return request(`/api/projects/${projectId}/songs`);
}

export function addProjectSongs(projectId, songIds) {
  return postJson(`/api/projects/${projectId}/songs`, { songIds });
}

export function uploadVoiceSample(file) {
  const body = new FormData();
  body.append("file", file);
  return request("/api/voice-samples", { method: "POST", body });
}

export function listVoiceSamples() {
  return request("/api/voice-samples");
}

export function voiceSampleUrl(filename) {
  return `/api/voice-samples/${encodeURIComponent(filename)}`;
}
