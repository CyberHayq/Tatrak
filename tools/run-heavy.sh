#!/usr/bin/env bash
# Runs one heavy job (Gradle, tests, a benchmark) under the AGENTS.md "Parallel work" rules:
# the machine-wide lock, a free-memory check after taking it, and a time limit.
#   tools/run-heavy.sh [--mem MB] [--timeout DURATION] -- <command> [args...]
#   tools/run-heavy.sh -- ./gradlew -q testConversationsFreeDebugUnitTest
# --mem: what the job needs (default 5000, a Gradle run); 2048 MB spare is added on top.
# --timeout: as for timeout(1) (default 60m). Also sets JAVA_HOME and ANDROID_HOME when unset.
# Emulators are started differently (flock -o, setsid nohup): knowledge/ops/test-environment.md.
set -euo pipefail
mem=5000 limit=60m
while [ $# -gt 0 ]; do
  case $1 in
    --mem) mem=$2; shift 2 ;;
    --timeout) limit=$2; shift 2 ;;
    --) shift; break ;;
    *) break ;;
  esac
done
[ $# -gt 0 ] || { sed -n '2,8p' "$0" >&2; exit 2; }

if [ -z "${JAVA_HOME:-}" ]; then
  for j in ~/.jdks/jdk-25* /usr/lib/jvm/java-25-openjdk; do [ -d "$j" ] && export JAVA_HOME=$j && break; done
fi
root=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
if [ -z "${ANDROID_HOME:-}" ] || [ ! -d "$ANDROID_HOME/platforms" ]; then
  sdk=$(sed -n 's/^sdk\.dir=//p' "$root/local.properties" 2>/dev/null || true)
  [ -n "$sdk" ] && export ANDROID_HOME=$sdk
fi

mkdir -p ~/.cache
exec 9>~/.cache/tatrak-heavy.lock
echo "run-heavy: waiting for the heavy-job lock (up to 30 min)..." >&2
flock -w 1800 9 || { echo "run-heavy: lock still held after 30 min; another build or emulator holds it" >&2; exit 75; }

need=$((mem + 2048))
avail=$(LC_ALL=C free -m | awk '/^Mem:/{print $7}')
case $avail in ''|*[!0-9]*) echo "run-heavy: cannot read free memory from free -m" >&2; exit 75 ;; esac
if [ "$avail" -lt "$need" ]; then
  echo "run-heavy: ${avail} MB available, the job needs ${need} MB (${mem} + 2048 spare)." >&2
  echo "Stop emulators you started yourself, or tell the owner what holds the memory:" >&2
  ps -eo rss=,comm= --sort=-rss | head -5 | awk '{printf "  %6d MB %s\n", $1/1024, $2}' >&2
  exit 75
fi

# the job gets no copy of the lock (fd 9), so nothing it leaves running can keep it
timeout --kill-after=30s "$limit" "$@" 9>&-
