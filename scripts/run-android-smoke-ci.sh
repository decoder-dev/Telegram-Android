#!/usr/bin/env bash
# Outer budget for the full emulator script, not a replacement for test timeouts.
set -euo pipefail
: "${BANANA_SMOKE_STARTED_EPOCH:?smoke job start time missing}"
[[ "$BANANA_SMOKE_STARTED_EPOCH" =~ ^[0-9]+$ ]]
now=$(date +%s)
elapsed=$((now - BANANA_SMOKE_STARTED_EPOCH))
((elapsed >= 0))
# 105-minute job: leave at least 10 minutes for emulator teardown/evidence upload.
remaining=$((95 * 60 - elapsed))
# The action itself can consume time downloading/booting an image before this
# script starts. Bound that complete step using the same deadline.
if [[ "${1:-}" == --action-timeout ]]; then
  minutes=$((remaining / 60))
  ((minutes <= 75)) || minutes=75
  if ((minutes <= 0)); then
    echo 'No emulator action budget remaining before diagnostic reserve.' >&2
    exit 1
  fi
  printf 'minutes=%s\n' "$minutes"
  exit 0
fi
cap=$((68 * 60))
((remaining <= cap)) || remaining=$cap
# Keep the runner's evidence directory untouched until the Python empty-dir
# freshness check has passed. The workflow collects this separate log afterward.
mkdir -p build
printf 'Full suite budget: %ss; setup elapsed: %ss\n' "$remaining" "$elapsed" | tee build/banana-smoke-workflow-budget.log
if ((remaining <= 0)); then
  echo 'No smoke budget remaining before required diagnostic upload.' >&2
  exit 1
fi
# On deadline GNU timeout reports failure; the emulator action can then tear down,
# and the always-run diagnostic upload can preserve partial progress. No pass-by-timeout.
exec timeout --signal=TERM --kill-after=20s "${remaining}s" python3 scripts/run-android-smoke.py "$@"
