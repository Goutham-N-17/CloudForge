import { defineConfig, devices } from '@playwright/test';

// The browser tests run against a running stack, never against the
// development server: scripts/verify-release.sh starts the release
// stack with the dashboard image, enrolls a node, deploys and then runs
// these tests in the Playwright image with the address, the node name
// and the operator token in the environment.
const baseURL = process.env.CLOUDFORGE_E2E_URL;
if (!baseURL) {
  throw new Error('CLOUDFORGE_E2E_URL names the dashboard, for example http://127.0.0.1:18270');
}

export default defineConfig({
  testDir: './e2e',
  outputDir: process.env.CLOUDFORGE_E2E_OUTPUT ?? 'test-results',
  // One browser on one stack: the tests read the same data, in order.
  fullyParallel: false,
  workers: 1,
  // A failure is reported, never retried away.
  retries: 0,
  forbidOnly: true,
  timeout: 60_000,
  expect: { timeout: 15_000 },
  reporter: [['list']],
  use: {
    baseURL,
    viewport: { width: 1440, height: 900 },
    screenshot: 'only-on-failure',
    trace: 'off',
    video: 'off',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'], viewport: { width: 1440, height: 900 } } }],
});
