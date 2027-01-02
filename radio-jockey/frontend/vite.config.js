import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const backend = process.env.BACKEND_URL ?? "http://localhost:8080";

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // Listen on all network interfaces so other machines can open http://<this-machine>:5173
    host: true,
    // In dev, forward API calls to Spring Boot so there's no CORS to configure
    proxy: {
      "/api": backend,
    },
  },
  preview: {
    port: 4173,
    host: true,
    proxy: {
      "/api": backend,
    },
  },
  build: {
    // `npm run build` puts the app where Spring Boot serves static files, so one jar ships both
    outDir: "../src/main/resources/static",
    emptyOutDir: true,
  },
});
