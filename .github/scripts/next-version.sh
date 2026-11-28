#!/usr/bin/env bash
# Prints the next semantic version (X.Y.Z, no "v"), from the newest vX.Y.Z tag reachable from HEAD
# and the Conventional Commit messages after it:
#
#   feat!: ... / fix(api)!: ... / a "BREAKING CHANGE:" footer  -> major
#   feat: ... / feat(scope): ...                                -> minor
#   anything else (fix:, chore:, build(deps):, plain text)      -> patch
#
# With no tag yet the first release is 1.0.0. If HEAD itself is already tagged, that version is
# printed unchanged (re-running a release must not skip a number).
#
# Usage:
#   next-version.sh            # messages from `git log <last tag>..HEAD`
#   next-version.sh "<title>"  # treat <title> as the only message (a PR title, which becomes the
#                              # squash-merge commit subject)
set -euo pipefail

semver_tag='v[0-9]*.[0-9]*.[0-9]*'

if [ $# -eq 0 ]; then
  current=$(git tag --points-at HEAD --list "$semver_tag" --sort=-v:refname | head -n1)
  if [ -n "$current" ]; then
    echo "${current#v}"
    exit 0
  fi
fi

last=$(git tag --merged HEAD --list "$semver_tag" --sort=-v:refname | head -n1)
if [ -z "$last" ]; then
  echo "1.0.0"
  exit 0
fi

if [ $# -gt 0 ]; then
  subjects=$1
  bodies=''
else
  subjects=$(git log --format=%s "$last..HEAD")
  bodies=$(git log --format=%b "$last..HEAD")
fi

IFS=. read -r major minor patch <<<"${last#v}"

if grep -qE '^[a-zA-Z]+(\([^)]*\))?!:' <<<"$subjects" || grep -qE '^BREAKING[ -]CHANGE:' <<<"$bodies"; then
  echo "$((major + 1)).0.0"
elif grep -qE '^feat(\([^)]*\))?:' <<<"$subjects"; then
  echo "$major.$((minor + 1)).0"
else
  echo "$major.$minor.$((patch + 1))"
fi
