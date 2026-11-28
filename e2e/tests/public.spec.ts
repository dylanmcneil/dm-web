import { expect, test } from '@playwright/test';

/** The pages anyone can see, as the production image serves them. */

test('home page loads and the footer shows the build being tested', async ({ page }) => {
  await page.goto('/');
  await expect(page).toHaveTitle('Dylan McNeil');
  await expect(page.getByRole('navigation', { name: 'Site' })).toBeVisible();
  const version = page.locator('footer .version');
  await expect(version).toBeVisible();
  // CI passes the version it built the image with
  if (process.env.EXPECTED_VERSION) {
    await expect(version).toHaveText(`v${process.env.EXPECTED_VERSION}`);
  }
});

test('every nav link opens its page', async ({ page }) => {
  await page.goto('/');
  const nav = page.getByRole('navigation', { name: 'Site' });
  for (const [link, title] of [
    ['Blog', /^Blog/],
    ['Market', /^Market/],
    ['Guestbook', /^Guestbook/],
    ['Changelog', /^Changelog/],
  ] as const) {
    await nav.getByRole('link', { name: link }).click();
    await expect(page).toHaveTitle(title);
    await expect(page.getByRole('heading', { level: 2 }).first()).toBeVisible();
  }
});

test('deep links are served the app, and unknown pages say so', async ({ page }) => {
  const res = await page.goto('/guestbook');
  expect(res?.status()).toBe(200);
  await expect(page.getByRole('heading', { name: 'Guestbook' })).toBeVisible();

  await page.goto('/no-such-page');
  await expect(page).toHaveTitle(/Page not found/);
});

test('guestbook shows the seeded message and takes a new one', async ({ page }) => {
  await page.goto('/guestbook');
  await expect(page.getByText('Hello from dylanmcneil.com!')).toBeVisible();

  const body = `Smoke test ${Date.now()}`;
  await page.getByLabel('Your name').fill('Smoke test');
  await page.getByLabel('Message').fill(body);
  await page.getByRole('button', { name: 'Post' }).click();
  await expect(page.getByText(body)).toBeVisible();
  await expect(page.getByRole('alert')).toHaveCount(0);
});

test('market streams trades from the embedded Kafka broker', async ({ page }) => {
  await page.goto('/market');
  await expect(page.getByRole('status').filter({ hasText: 'Live' })).toBeVisible({ timeout: 30_000 });
  await expect(page.locator('table.quotes tbody tr').first()).toBeVisible();
  // Trades arrive every 250 ms, so the count goes up while we watch
  const trades = page.locator('.stats div', { hasText: 'Trades' }).locator('dd');
  const count = async () => Number((await trades.innerText()).replace(/\D/g, ''));
  const before = await count();
  await expect.poll(count, { timeout: 15_000 }).toBeGreaterThan(before);
});

test('feed, sitemap, robots and health respond', async ({ request }) => {
  for (const [path, type] of [
    ['/feed.xml', /xml/],
    ['/sitemap.xml', /xml/],
    ['/robots.txt', /text\/plain/],
    ['/actuator/health', /json/],
  ] as const) {
    const res = await request.get(path);
    expect(res.status(), path).toBe(200);
    expect(res.headers()['content-type'], path).toMatch(type);
  }
  expect(await (await request.get('/actuator/health')).json()).toMatchObject({ status: 'UP' });
});
