import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// https://vite.dev/config/
// The dev server proxies the API to a locally running kb-server (KB_SERVER_URL, default :8091), as
// nginx does in the Docker image, so the app always calls the relative /api/kb.
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': process.env.KB_SERVER_URL ?? 'http://localhost:8091',
    },
  },
})
