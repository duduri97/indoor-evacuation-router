/// <reference types="vitest/config" />
import { defineConfig } from 'vite';

export default defineConfig({
  base: './',
  server: {
    port: 5175,
    strictPort: true,
    fs: { allow: ['..'] }, // the building file is shared with the server, one folder up
    proxy: { '/api': 'http://127.0.0.1:8083' }, // used by `npm run dev:server`
  },
  build: { chunkSizeWarningLimit: 900 },
  test: { environment: 'node', include: ['src/**/*.test.ts'] },
});
