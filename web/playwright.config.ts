import { defineConfig, devices } from '@playwright/test'

// Not a port that the app, the API or a preview by hand uses.
const PORT = 4180
const ci = Boolean(process.env.CI)

export default defineConfig({
  testDir: 'e2e',
  fullyParallel: true,
  forbidOnly: ci,
  reporter: ci ? [['github'], ['html', { open: 'never' }]] : 'list',
  use: {
    ...devices['Desktop Chrome'],
    viewport: { width: 1440, height: 900 },
    baseURL: `http://127.0.0.1:${PORT}`,
    trace: 'retain-on-failure',
    launchOptions: {
      args: [
        // The map needs WebGL2, which a machine without a graphics card only draws in software.
        '--enable-unsafe-swiftshader',
        // No name is looked up, so that nothing the stand-in misses can reach the network.
        '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1',
      ],
    },
  },
  webServer: {
    // Built first, so that the tests never see an older app.
    command: `npm run build && npx vite preview --host 127.0.0.1 --port ${PORT} --strictPort`,
    url: `http://127.0.0.1:${PORT}`,
    reuseExistingServer: false,
    timeout: 120_000,
    // Where nothing listens: a request the stand-in misses must not reach an API that happens to run.
    env: { CURIOSITY_API_ADDRESS: 'http://127.0.0.1:9' },
  },
})
