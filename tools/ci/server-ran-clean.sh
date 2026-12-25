#!/usr/bin/env bash
# Did a headless dev server that was started for a test really run and close cleanly? Run from the
# repository root after the server's Gradle process has ended.
#   tools/ci/server-ran-clean.sh <server log> <Gradle's exit code> [<crash report folder>]
# "It printed Done" isn't enough: the server can freeze right after that, be ended by its own
# watchdog a minute later, and still have started. So this fails on a watchdog or any other FATAL
# line, a crash report, a failed Gradle task, or a server that never saved and closed, whenever that
# happened, and prints the crash report.
set -uo pipefail

log="$1"
gradle_exit="$2"
crash_reports="${3:-run/crash-reports}"

fail=0
problem() { echo "::error::$1"; fail=1; }

if ! grep -qE 'Done \([0-9.]+s\)! For help, type "help"' "$log"; then
  problem "the server never finished starting"
fi
if grep -qE '\[Server Watchdog/' "$log"; then
  problem "the server froze and its watchdog ended it"
elif grep -qE '\[[^]]*/FATAL\]' "$log"; then
  problem "the server logged a FATAL error"
fi
if grep -qE 'Mixin[A-Za-z]*(Error|Exception)|FAILED TO APPLY MIXIN|Exception in thread "main"' "$log"; then
  problem "a Mixin or the main thread failed"
fi
if [ -d "$crash_reports" ] && [ -n "$(find "$crash_reports" -type f -name '*.txt' -print -quit)" ]; then
  problem "the server wrote a crash report"
  while IFS= read -r report; do
    echo "=== $report (first 80 lines) ==="
    head -n 80 "$report" | cut -c1-300
  done < <(find "$crash_reports" -type f -name '*.txt' | sort)
fi
if [ "$gradle_exit" -ne 0 ]; then
  problem "Gradle's runServer ended with exit code $gradle_exit"
fi
if ! grep -qE 'ThreadedAnvilChunkStorage: All dimensions are saved' "$log"; then
  problem "the server never saved its world and closed"
  echo "=== the last lines it logged ==="
  tail -n 30 "$log" | cut -c1-300
fi

if [ "$fail" -eq 0 ]; then echo "confirmed: the server started, kept running and closed cleanly"; fi
exit "$fail"
