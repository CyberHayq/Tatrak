#!/usr/bin/env bash
# Copies the results of the security-guidance plugin's reviews to a file that stays: the plugin's own
# log rotates within hours. Run by a Claude Code Stop hook; safe to run by hand and at the same time twice.
set -euo pipefail
export LC_ALL=C
umask 077
cd "${1:-$HOME/.claude/security}"
exec 9>reviews.lock
flock -w 5 9
touch reviews.log
# every line starts with its time, so a sorted union keeps the order and drops what is already there
{ cat log.txt.1 log.txt 2>/dev/null || true; } |
  { grep -a '^\[20' || true; } |
  { grep -avE '\] (extensibility: skipping|Hook called with args|Processing: hook_event|UPS: |Captured git baseline|Updated git baseline|Stop hook: (review_set|no changes|empty review set))' || true; } |
  sort -u - reviews.log -o reviews.log.new
mv reviews.log.new reviews.log
