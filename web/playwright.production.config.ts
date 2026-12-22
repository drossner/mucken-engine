import { defineConfig, devices } from '@playwright/test'

export default defineConfig({
  testDir: './tests/production',
  workers: 1,
  timeout: 30_000,
  expect: { timeout: 10_000 },
  use: {
    baseURL: 'http://localhost:18090',
    trace: 'retain-on-failure'
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
    { name: 'mobile', use: { ...devices['Pixel 7'] } }
  ],
  webServer: {
    // Test the same serving path as Docker, not Nuxt's development asset server.
    command: 'java -jar ../build/libs/engine-1.0-SNAPSHOT-all.jar',
    url: 'http://localhost:18090/health',
    timeout: 30_000,
    env: {
      PORT: '18090',
      MODEL_PATH_MUCK: '/nonexistent/test-model.bin',
      MODEL_PATH_WENZ: '/nonexistent/test-model.bin',
      MODEL_PATH_BIDDING: '/nonexistent/test-model.bin'
    }
  }
})
