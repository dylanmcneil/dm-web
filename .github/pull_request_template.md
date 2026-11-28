<!-- Title: a Conventional Commit, which sets the release version.
     feat: ... (minor)  ·  fix: / chore: / docs: ... (patch)  ·  feat!: ... (major, breaking) -->

## What and why

<!-- What does this change, and why? Link any issue. -->

## How it was tested

- [ ] `./gradlew build` passes locally (runs every CI gate below)
- [ ] New or changed behaviour has tests
- [ ] Checked in the browser (if the UI changed)

## Checklist

- [ ] DB changes are a new Flyway migration (`V<n>__description.sql`), not an edit to an existing one
- [ ] No secrets or credentials committed
- [ ] README updated if setup, config or the pipeline changed
