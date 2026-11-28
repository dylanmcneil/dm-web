#!/usr/bin/env bash
# Deploys one released image to Render and waits until the site reports that version and is healthy.
#
# Usage: render-deploy.sh <version>        e.g. render-deploy.sh 1.4.0
# Env:   RENDER_DEPLOY_HOOK_URL  the service's deploy hook (already carries ?key=...)
#        IMAGE                   e.g. ghcr.io/dylanmcneil/dylanmcneil-web
#        SITE_URL                e.g. https://dylanmcneil.com
set -euo pipefail

version=${1:?usage: render-deploy.sh <version>}
: "${RENDER_DEPLOY_HOOK_URL:?RENDER_DEPLOY_HOOK_URL secret is not set}"
: "${IMAGE:?IMAGE is not set}"
: "${SITE_URL:?SITE_URL is not set}"

image_ref="$IMAGE:$version"
echo "Deploying $image_ref"

# Image-backed Render services take the image to deploy as imgURL (URL-encoded)
encoded=$(jq -rn --arg v "$image_ref" '$v | @uri')
curl -fsS -X POST "${RENDER_DEPLOY_HOOK_URL}&imgURL=${encoded}" -o /dev/null

for _ in $(seq 1 60); do
  live=$(curl -fsS "$SITE_URL/actuator/info" 2>/dev/null | jq -r '.build.version // empty' 2>/dev/null || true)
  if [ "$live" = "$version" ] && curl -fsS "$SITE_URL/actuator/health" 2>/dev/null | grep -q '"UP"'; then
    echo "Live and healthy at $SITE_URL: v$version"
    exit 0
  fi
  sleep 10
done

echo "::error::v$version was not live within 10 minutes (site reports: ${live:-nothing})"
exit 1
