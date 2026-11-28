import { defineConfig, devices } from '@playwright/test';

/**
 * Smoke tests against a running site: BASE_URL (default http://localhost:8080). CI starts the production image
 * with SPRING_PROFILES_ACTIVE=prod on Postgres and runs these against it before the image is pushed; see the
 * Docker job in .github/workflows/ci-cd.yml and e2e/README.md.
 *
 * The tests write to the database (a post, a guestbook message), so never point them at the live site.
 */
export default defineConfig({
  testDir: './tests',
  // The admin tests share one signed-in page and build on each other's data
  fullyParallel: false,
  workers: 1,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  timeout: 30_000,
  expect: { timeout: 10_000 },
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: process.env.BASE_URL ?? 'http://localhost:8080',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
});
