import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const backend = process.env.BACKEND_URL ?? "http://localhost:8080";

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // Listen on all interfaces so other machines on the network can open http://<this-machine-ip>:5173
    host: true,
    // Vite rejects unknown Host headers by default; allow LAN IPs and hostnames such as "mylaptop.local".
    // API calls still go through the proxy below, so the browser never needs to reach port 8080 directly.
    allowedHosts: true,
    // In dev, forward API and media calls to Spring Boot so there's no CORS to configure
    proxy: {
      "/api": backend,
      "/media": backend,
    },
  },
  build: {
    // `npm run build` puts the app where Spring Boot serves static files, so one jar ships both
    outDir: "../src/main/resources/static",
    emptyOutDir: true,
  },
});
