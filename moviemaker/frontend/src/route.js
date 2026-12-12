import { useEffect, useState } from "react";

// Tiny hash router: "#/" studio, "#/stories" all stories, "#/stories/<id>" one story.
// Hash-based so Spring Boot serves every page from "/" with no extra mapping.

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function parseRoute(hash = location.hash) {
  const path = hash.replace(/^#\/?/, "");
  if (path === "stories") return { page: "stories" };
  const match = path.match(/^stories\/(.+)$/);
  if (match) return { page: "studio", storyId: match[1] };
  if (UUID.test(path)) return { page: "studio", storyId: path }; // old "#<id>" links
  return { page: "studio", storyId: null };
}

export const routes = {
  studio: "#/",
  stories: "#/stories",
  story: (id) => `#/stories/${id}`,
};

export function navigate(href) {
  if (location.hash !== href) location.hash = href;
}

export function useRoute() {
  const [route, setRoute] = useState(() => parseRoute());
  useEffect(() => {
    const onHash = () => setRoute(parseRoute());
    addEventListener("hashchange", onHash);
    return () => removeEventListener("hashchange", onHash);
  }, []);
  return route;
}
