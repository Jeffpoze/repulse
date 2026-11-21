#!/usr/bin/env bash
# Turns compiler and test failures in the Gradle log into GitHub annotations (no secrets in this log).
set -uo pipefail
LOG="${1:-build.log}"
[[ -f "$LOG" ]] || exit 0
grep -E '^e: |error:|FAILED$|What went wrong|Lint found|tests completed, [0-9]+ failed' "$LOG" | head -40 > /tmp/errors.txt || true
if [[ -s /tmp/errors.txt ]]; then
  # One annotation per chunk, URL-encoding newlines as GitHub expects.
  split -l 8 /tmp/errors.txt /tmp/errchunk.
  for f in /tmp/errchunk.*; do
    msg="$(sed ':a;N;$!ba;s/%/%25/g;s/\r//g;s/\n/%0A/g' "$f")"
    echo "::error title=Gradle build failure::${msg}"
  done
fi
