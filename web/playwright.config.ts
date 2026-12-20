import { defineConfig, devices } from '@playwright/test'

export default defineConfig({
  testDir: './tests/e2e',
  fullyParallel: false,
  workers: 1,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  use: {
    baseURL: 'http://localhost:3000',
    trace: 'retain-on-failure'
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
    { name: 'mobile', use: { ...devices['Pixel 7'] } }
  ],
  webServer: [
    {
      command: '../gradlew -p .. run --no-daemon',
      url: 'http://localhost:8080/health',
      timeout: 120_000,
      env: {
        PORT: '8080',
        MODEL_PATH_MUCK: '/nonexistent/test-model.bin',
        MODEL_PATH_WENZ: '/nonexistent/test-model.bin'
      }
    },
    {
      command: 'npm run dev -- --host localhost',
      url: 'http://localhost:3000',
      timeout: 60_000
    }
  ]
})
