# Smoke tests

Playwright tests that drive a running copy of the site in Chromium. They cover every public page, the guestbook, the market's live stream, signing in, each admin tab, and publishing a post. They also run **axe-core** accessibility checks (WCAG 2.2 A and AA) on every page in both the light and dark themes (`tests/accessibility.spec.ts`).

CI runs them in the Docker job against the production image it just built. The image runs with `SPRING_PROFILES_ACTIVE=prod` on a Postgres container, and it is only pushed if the tests pass.

The tests write to the database (a guestbook message and a post), so **never run them against the live site**.

## Running locally

Start the site with the market on and a known admin password:

```sh
ADMIN_PASSWORD=smoke ./gradlew bootTestRun     # http://localhost:8080, H2 and an in-process Kafka broker
```

Then, in `e2e/`:

```sh
npm ci
npx playwright install chromium
ADMIN_PASSWORD=smoke npm test                  # set BASE_URL to test another address
```

A failed test leaves a trace in `test-results/`. Open it with `npx playwright show-trace <file>`.
