import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    // The API runs beside the app, so the browser sees one address and the API needs no allowed origins.
    // The browser tests set the variable, so that their server has no way to the real API.
    proxy: { '/api': process.env.CURIOSITY_API_ADDRESS ?? 'http://127.0.0.1:8080' },
  },
  // size.mjs reads the manifest to know what the first load needs.
  build: { manifest: true },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.{ts,tsx}'],
    setupFiles: ['src/test-setup.ts'],
    // Vitest empties every style sheet, also when a test reads it as text. The contrast is calculated
    // from this one.
    css: { include: [/tokens\.css/] },
  },
})
