import { defineConfig } from '@playwright/test'

const address = process.env.APP_URL ?? 'http://127.0.0.1:4173'

/** The tests run against the finished website and play the server themselves, so nothing else has to run. */
export default defineConfig({
  testDir: 'e2e',
  timeout: 60_000,
  expect: { timeout: 15_000 },
  reporter: [['list']],
  use: {
    baseURL: address,
    screenshot: 'only-on-failure',
    launchOptions: { executablePath: process.env.CHROME_PATH, args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] },
  },
  webServer: process.env.APP_URL ? undefined : { command: 'npx vite preview --host 127.0.0.1 --port 4173 --strictPort', url: address, reuseExistingServer: true },
})
