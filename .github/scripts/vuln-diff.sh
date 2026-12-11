#!/usr/bin/env bash
# Compares two Trivy JSON reports (--format json) and fails only on the vulnerabilities the second one adds.
# Usage: vuln-diff.sh <Target|Type> <what the first report scanned> <before.json> <after.json>
#   Target groups findings by lockfile (fs scans); Type by kind of package, e.g. ubuntu or jar (image scans, whose
#   targets name the image and so differ between the two).
#
# A finding is added when the report before had none for the same advisory and package in the same group, or when the
# package now has more vulnerable versions for that advisory than before (a second copy; when a copy is also bumped,
# both new versions are listed). A version change that is still vulnerable is not added: the vulnerability was already
# there, and failing would block the update that moves it on. A moved or renamed lockfile makes its findings added.
# Findings already there are listed and raise a warning; the daily scan (vuln-scan.yml) opens an issue for them.
set -euo pipefail

by=$1
before_name=$2
tmp=$(mktemp -d)

# One row per finding: group, package, version, advisory, severity, fixed in. Unique, so a package version found in
# several places counts once.
rows() {
  jq -r --arg by "$by" '.Results[]? | .[$by] as $group | .Vulnerabilities[]?
    | [$group, .PkgName, .InstalledVersion, .VulnerabilityID, .Severity, (.FixedVersion // "")] | @tsv' "$1" | sort -u
}
show() {
  { printf 'IN\tPACKAGE\tVERSION\tADVISORY\tSEVERITY\tFIXED IN\n'; cat "$1"; } \
    | if command -v column > /dev/null; then column -t -s $'\t'; else cat; fi
}

rows "$3" > "$tmp/before.tsv"
rows "$4" > "$tmp/after.tsv"
# FILENAME, not NR == FNR, which would take the second file for the first when the first is empty
awk -F'\t' '
  { k = $1 FS $2 FS $4 }
  FILENAME == ARGV[1] { was[k]++; had[k FS $3]; next }
  { now[k]++; row[FNR] = $0; key[FNR] = k; version[FNR] = k FS $3 }
  END { for (i in row) if (!(version[i] in had) && now[key[i]] > was[key[i]]) print row[i] }
' "$tmp/before.tsv" "$tmp/after.tsv" | sort > "$tmp/added.tsv"
# grep exits 1 when it selects nothing, which is not an error here
grep -v -x -F -f "$tmp/added.tsv" "$tmp/after.tsv" > "$tmp/existing.tsv" || [ $? -eq 1 ]

if [ -s "$tmp/existing.tsv" ]; then
  echo "Already in $before_name (the daily scan's issue tracks these):"
  show "$tmp/existing.tsv"
  echo "::warning::$(wc -l < "$tmp/existing.tsv") vulnerabilities were already in $before_name, so they do not fail this run; see the log"
fi
if [ -s "$tmp/added.tsv" ]; then
  echo "Added since $before_name:"
  show "$tmp/added.tsv"
  echo "::error::$(wc -l < "$tmp/added.tsv") vulnerabilities added since $before_name; see the log"
  exit 1
fi
echo "No vulnerabilities added since $before_name."
