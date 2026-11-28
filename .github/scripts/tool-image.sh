#!/usr/bin/env bash
# Prints the pinned image (name:tag@sha256:...) for one stage of .github/tools/Dockerfile.
#
# Usage: tool-image.sh <stage>     e.g. docker run --rm "$(bash .github/scripts/tool-image.sh trivy)" --version
set -euo pipefail

stage=${1:?usage: tool-image.sh <stage>}
dockerfile="$(dirname "$0")/../tools/Dockerfile"

awk -v stage="$stage" '
  toupper($1) == "FROM" && tolower($NF) == tolower(stage) { print $2; found = 1 }
  END { if (!found) { print "No stage \"" stage "\" in .github/tools/Dockerfile" > "/dev/stderr"; exit 1 } }
' "$dockerfile"
