# dylanmcneil.com

[![CI/CD](https://github.com/dylanmcneil/dm-web/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/dylanmcneil/dm-web/actions/workflows/ci-cd.yml)

Live: https://dylanmcneil.com

Spring Boot 4.2 (Java 25, Gradle) API + Angular 22 SPA, shipped as one Docker image to Render, with PostgreSQL on Neon.

## Stack

| Layer     | Tech |
|-----------|------|
| Backend   | Spring Boot 4.2, Spring MVC, Spring Security, Data JPA, Flyway, Actuator, Micrometer + OpenTelemetry |
| Frontend  | Angular 22 (standalone, zoneless), Vitest |
| Database  | PostgreSQL on Neon's free serverless plan (H2 in-memory locally; tests on H2 locally and on Postgres in CI) |
| Streaming | Apache Kafka (Spring for Apache Kafka) for the virtual market; Server-Sent Events to the browser |
| Build     | Gradle wrapper. `./gradlew build` runs `npm ci`, the Angular tests and build, JUnit, then bundles the SPA into the jar |
| CI/CD     | GitHub Actions (`.github/workflows/ci-cd.yml`): every merge to `main` is a semantic-versioned release |
| Artifacts | Docker image `ghcr.io/dylanmcneil/dm-web:X.Y.Z` + jar on the GitHub Release `vX.Y.Z` |
| Hosting   | Render web service running the GHCR image, defined in `render.yaml`; the database is on Neon |

## Features

| Page | What it does |
|------|--------------|
| `/` | Intro, latest blog posts and recent GitHub projects. The words live in `frontend/src/app/site-content.ts` |
| `/blog`, `/blog/{slug}` | Markdown posts (rendered with `marked`; Angular sanitizes the HTML). The server sends each published post's page with its own title, description and Open Graph / Twitter tags (`BlogPageController`), so a shared link previews the post; a missing post is a 404 |
| `/market` | A virtual stock market of made-up companies, live. See [Virtual market](#virtual-market-kafka) |
| `/guestbook` | Sign and read the guestbook, with "Load more" paging |
| `/admin` | Admin only: stats and health, write/edit/delete posts with a live preview, search and bulk-delete guestbook messages |
| `/feed.xml`, `/sitemap.xml`, `/robots.txt` | RSS feed of published posts, sitemap and crawler rules, with absolute links on `site.base-url` (default `https://dylanmcneil.com`) |
| `/admin/logs` | Admin only: the app's latest 2000 log lines, live, filterable by level, text and request id. See [Logs and visitor tracing](#logs-and-visitor-tracing) |
| `/admin/visitors` | Admin only: who used the site and where they came from (IP, country, referrer, browser, signed-in user), and each request they made |
| `/admin/journeys` | Admin only: recent visits, and for each the path it took through the site: where it came from, each page in order with the time spent on it, and the API calls and failures along the way |
| `/admin/metrics` | Admin only: health checks, request rates, errors and latency per endpoint, GitHub calls, JVM and database pool, logins, guestbook and market activity. See [Metrics and tracing](#metrics-and-tracing) |

The GitHub user for the projects list is `site.github.user` (default `dylanmcneil`).

## Local development

```powershell
./gradlew bootRun              # API on http://localhost:8080 (H2, seeded by Flyway)
cd frontend; npm start         # Angular dev server on http://localhost:4200, proxies /api to 8080
```

Full build and tests: `./gradlew build`. Run the packaged app with `java -jar build/libs/web-0.0.0-SNAPSHOT.jar` (local builds are always `0.0.0-SNAPSHOT`; CI sets the real version).

H2 console (local only): http://localhost:8080/h2-console (JDBC URL `jdbc:h2:mem:app`, user `sa`).

Admin login: http://localhost:4200/login, user `admin`. Unless you set `ADMIN_PASSWORD`, Spring generates a password at startup and logs it (`Using generated security password: ...`).

## Security

Spring Security with session login for a single admin account. There is no sign-up.

| Endpoint | Access |
|----------|--------|
| `GET /api/messages?before={id}` | Public. The guestbook, 20 per page, newest first |
| `POST /api/messages` | Public. 5 posts per client per 10 minutes (then 429 with `Retry-After`); a filled-in `website` honeypot is answered 201 but not stored |
| `DELETE /api/messages/{id}` | Admin |
| `GET /api/posts`, `GET /api/posts/{slug}` | Public. Published blog posts; a draft is 404 except to the admin |
| `GET /api/projects` | Public. The owner's public, non-fork GitHub repos, cached server side for an hour |
| `POST /api/views` | Public. JSON `{path}`: the SPA reports a page it moved to, recorded for the Journeys tab. Returns 204, or 400 for anything but a path on this site |
| `/api/admin/**` | Admin. Post CRUD (`/api/admin/posts`), stats, message search and bulk delete, logs (`/api/admin/logs`), visitors (`/api/admin/visitors`, `/api/admin/requests`), journeys (`/api/admin/journeys`, `/api/admin/journeys/{visit}`), metrics (`/api/admin/metrics`) |
| `GET /api/auth/me` | Public. Returns `{authenticated, username, admin}` |
| `POST /api/auth/login` | Form-encoded `username`, `password`. Returns 204, 401 for wrong credentials, or 429 after 5 failures from one client in 15 minutes |
| `POST /api/auth/logout` | Returns 204 |
| Any other `/api/**` | Signed in, otherwise 401 |
| `/actuator/health`, `/actuator/info` | Public (the only actuator endpoints exposed). Health shows each check (database, disk, ...) to the admin only |

- **Sessions:** an `HttpOnly`, `SameSite=Lax` `JSESSIONID` cookie, which is `Secure` in prod. Sessions are in memory, so a redeploy or restart signs you out. Anonymous visitors never get a session (the `visit` cookie, below, is not one).
- **CSRF:** `csrf().spa()`. The server sets an `XSRF-TOKEN` cookie and Angular's `HttpClient` sends it back as the `X-XSRF-TOKEN` header on every POST or DELETE. Requests without it get 403. Login and logout rotate the token.
- **Brute force:** 5 failed logins from one client IP within 15 minutes block that IP's logins (429 with `Retry-After`) until the window ends. A successful login resets that IP's count. Since there is one admin account, 30 failures from all clients together within 15 minutes block every login until the window ends. The counts are in memory and reset on restart.
- **Client IP:** rate limits key on `site.client-ip-header` when it is set (prod: `True-Client-IP`, overridable with `CLIENT_IP_HEADER`), otherwise on the remote address. Not `X-Forwarded-For`: Render's proxy appends to it without clearing what the client sent, so its first entry can be spoofed. Code: `security/ClientIp.java`.
- **Headers:** every response has a Content-Security-Policy (scripts from this origin only, so `index.html` has no inline script and the build does not inline critical CSS), `Referrer-Policy` and `Permissions-Policy`. See `SecurityConfig.CONTENT_SECURITY_POLICY`.
- **Caching:** content-hashed bundles (`main-*.js`, `chunk-*.js`, `styles-*.css`, ...) are cached for a year as `immutable`; `index.html` and everything else revalidate (`no-cache`).
- **Compression:** the frontend build writes a Brotli and a gzip copy of each text file (`frontend/precompress.mjs`), and `SpaWebConfig` sends the copy the browser accepts, Brotli first, so static files are compressed once at build time at the highest level, not on every request. API responses are still gzipped by Tomcat (`server.compression`).
- **Code:** `security/SecurityConfig.java`; the frontend side is `auth.service.ts` and `login/`.

## Logs and visitor tracing

Code in `com.dylanmcneil.web.monitoring`; the pages are `frontend/src/app/admin/logs.ts`, `visitors.ts`, `journeys.ts` and `journey.ts`.

- **Request ids:** `AccessLogFilter` (inside the Spring Security chain) gives every request an id, returned as the `X-Request-Id` header and attached to every log line written while handling it, so a request in the Visitors tab can be matched to its log lines in the Logs tab. The id is the request's trace id (32 hex digits), so it also finds the trace in a tracing backend; requests that are not traced (health checks) get a random UUID.
- **Logs tab:** `LogBuffer` is a Logback appender that keeps the latest 2000 lines in memory (`GET /api/admin/logs?after={id}&level=WARN`). It starts with the Spring context, so the first few startup lines are missing, and it empties on restart. Render's log stream is still the full record.
- **Visitors tab:** each page view or API call is stored in the `access_log` table: time, method, path, status, duration, client IP, country, referrer, user agent and the signed-in user. Static files, `/actuator/**` and the Logs tab's polling are skipped. Rows are queued in memory and saved every 2 seconds, so recording never slows a request. If the queue fills (10,000 rows), new rows are dropped. Rows older than `monitoring.access.retention` (default `30d`) are deleted daily.
- **Journeys tab:** `AccessLogFilter` gives each visit a `visit` cookie holding only a random id (`HttpOnly`, `SameSite=Lax`, `Secure` in prod) and saves the id with each of its requests. Every recorded request renews it for 30 minutes, so a visit ends after 30 minutes idle; it is never set on static files or health checks, so cached responses carry no cookie. Moving between pages in the SPA makes no request to the server, so `page-views.ts` reports each page after the first to `POST /api/views`, recorded as method `VIEW` with that page's path. A journey is then the visit's rows in order: pages are `VIEW`s and `GET`s outside `/api`, and the time on a page runs until the next one. Clients that keep no cookies (most bots) start a new visit with every request, so the list leaves out visits of one request.
- **Origin:** the IP comes from `ClientIp`, the same resolver the rate limits use: in prod, Cloudflare's `True-Client-IP` (`site.client-ip-header`), which a client cannot forge. The country is Cloudflare's `CF-IPCountry` header. Nothing is looked up from outside services, so a request without that header has no country.
- **Privacy:** IP addresses, user agents and visit ids are personal data (UK GDPR). Keep the retention short and mention the logging in a privacy notice if the site has one. The `visit` cookie is for site statistics, not essential to the site: under PECR as amended by the Data (Use and Access) Act 2025 that needs no consent banner, but visitors must be told about it and be able to refuse it.

## Metrics and tracing

Spring Boot Actuator with Micrometer and OpenTelemetry (`spring-boot-starter-opentelemetry`). Config is in `application.properties`; code in `monitoring/ObservabilityConfig.java` and `MetricsController.java`.

- **Metrics** are kept in memory and shown on the admin **Metrics** tab (`GET /api/admin/metrics`, refreshed every 10 seconds). Counts are since the app last started, which on Render's free plan is the last spin-up. Spring Boot measures requests (`http.server.requests`, per method and URI template), calls to GitHub (`http.client.requests`), the JVM, the Hikari pool, Kafka clients and log events. The site adds:

  | Meter | What |
  |-------|------|
  | `site.logins` | Admin logins by `outcome`: success, failure, throttled |
  | `site.guestbook.posts` | Guestbook posts by `outcome`: saved, rate_limited, honeypot |
  | `site.access_log.queued` / `.dropped` / `.save_failures` | The Visitors tab's write queue |
  | `site.market.trades.published` | Simulated trades sent to Kafka, by `result`: ok, failed |
  | `site.market.trades.consumed` | Trades read off Kafka, by `outcome`: applied, restored, unreadable, unknown_symbol |
  | `site.market.last_trade.age` | Seconds since a trade was last applied: the first sign of a stalled market |
  | `site.market.stream.subscribers` / `.rejected` | Browsers watching the market live, and streams turned away |

- **Traces:** every request is traced (`TRACING_SAMPLING_PROBABILITY`, default `1.0`), including its calls to GitHub. Log lines carry the `traceId` and `spanId`. Left out on purpose: `/actuator/**` (Render's health checks), the market's live stream (open for up to 15 minutes, it would swamp the latency figures), scheduled tasks (a trade every 250 ms) and Spring Security's internal spans.
- **Exporting (optional):** nothing leaves the app unless `OTEL_EXPORTER_OTLP_ENDPOINT` is set. Then traces go there over OTLP/HTTP, and with `OTLP_METRICS_ENABLED=true` the metrics too, every minute, so they keep their history across restarts. For example, with Grafana Cloud's free tier, take the endpoint, instance id and a token from your stack's OpenTelemetry page (Connections, then OpenTelemetry), and set in the Render dashboard:

  ```
  OTEL_EXPORTER_OTLP_ENDPOINT=https://otlp-gateway-<your-region>.grafana.net/otlp
  OTEL_EXPORTER_OTLP_HEADERS=Authorization=Basic <base64 of instanceId:token>
  OTLP_METRICS_ENABLED=true
  ```

  Resources are named `dylanmcneil-web` (`spring.application.name`) with `deployment.environment` from `DEPLOYMENT_ENVIRONMENT` (`production` on Render). Metrics export needs its own switch because without an endpoint it would push to `localhost:4318` and log a warning every minute.

## SDLC

1. Branch from `main` (`feature/xyz`) and open a PR with a [Conventional Commits](https://www.conventionalcommits.org) title (the template lists the checks). The title decides the next version; see [Versioning and releases](#versioning-and-releases).
2. **CI** runs on every PR and push to `main`, as parallel jobs:

   | Job | Gates (any failure blocks the PR) |
   |-----|-----------------------------------|
   | Backend | Error Prone at compile time (`-Werror`), Checkstyle (`config/checkstyle/checkstyle.xml`), JUnit on Postgres, **JaCoCo: lines >= 80%, branches >= 70%** |
   | Frontend | Prettier, angular-eslint (zero warnings), strict TypeScript + strict templates, Vitest, **coverage: statements/lines/functions >= 80%, branches >= 75%**, production build with bundle budgets |
   | Security | Gitleaks (secrets in the whole git history), Trivy (vulnerabilities of any severity with a fix in `package-lock.json` and `gradle.lockfile`; HIGH/CRITICAL Dockerfile misconfiguration), Semgrep (`p/default`, `p/java`, `p/typescript`), actionlint + ShellCheck and zizmor (workflow bugs and security) |
   | Version | Computes the next version; on a PR the run summary says which version merging it releases |
   | Docker | The production image builds (its OS packages upgraded to the day's Ubuntu security fixes), then Trivy scans it (base OS packages and every jar in the app) for fixable vulnerabilities of any severity and writes a CycloneDX SBOM. Then the **smoke tests** (`e2e/`, Playwright) start the image as production runs it (prod profile, Postgres, embedded Kafka broker) and drive it in Chromium: every page, the guestbook, the market stream, admin login, each admin tab and publishing a post, plus axe-core accessibility checks (WCAG 2.2 AA) on every page in both themes. On `main` the tested image is pushed to GHCR as `sha-<commit>` |
   | **CI passed** | Aggregates the jobs above. It is the check to require on `main` once the repo has branch protection (GitHub Pro, or a public repo); until then nothing enforces it, so only merge on green |
   | PR title | Separate workflow (`pr-title.yml`): the title is a Conventional Commit |

   Scanners run as containers pinned by digest, listed in `.github/tools/Dockerfile` (Dependabot updates them). GitHub Actions are pinned to commit SHAs. To accept a finding, add it to `.trivyignore` or `.gitleaksignore`, or put a `nosemgrep` comment on the line, always with the reason.

   Coverage tables appear on each run's summary page; HTML reports (coverage, tests, Checkstyle) are attached as run artifacts.
3. **Squash-merge** to `main` once **CI passed** is green, so the PR title becomes the commit that `main` sees.
4. **Release** re-runs CI on `main`, then tags the tested image `X.Y.Z` and `latest` (no rebuild), creates the git tag `vX.Y.Z` and a GitHub Release with generated notes, the app (zip) and the image SBOM attached. It also submits the resolved Gradle dependency graph to GitHub, so Dependabot alerts cover transitive and BOM-managed dependencies.
5. **Deploy** calls the Render deploy hook with that exact image and waits until `https://dylanmcneil.com/actuator/info` reports the new version and health is `UP`.
6. **Live site scan**: an OWASP ZAP baseline (passive, GET requests only) runs against the site after each deploy and every Monday (`zap-baseline.yml`). Any finding fails the run, except those accepted in `.zap/rules.tsv`, each with its reason (the CSP's `img-src https:` and `style-src 'unsafe-inline'`, the deliberately readable `XSRF-TOKEN` cookie, and informational notices). The report is on the run summary.
7. **Daily vulnerability scan** (`vuln-scan.yml`, 06:30 UTC and on demand): new vulnerabilities are published against code that has not changed, so Trivy re-scans `main`'s locked dependencies and the image the live site runs (the version `/actuator/info` reports) with the newest databases, for fixable vulnerabilities of any severity, as in CI. Findings fail the run and open an issue, or comment on the open one; the next clean run closes it.

### Dependencies

- **Dependabot** opens grouped weekly PRs for Gradle, npm (the frontend and the `e2e/` smoke tests), GitHub Actions, the Docker base images and the scanner images, but only for releases that have been out for 7 days (`cooldown`). Dependabot alerts and security updates are on as well.
- **Auto-merge** (`dependabot-automerge.yml`): patch and minor updates, and Docker digest refreshes, are labelled `automerge` and squash-merged once CI/CD is green for the PR's latest commit. They then release and deploy like any other merge. Major updates wait for a person. Remove the label from a PR to stop it merging.
- **Locked versions:** `frontend/package-lock.json` and `gradle.lockfile` pin every dependency, transitive ones included (Gradle runs in `STRICT` lock mode). After changing Gradle dependencies by hand, run `./gradlew resolveAndLockAll --write-locks -PskipFrontend`.
- **Runtimes stay on LTS:** Node comes from `frontend/.nvmrc` (CI fails if the Dockerfile disagrees), Java is Eclipse Temurin 25 everywhere: CI, the image, and local builds (the Gradle toolchain asks for it and downloads it if missing). Dependabot ignores major Node and Temurin updates; move to the next LTS by hand. The **Runtime LTS check** workflow (`lts-check.yml`) opens an issue, listing the files to change, when a newer Java or Node LTS is out.
- **Build tools are dependencies too:** Checkstyle and JaCoCo are declared in `build.gradle` (`checkstyle`, `jacocoAgent`, `jacocoAnt`) so Dependabot updates them, and the Gradle wrapper is updated by Dependabot's `gradle` ecosystem. The Postgres version the tests use comes from `.github/tools/Dockerfile`, the same pinned image as the smoke tests and backups.

Run every gate locally with `./gradlew build`. Individually: `./gradlew check -PskipFrontend` (backend), and in `frontend/`: `npm run format` (auto-fix), `npm run lint`, `npm run test:ci`.

The backend tests use in-memory H2 by default. CI runs them on Postgres, the database production uses, because H2 accepts some queries that Postgres rejects. To do the same locally (needs Docker): `./gradlew check -PskipFrontend -PtestDb=postgres`. Testcontainers starts a `postgres:18-alpine` container for the run and removes it afterwards.
Reports: `build/reports/jacoco/test/html`, `build/reports/checkstyle`, `frontend/coverage`.

Database changes go in `src/main/resources/db/migration/V<n>__description.sql` (Flyway). Hibernate only validates the schema; it never alters it.

## Versioning and releases

[Semantic versioning](https://semver.org). Every merge to `main` releases one version, worked out by `.github/scripts/next-version.sh` from the commits since the last `vX.Y.Z` tag:

| Commit (PR title) | Bump | Example |
|---|---|---|
| `feat!: ...`, `fix(api)!: ...`, or a `BREAKING CHANGE:` footer | major | 1.4.2 → 2.0.0 |
| `feat: ...`, `feat(ui): ...` | minor | 1.4.2 → 1.5.0 |
| anything else: `fix:`, `perf:`, `chore:`, `docs:`, `build(deps):` (Dependabot) | patch | 1.4.2 → 1.4.3 |

The first release is `1.0.0`. Run `bash .github/scripts/next-version.sh` to see what `main` would release now.

**Where the version shows:** the site footer (`v1.5.0 · 3f2a9c1 · built ...`), `GET /actuator/info` (`build.version`, `build.commit`, `build.time`), and the image label `org.opencontainers.image.version`. Gradle takes it as `-PappVersion`, and the Dockerfile as the `APP_VERSION` build arg.

**Stored artifacts** (one set per release; nothing is deleted):

- Image: `ghcr.io/dylanmcneil/dm-web:X.Y.Z` (and `latest`). See the repo's Packages.
- GitHub Release `vX.Y.Z`: release notes, `web-X.Y.Z.zip` and its `.sha256`. The zip is the app as the image holds it (`app.jar` plus `lib/`, unpacked for the JVM's AOT cache): unzip it and run `java -jar app.jar`.
- Git tag `vX.Y.Z` on the merged commit.

```sh
docker pull ghcr.io/dylanmcneil/dm-web:1.4.0     # needs: docker login ghcr.io (PAT with read:packages)
gh release download v1.4.0 --pattern '*.zip'
```

**Roll back or redeploy an older release:** Actions, then **Deploy a release**, then Run workflow with e.g. `1.4.0`. It deploys the image that release published, so nothing is rebuilt, and waits until the site reports that version. To make a rollback permanent, revert the bad change on `main` (`fix: revert ...`), which releases a new patch.

## Virtual market (Kafka)

`/market` is a live stock exchange driven entirely by a Kafka topic (code in `com.dylanmcneil.web.market`):

1. `TradeSimulator` plays a crowd of made-up traders. Every 250 ms (`market.trade-interval`) one of them buys or sells a listing at a price based on the market as last read from Kafka, and publishes the `Trade` as JSON to `market.trades`, keyed by symbol (3 partitions, 1 hour retention).
2. `TradeConsumer` reads the topic into `MarketBook`, the only place prices live. Each instance has its own consumer group and reads from the earliest retained trade, so a restart rebuilds the market by replaying the log.
3. `TradeStore` saves each trade to Postgres (`market_trade`, kept for a day; `MARKET_STORE_TRADES=false` turns it off) and, on startup, restores the book from it before Kafka is read. Trades are queued and written every 2 seconds as one batch, so the consumer never waits on the database and the market costs one transaction per flush rather than four a second.
4. `MarketController` serves `GET /api/market` (quotes and recent trades) and `GET /api/market/stream`, a Server-Sent Events stream with one `trade` event per trade read off Kafka. Both are public.

It needs a broker, so it is **off unless `MARKET_ENABLED=true`**. With it off, `/api/market` is a 404 and the page says the market is closed.

The broker can be a real one (`KAFKA_BOOTSTRAP_SERVERS`) or, with `MARKET_EMBEDDED_BROKER=true`, a single-node KRaft broker that the app runs in-process on localhost (`EmbeddedBrokerConfig`). Production uses the embedded one, because Render has no Kafka and its free plan cannot run a separate broker service. The embedded broker keeps its log in a temporary directory that does not outlive the app, so after a restart the market carries on from the trades `TradeStore` saved. It writes them in a batch every `market.store-interval` (an hour in production, so the database can sleep; 2 seconds otherwise) and on shutdown, so a deploy loses none and a crash up to an interval's worth.

Run it locally:

```powershell
./gradlew bootTestRun          # site + market on http://localhost:8080, with the embedded Kafka broker (no Docker)
```

Or against a real broker: `docker compose up -d` (single-node Kafka from `compose.yaml` on `localhost:9092`), then run `./gradlew bootRun` with `MARKET_ENABLED=true`.

Settings: `MARKET_EMBEDDED_BROKER` (default `false`), `KAFKA_BOOTSTRAP_SERVERS` (default `localhost:9092`, ignored with the embedded broker), `MARKET_SIMULATE` (set `false` on all but one instance if several share a broker), and in prod `KAFKA_SECURITY_PROTOCOL`, `KAFKA_SASL_MECHANISM` and `KAFKA_SASL_JAAS_CONFIG` for managed brokers (see `application-prod.properties`).

## Production configuration

`SPRING_PROFILES_ACTIVE=prod` plus `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`, set in the Render dashboard from the Neon database (see [Database](#database)).

## Database

Production runs on [Neon](https://neon.com)'s free plan: serverless Postgres that does not expire (Render's free Postgres is deleted after 30 days). The free plan has 100 compute hours a month (CU-hours; the smallest compute, 0.25 CU, uses a quarter of one an hour) and sleeps after 5 minutes with no activity, so the app is built to leave it idle when nobody visits:

- Render's health check and the keep-alive ping call `/actuator/health/liveness`, which does not touch the database. `/actuator/health` still checks it, for the admin and the deploy.
- The connection pool closes idle connections after a minute (`hikari.minimum-idle=0` in `application-prod.properties`).
- The market writes its trades in a batch every hour and on shutdown (`market.store-interval`, `TradeStore`), not 4 times a second.

The first request after the database has slept waits about half a second while it wakes.

**Setting it up:**

1. Create a Neon project in **AWS Europe Central 1 (Frankfurt)**, next to the Render service, on Postgres 18 (what the tests and backups use).
2. From the project's **Connect** dialog, with connection pooling **off** (the direct endpoint: Flyway takes a session-level lock while migrating), copy the host, database, user and password into the Render service's `DB_HOST`, `DB_NAME`, `DB_USER` and `DB_PASSWORD`. The URL adds `sslmode=require` (`DB_SSLMODE` overrides it).
3. Update the backup's `DATABASE_URL` secret to Neon's connection string (below).

**Moving the data from Render's database:** run the **Database backup** workflow once more against the old database, then restore its dump into Neon as under [Restoring](#database-backups), and only then switch `DB_*` and redeploy. Flyway sees the restored history and leaves the schema as it is. Delete the old Render database afterwards (dashboard, then the database, then Settings); removing it from `render.yaml` does not delete it.

Watch the compute hours on the Neon console's usage page for the first month. If the database stays awake, something is querying it: the Visitors tab shows which requests.

Admin login: set `ADMIN_PASSWORD` in the Render dashboard (Service, then Environment). `render.yaml` declares it with `sync: false`, so it is never committed. `ADMIN_USERNAME` is optional and defaults to `admin`. Plain text works, but a BCrypt hash is better:

```sh
docker run --rm httpd:2.4 htpasswd -bnBC 12 "" 'your-password' | tr -d ':\n'
# then set ADMIN_PASSWORD to: {bcrypt}$2y$12$...
```

If `ADMIN_PASSWORD` is missing, the app still starts, but with a random password that changes on every restart and is printed only in the Render logs.

GitHub secret: `RENDER_DEPLOY_HOOK_URL` (Render, then Service, then Settings, then Deploy Hook).

The Render service is image-backed (`runtime: image`): Render pulls the private GHCR image using the registry credential `ghcr` (Render, then Settings, then Registry Credentials: registry *GitHub*, your GitHub username, and a classic PAT with only `read:packages`).

## Database backups

Neon's free plan keeps only a short window of history to restore from. The **Database backup** workflow (`db-backup.yml`) runs every night at 03:30 UTC, and on demand from the Actions tab. It:

1. Dumps the production database with `pg_dump` (custom format). The data of `access_log` (visitors' IP addresses, kept for 30 days) and `market_trade` (rebuilt by the market) is left out; their tables are kept.
2. Restores the dump into a scratch Postgres to prove it works, and writes the row counts to the run's summary.
3. Encrypts it with `gpg` (AES-256) and keeps it as a workflow artifact for 30 days.

Set two repository secrets (Settings, then Secrets and variables, then Actions):

- `DATABASE_URL`: the connection string from the Neon console (Connect, pooling off), ending `?sslmode=require`.
- `BACKUP_PASSPHRASE`: a long random passphrase, e.g. `openssl rand -base64 32`. Keep a copy outside GitHub (a password manager): the backups cannot be decrypted without it.

**Restoring** (into the Neon database, or a new one): download the artifact from the run, then:

```sh
gpg --decrypt dylanmcneil-<date>.dump.gpg > backup.dump        # asks for BACKUP_PASSPHRASE
docker run --rm -i postgres:18-alpine pg_restore --no-owner --clean --if-exists \
  --dbname='<Neon connection string>' < backup.dump
```

If it is a new database, point the service's `DB_*` variables at it and redeploy. Flyway sees the restored history and leaves the schema as it is.
