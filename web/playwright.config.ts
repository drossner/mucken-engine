import { defineConfig, devices } from '@playwright/test'

const backendPort = process.env.MUCKEN_TEST_BACKEND_PORT || '18081'
const frontendPort = process.env.MUCKEN_TEST_FRONTEND_PORT || '13000'

export default defineConfig({
  testDir: './tests/e2e',
  fullyParallel: false,
  workers: 1,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  use: {
    baseURL: `http://localhost:${frontendPort}`,
    trace: 'retain-on-failure'
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
    { name: 'mobile', use: { ...devices['Pixel 7'] } }
  ],
  webServer: [
    {
      command: '../gradlew -p .. run --no-daemon',
      url: `http://localhost:${backendPort}/health`,
      timeout: 120_000,
      env: {
        PORT: backendPort,
        MODEL_PATH_MUCK: '/nonexistent/test-model.bin',
        MODEL_PATH_WENZ: '/nonexistent/test-model.bin',
        MODEL_PATH_BIDDING: '/nonexistent/test-model.bin'
      }
    },
    {
      command: `npm run dev -- --host localhost --port ${frontendPort}`,
      url: `http://localhost:${frontendPort}`,
      timeout: 60_000,
      env: {
        NUXT_PUBLIC_GAME_SOCKET_URL: `ws://localhost:${backendPort}/game`,
        MUCKEN_DEV_BACKEND_URL: `http://localhost:${backendPort}`
      }
    }
  ]
})
