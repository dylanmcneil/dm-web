import { expect, Page, test } from '@playwright/test';

/**
 * Signing in and every admin page, on the production profile. The Visitors tab is here because it once failed only
 * on Postgres (#36), which tests on H2 could not catch.
 */

const password = process.env.ADMIN_PASSWORD;

test.describe.configure({ mode: 'serial' });
test.skip(!password, 'Set ADMIN_PASSWORD to the password the site was started with');

let page: Page;

test.beforeAll(async ({ browser }) => {
  page = await browser.newPage();
  await page.goto('/login');
  await page.getByLabel('Username').fill(process.env.ADMIN_USERNAME ?? 'admin');
  await page.getByLabel('Password').fill(password!);
  await page.getByRole('button', { name: 'Log in' }).click();
  await expect(page.locator('header .who')).toBeVisible();
});

test.afterAll(async () => {
  await page.close();
});

for (const tab of ['Overview', 'Logs', 'Visitors', 'Journeys', 'Metrics']) {
  test(`admin ${tab} tab loads without errors`, async () => {
    await page.goto('/admin');
    await page.getByRole('navigation', { name: 'Admin' }).getByRole('link', { name: tab }).click();
    // Wait for the tab's requests to come back (the Logs and Metrics tabs poll, so not for networkidle)
    await expect(page.getByRole('heading', { level: 2 }).first()).toBeVisible();
    await page.waitForTimeout(1_500);
    await expect(page.getByRole('alert')).toHaveCount(0);
  });
}

test('the Overview reports the database as healthy', async () => {
  await page.goto('/admin');
  await expect(page.locator('.stat .health')).toHaveText('UP');
});

test('a published post appears on the blog, rendered from Markdown', async ({ browser }) => {
  const title = `Smoke test ${Date.now()}`;
  await page.goto('/admin/posts/new');
  await page.getByLabel('Title').fill(title);
  await page.getByLabel(/Summary/).fill('Written by the smoke tests');
  await page.getByLabel(/Body/).fill('Some **bold** text and a [link](https://example.com).');
  await page.getByLabel('Published').check();
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByRole('link', { name: 'View post' })).toBeVisible();
  await expect(page.getByRole('alert')).toHaveCount(0);

  // A signed-out visitor sees it
  const visitor = await browser.newPage();
  await visitor.goto('/blog');
  await visitor.getByRole('link', { name: title }).click();
  await expect(visitor.getByRole('heading', { level: 2, name: title })).toBeVisible();
  await expect(visitor.locator('.prose strong')).toHaveText('bold');
  await expect(visitor).toHaveTitle(new RegExp(title));
  await visitor.close();

  // and in the feed
  const feed = await (await page.request.get('/feed.xml')).text();
  expect(feed).toContain(title);
});
