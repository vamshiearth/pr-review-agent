import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

// The development server uses the ports in the .env file of the repository.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '..', '');
  const api = { target: `http://localhost:${env.PORT || 8080}`, changeOrigin: true };
  return {
    plugins: [react()],
    server: { port: Number(env.WEB_PORT || 5173), strictPort: true, proxy: { '/api': api, '/auth': api } },
  };
});
