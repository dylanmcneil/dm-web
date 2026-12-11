#!/usr/bin/env bash
# Holds production at a rolled-back release, so that the next merge to main does not deploy over the rollback.
#
# While any issue labelled deploy-freeze is open, CI/CD still releases each merge but does not deploy it.
# "Deploy a release" (deploy.yml) opens such an issue when it deploys an older release than the newest one, and closes
# it when it deploys the newest. It only ever edits or closes the issues it opened itself (they carry $FREEZE_MARKER in
# their body): a deploy-freeze issue opened by hand stays open until someone closes it.
#
# Usage: deploy-freeze.sh check                    prints the number of an open freeze issue, or nothing if none is open
#        deploy-freeze.sh hold <version>           opens a freeze issue for <version>, or updates the one it opened
#        deploy-freeze.sh failed <version>         says on that issue that the rollback to <version> may not be live;
#                                                  the freeze stays, so nothing deploys while it is looked into
#        deploy-freeze.sh lift <version> <since>   closes the freeze issues it opened before <since> (an ISO 8601 UTC
#                                                  time, the start of the run), saying <version> is live. An issue
#                                                  opened later belongs to a rollback that ran meanwhile, so it stays
# Env:   GH_TOKEN, GITHUB_REPOSITORY; for hold, failed and lift also GITHUB_SERVER_URL and GITHUB_RUN_ID
set -euo pipefail

label=deploy-freeze
usage='usage: deploy-freeze.sh check | hold <version> | failed <version> | lift <version> <since>'
cmd=${1:?$usage}
export FREEZE_MARKER='<!-- deploy-freeze: opened by Deploy a release -->'

# The REST issues list, not `gh issue list --label`: gh answers that from the search index, which can lag seconds
# behind an issue that was just opened, so a CI/CD run could miss a freeze a rollback opened moments before.
# The list includes pull requests, which are dropped.
open_freeze_issues() {
  gh api "repos/$GITHUB_REPOSITORY/issues?state=open&labels=$label&per_page=100" --jq "$1"
}

# The number of one open freeze issue, whoever opened it
any_issue() {
  open_freeze_issues '[.[] | select(.pull_request == null)][0].number // empty'
}

# The open freeze issues this script opened, oldest first, one number per line; only those created before
# $FREEZE_BEFORE if that is set
own_issues() {
  open_freeze_issues '[.[] | select(.pull_request == null) | select((.body // "") | contains(env.FREEZE_MARKER))
                           | select((env.FREEZE_BEFORE // "") == "" or .created_at < env.FREEZE_BEFORE)]
                      | sort_by(.number) | .[].number'
}

run_url() {
  echo "$GITHUB_SERVER_URL/$GITHUB_REPOSITORY/actions/runs/$GITHUB_RUN_ID"
}

case "$cmd" in
  check)
    any_issue
    ;;

  hold)
    version=${2:?$usage}
    title="Deploys paused: production is held at v$version"
    # Assignments, so that a failed lookup stops the script (a failure inside `for ... in $(...)` would not)
    issues=$(own_issues)
    issue=${issues%%$'\n'*}
    if [ -n "$issue" ]; then
      gh issue edit "$issue" --repo "$GITHUB_REPOSITORY" --title "$title" > /dev/null
      gh issue comment "$issue" --repo "$GITHUB_REPOSITORY" --body "Production is now held at v$version: $(run_url)" > /dev/null
      echo "Updated #$issue: production is held at v$version"
    else
      gh label create "$label" --repo "$GITHUB_REPOSITORY" --force --color B60205 \
        --description 'Production is held at an older release; CI/CD does not deploy while this is open' > /dev/null
      body=$(printf '%s\n' \
        "Production was rolled back to v$version: $(run_url)" \
        "" \
        "While this issue is open, CI/CD still releases each merge to \`main\` but does not deploy it, so the next" \
        "merge (a Dependabot update, for example) cannot put back the release that was rolled back." \
        "" \
        "To resume deploys, either:" \
        "" \
        "- fix \`main\`, then run **Deploy a release** with the newest release, which closes this issue; or" \
        "- close this issue. Nothing deploys then until the next merge to \`main\`." \
        "" \
        "$FREEZE_MARKER")
      url=$(gh issue create --repo "$GITHUB_REPOSITORY" --label "$label" --title "$title" --body "$body")
      echo "Opened $url: production is held at v$version"
    fi
    ;;

  failed)
    version=${2:?$usage}
    issues=$(own_issues)
    issue=${issues%%$'\n'*}
    if [ -n "$issue" ]; then
      gh issue edit "$issue" --repo "$GITHUB_REPOSITORY" \
        --title "Deploys paused: the rollback to v$version may not have gone live" > /dev/null
      gh issue comment "$issue" --repo "$GITHUB_REPOSITORY" --body "$(printf '%s\n' \
        "The rollback to v$version may not have gone live: its run failed, timed out or was cancelled: $(run_url)" \
        "" \
        "Check which release production runs at /actuator/info (\`build.version\`). Deploys stay paused until this" \
        "issue is closed or the newest release is deployed with **Deploy a release**.")" > /dev/null
      echo "Updated #$issue: the rollback to v$version may not have gone live"
    fi
    ;;

  lift)
    version=${2:?$usage}
    export FREEZE_BEFORE=${3:?$usage}
    issues=$(own_issues)
    for issue in $issues; do
      gh issue close "$issue" --repo "$GITHUB_REPOSITORY" \
        --comment "v$version, the newest release when this run started, is live, so deploys resume: $(run_url). A release made since then deploys with the next merge, or with **Deploy a release**." > /dev/null
      echo "Closed #$issue: deploys resume"
    done
    ;;

  *)
    echo "$usage" >&2
    exit 2
    ;;
esac
