#!/usr/bin/env bash
# Runs one heavy job (Gradle, tests, a benchmark) under the AGENTS.md "Parallel work" rules:
# the machine-wide lock, a free-memory check after taking it, a time limit, and the machine's load
# measured every 3 s into ~/.cache/tatrak-heavy-load.log (this run only), summed up at the end.
# The job runs at the lowest CPU priority, waits for a busy CPU to calm down and is stopped when memory runs out.
#   tools/run-heavy.sh [--mem MB] [--timeout DURATION] -- <command> [args...]
#   tools/run-heavy.sh -- ./gradlew -q testConversationsFreeDebugUnitTest
# --mem: what the job needs (default 5000, a Gradle run); 2048 MB spare is added on top (4096 when swap is full).
# --timeout: as for timeout(1) (default 60m). Also sets JAVA_HOME and ANDROID_HOME when unset.
# Emulators are started differently (flock -o, setsid nohup): knowledge/ops/test-environment.md.
set -euo pipefail
# a reader of the messages that went away must not end this script or change the job's exit code
trap '' PIPE
say() { echo "$*" >&2 || true; }
mem=5000 limit=60m
while [ $# -gt 0 ]; do
  case $1 in
    --mem) mem=$2; shift 2 ;;
    --timeout) limit=$2; shift 2 ;;
    --) shift; break ;;
    *) break ;;
  esac
done
[ $# -gt 0 ] || { sed -n '2,10p' "$0" >&2; exit 2; }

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
say "run-heavy: waiting for the heavy-job lock (up to 30 min)..."
flock -w 1800 9 || { say "run-heavy: lock still held after 30 min; another build or emulator holds it"; exit 75; }

cpus=$(nproc)
calm=0
for _ in $(seq 100); do # up to 5 min
  awk -v c="$cpus" '{exit !($1 <= c)}' /proc/loadavg && calm=1 && break
  sleep 3
done
[ "$calm" = 1 ] || { say "run-heavy: load $(cut -d' ' -f1 /proc/loadavg) on $cpus CPUs for 5 min; something else is busy"; exit 75; }

# with the swap nearly full nothing can be moved out, so more memory must stay free
spare=2048 floor=1500
if awk '/^SwapTotal:/{t=$2} /^SwapFree:/{f=$2} END{exit !(t > 0 && f < t / 10)}' /proc/meminfo; then
  say "run-heavy: swap is over 90% full"
  spare=4096 floor=3000
fi
floor=${TATRAK_HEAVY_FLOOR_MB:-$floor} # set only to test the stop
need=$((mem + spare))
avail=$(LC_ALL=C free -m | awk '/^Mem:/{print $7}')
case $avail in ''|*[!0-9]*) say "run-heavy: cannot read free memory from free -m"; exit 75 ;; esac
if [ "$avail" -lt "$need" ]; then
  say "run-heavy: ${avail} MB available, the job needs ${need} MB (${mem} + ${spare} spare)."
  say "Stop emulators you started yourself, or tell the owner what holds the memory:"
  ps -eo rss=,comm= --sort=-rss | awk 'NR<=5{printf "  %6d MB %s\n", $1/1024, $2}' >&2 || true
  exit 75
fi

# the job gets no copy of the lock (fd 9), so nothing it leaves running can keep it
# (nor does the sampler, which also ends when this script is killed)
load_log=~/.cache/tatrak-heavy-load.log
sample() {
  echo "time load1 available_mb swap_used_mb"
  while kill -0 $$ 2>/dev/null; do
    read -r load _ </proc/loadavg
    awk -v t="$(date +%T)" -v l="$load" '{m[$1]=$2} END{printf "%s %s %d %d\n", t, l,
      m["MemAvailable:"]/1024, (m["SwapTotal:"]-m["SwapFree:"])/1024}' /proc/meminfo
    sleep 3
  done
}
sample >"$load_log" 2>/dev/null 9>&- &
sampler=$!
say "run-heavy: load every 3 s in $load_log"
rc=0
# timeout makes itself the leader of a process group, so $job is also the group of all that the job starts
(trap - PIPE; exec nice -n 19 timeout --kill-after=30s "$limit" "$@") 9>&- &
job=$!
# keeps the lock while the job lives, also when only this script is killed (SIGKILL)
while kill -0 "$job" 2>/dev/null; do sleep 1 9>&-; done >/dev/null 2>&1 &
guard=$!
low=0 stopped=0 cancelled=0
trap 'cancelled=130; kill "$job" 2>/dev/null || true' INT
trap 'cancelled=143; kill "$job" 2>/dev/null || true' TERM
while kill -0 "$job" 2>/dev/null; do
  sleep 1 9>&-
  if awk -v f="$floor" '/^MemAvailable:/{exit !($2 / 1024 < f)}' /proc/meminfo; then low=$((low + 1)); else low=0; fi
  if [ "$low" -ge 5 ] && [ "$stopped" = 0 ]; then
    stopped=1
    kill "$job" 2>/dev/null || true
    say "run-heavy: under $floor MB available for 5 s, stopping the job"
  fi
done
wait "$job" || rc=$?
[ "$cancelled" = 0 ] || rc=$cancelled
[ "$stopped" = 0 ] || rc=75
case $rc in 75 | 124 | 130 | 137 | 143) # stopped: what ignored the signal must not run beside the next job
  for _ in $(seq 30); do kill -0 -- "-$job" 2>/dev/null || break; sleep 1 9>&-; done
  kill -KILL -- "-$job" 2>/dev/null || true ;;
esac
kill "$sampler" "$guard" 2>/dev/null || true
awk -v cpus="$cpus" 'NR==2{a=$3} NR>1{if($2>l)l=$2; if($3<a)a=$3; if($4>s)s=$4}
  END{printf "run-heavy: peak load %.1f on %d CPUs, least memory available %d MB, most swap used %d MB\n", l, cpus, a, s}' "$load_log" >&2 || true
exit "$rc"
