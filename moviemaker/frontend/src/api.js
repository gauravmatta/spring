// Thin wrapper over the Spring Boot REST API. Errors surface the server's ProblemDetail message.

async function request(path, { method = "GET", body } = {}) {
  const res = await fetch(path, {
    method,
    headers: body ? { "Content-Type": "application/json" } : undefined,
    body: body ? JSON.stringify(body) : undefined,
  });
  if (res.status === 204) return null;
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const fieldErrors = data.errors?.map((e) => `${e.field}: ${e.defaultMessage}`).join(", ");
    throw new Error(data.detail || fieldErrors || `Request failed (${res.status})`);
  }
  return data;
}

export const api = {
  listStories: () => request("/api/stories"),
  getStory: (id) => request(`/api/stories/${id}`),
  createStory: (title, synopsis) =>
    request("/api/stories", { method: "POST", body: { title, synopsis } }),

  addCharacter: (storyId, character) =>
    request(`/api/stories/${storyId}/characters`, { method: "POST", body: character }),
  // description (optional) replaces the character's look before the sprite is drawn
  generateSprite: (characterId, description, seed) =>
    request(`/api/characters/${characterId}/sprite`, {
      method: "POST",
      body: { ...(seed == null ? {} : { seed }), ...(description ? { description } : {}) },
    }),
  generateVoice: (characterId, voicePreset, sampleText) =>
    request(`/api/characters/${characterId}/voice`, { method: "POST", body: { voicePreset, sampleText } }),
  deleteCharacter: (characterId) => request(`/api/characters/${characterId}`, { method: "DELETE" }),

  voices: () => request("/api/voices"),

  listScenes: (storyId) => request(`/api/stories/${storyId}/scenes`),
  createScene: (storyId, scene) => request(`/api/stories/${storyId}/scenes`, { method: "POST", body: scene }),
  updateScene: (sceneId, scene) => request(`/api/scenes/${sceneId}`, { method: "PUT", body: scene }),
  renderScene: (sceneId) => request(`/api/scenes/${sceneId}/render`, { method: "POST" }),
  cancelScene: (sceneId) => request(`/api/scenes/${sceneId}/cancel`, { method: "POST" }),
  deleteScene: (sceneId) => request(`/api/scenes/${sceneId}`, { method: "DELETE" }),
};

export const SCENE_MIN_SECONDS = 5;
export const SCENE_MAX_SECONDS = 300;

// Used when the AI service is offline so forms still work; generation will report the real error.
export const FALLBACK_VOICES = Array.from({ length: 10 }, (_, i) => ({
  id: `v2/en_speaker_${i}`,
  label: `Speaker ${i}`,
}));
