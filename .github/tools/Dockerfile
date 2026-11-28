# Images the workflows run (the scanners, and Postgres for the smoke tests), pinned by digest. This file is never built: each workflow looks up
# the image for a stage with `.github/scripts/tool-image.sh <stage>`, and Dependabot (docker ecosystem,
# directory /.github/tools) keeps the tags and digests current like any other dependency.
#
# Containers are used instead of the tools' own GitHub Actions so that no third-party action code runs
# with the workflow token (see the trivy-action tag hijack of March 2026).

FROM ghcr.io/gitleaks/gitleaks:v8.30.1@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f AS gitleaks
FROM aquasec/trivy:0.76.2@sha256:8f6bb947dbc528902e11f2f5be52f7b519f6a39d5d148f41166f2040499768fb AS trivy
FROM semgrep/semgrep:1.187.0@sha256:0c8dfa7aa1ca8c50233ec9110e8cd88d139dedd603d56507493f74c6f4b3e062 AS semgrep
FROM ghcr.io/zizmorcore/zizmor:1.33.1@sha256:ecd3ffe6158de1322e05a044ed43749bee12b1dccb7e1a7859bc6ac4b2a1c516 AS zizmor
FROM rhysd/actionlint:1.7.12@sha256:b1934ee5f1c509618f2508e6eb47ee0d3520686341fec936f3b79331f9315667 AS actionlint
FROM ghcr.io/zaproxy/zaproxy:2.17.0@sha256:9624669db72f54d86c4b46a7064518bd9bf79d8c61a4c31befa9923489f328af AS zap

# Not a scanner: the database the image's smoke tests run it against (CI, Docker job), and the pg_dump and
# pg_restore the nightly backup uses (db-backup.yml). Keep the major version in step with the Render database:
# pg_dump cannot dump a newer server.
FROM postgres:18-alpine@sha256:0115267ab5a509022df9319c77be365cef335adb71556c75f60f5360ee247e71 AS postgres
