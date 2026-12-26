import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

// The development server uses the ports in the .env file of the repository.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '..', '')
  const api = { target: `http://localhost:${env.PORT || 8080}`, changeOrigin: true }
  return {
    plugins: [react()],
    // three.js is large, but it loads after the front page's first words and never inside the app.
    build: { chunkSizeWarningLimit: 900 },
    server: { port: Number(env.WEB_PORT || 5173), strictPort: true, proxy: { '/api': api, '/auth': api } },
  }
})
