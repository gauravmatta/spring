import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Dev server on :5173, proxying /api to the Spring Boot backend on :8080 (no CORS config needed).
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
})
