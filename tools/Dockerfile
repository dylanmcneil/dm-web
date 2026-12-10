# Images the workflows run (the scanners, and Postgres for the smoke tests), pinned by digest. This file is never built: each workflow looks up
# the image for a stage with `.github/scripts/tool-image.sh <stage>`, and Dependabot (docker ecosystem,
# directory /tools) keeps the tags and digests current like any other dependency.
#
# Containers are used instead of the tools' own GitHub Actions so that no third-party action code runs
# with the workflow token (see the trivy-action tag hijack of March 2026).

FROM ghcr.io/gitleaks/gitleaks:v8.30.1@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f AS gitleaks
FROM aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36 AS trivy
FROM semgrep/semgrep:1.188.0@sha256:6b9720fe4840fd9469f9189ce61a8cfa5ff6200c786e7ef5a822c3ec58f880c8 AS semgrep
FROM ghcr.io/zizmorcore/zizmor:1.33.1@sha256:ecd3ffe6158de1322e05a044ed43749bee12b1dccb7e1a7859bc6ac4b2a1c516 AS zizmor
FROM rhysd/actionlint:1.7.12@sha256:b1934ee5f1c509618f2508e6eb47ee0d3520686341fec936f3b79331f9315667 AS actionlint
FROM ghcr.io/zaproxy/zaproxy:2.17.1@sha256:d0fa70b1d435b883ed66ab97f8b50a5406dc75e9fbaeef80a8884293c8f9437c AS zap

# Not a scanner: the database the image's smoke tests run it against (CI, Docker job), and the pg_dump and
# pg_restore the nightly backup uses (db-backup.yml). Keep the major version in step with the Render database:
# pg_dump cannot dump a newer server.
FROM postgres:19-alpine@sha256:cac45fb483caee3668946088a1c0532db89d5285c28dbfeac889b4068296e06f AS postgres
