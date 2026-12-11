import AxeBuilder from "@axe-core/playwright";
import { expect, Page, test } from "@playwright/test";

/**
 * Automated accessibility checks (axe-core, WCAG 2.2 A and AA) on every page, in the light and dark themes. Axe finds
 * roughly a third of accessibility problems (missing labels and names, contrast, ARIA misuse, heading and landmark
 * structure); keyboard use and screen reader wording still need a person.
 *
 * To accept a finding, exclude its rule or element below with the reason, rather than loosening the whole check.
 */

const PUBLIC_PAGES = [
  "/",
  "/blog",
  "/market",
  "/guestbook",
  "/changelog",
  "/performance",
  "/privacy",
  "/login",
  "/no-such-page",
];
const ADMIN_PAGES = [
  "/admin",
  "/admin/logs",
  "/admin/visitors",
  "/admin/metrics",
  "/admin/posts/new",
];

async function expectNoViolations(page: Page, path: string): Promise<void> {
  await page.goto(path);
  await expect(page.getByRole("heading", { level: 2 }).first()).toBeVisible();
  // Let data-driven content (lists, stats, the market's table) render before scanning
  await page.waitForTimeout(1_000);
  const results = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();
  const summary = results.violations.map(
    (v) =>
      `${v.id} (${v.impact}): ${v.help}\n  ${v.nodes.map((n) => n.target.join(" ")).join("\n  ")}`,
  );
  expect(summary, `Accessibility violations on ${path}`).toEqual([]);
}

for (const colorScheme of ["light", "dark"] as const) {
  test.describe(`${colorScheme} theme`, () => {
    test.use({ colorScheme });

    for (const path of PUBLIC_PAGES) {
      test(`${path} has no axe violations`, async ({ page }) => {
        await expectNoViolations(page, path);
      });
    }

    test("admin pages have no axe violations", async ({ page }) => {
      test.skip(
        !process.env.ADMIN_PASSWORD,
        "Set ADMIN_PASSWORD to the password the site was started with",
      );
      await page.goto("/login");
      await page
        .getByLabel("Username")
        .fill(process.env.ADMIN_USERNAME ?? "admin");
      await page.getByLabel("Password").fill(process.env.ADMIN_PASSWORD!);
      await page.getByRole("button", { name: "Log in" }).click();
      await expect(page.locator("header .who")).toBeVisible();
      for (const path of ADMIN_PAGES) {
        await expectNoViolations(page, path);
      }
    });
  });
}
