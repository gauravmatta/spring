import { useCallback, useEffect, useState } from "react";
import { api, FALLBACK_VOICES } from "./api.js";
import { navigate, routes, useRoute } from "./route.js";
import TopMenu from "./components/TopMenu.jsx";
import StoriesPage from "./components/StoriesPage.jsx";
import StorySidebar from "./components/StorySidebar.jsx";
import StoryView from "./components/StoryView.jsx";

export default function App() {
  const route = useRoute();
  const [stories, setStories] = useState([]);
  const [storiesLoading, setStoriesLoading] = useState(true);
  const [voices, setVoices] = useState(FALLBACK_VOICES);
  const [aiStatus, setAiStatus] = useState({ state: "checking" });

  const refreshStories = useCallback(
    () =>
      api
        .listStories()
        .then(setStories)
        .catch(() => setStories([]))
        .finally(() => setStoriesLoading(false)),
    []
  );

  useEffect(() => {
    refreshStories();
    api
      .voices()
      .then((v) => {
        setVoices(v);
        setAiStatus({ state: "ok" });
      })
      .catch((e) => setAiStatus({ state: "bad", message: e.message }));
  }, [refreshStories]);

  // Character counts shown in the menu change as the cast changes
  useEffect(() => {
    if (route.page === "stories") refreshStories();
  }, [route, refreshStories]);

  const openStory = useCallback((id) => navigate(id ? routes.story(id) : routes.studio), []);
  const clearSelection = useCallback(() => navigate(routes.studio), []);

  const onStoryCreated = async (story) => {
    await refreshStories();
    openStory(story.id);
  };

  return (
    <>
      <TopMenu route={route} stories={stories} aiStatus={aiStatus} />
      {route.page === "stories" ? (
        <main className="page">
          <StoriesPage stories={stories} loading={storiesLoading} />
        </main>
      ) : (
        <main className="layout">
          <StorySidebar
            stories={stories}
            selectedId={route.storyId}
            onSelect={openStory}
            onCreated={onStoryCreated}
          />
          {route.storyId ? (
            <StoryView
              key={route.storyId}
              storyId={route.storyId}
              voices={voices}
              onMissing={clearSelection}
              onCastChanged={refreshStories}
            />
          ) : (
            <section className="panel empty">
              <p>Start a story, or pick one from the Stories menu, to cast its characters.</p>
            </section>
          )}
        </main>
      )}
    </>
  );
}
