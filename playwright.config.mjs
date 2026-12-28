// SPDX-License-Identifier: GPL-3.0-or-later
import { defineConfig, devices } from '@playwright/test';

const PORT = 4173;

/**
 * The browser test in e2e/: opens the finished web build in www/ like the app on a small phone, in
 * both languages. No retries: a test that only passes the second time has found something.
 */
export default defineConfig({
  testDir: 'e2e',
  globalTeardown: './e2e/accessibility-report.mjs',
  outputDir: 'test-results',
  fullyParallel: true,
  workers: 4,
  forbidOnly: true,
  timeout: 60_000,
  globalTimeout: 8 * 60_000,
  reporter: process.env.CI ? [['list'], ['github']] : 'list',
  use: {
    ...devices['Pixel 7'],
    viewport: { width: 360, height: 740 },
    baseURL: `http://127.0.0.1:${PORT}`,
    timezoneId: 'Europe/Berlin',
    actionTimeout: 5_000,
    navigationTimeout: 15_000,
    trace: 'retain-on-failure',
  },
  projects: [
    { name: 'de', use: { locale: 'de-DE', colorScheme: 'light', lang: 'de' } },
    { name: 'en', use: { locale: 'en-GB', colorScheme: 'dark', lang: 'en' } },
  ],
  webServer: {
    command: `npx vite preview --outDir www --host 127.0.0.1 --port ${PORT} --strictPort`,
    url: `http://127.0.0.1:${PORT}`,
    timeout: 30_000,
  },
});
