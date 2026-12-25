#!/usr/bin/env bash
# Checks server-ran-clean.sh itself against made-up logs, so that a server that freezes or crashes
# after starting can't turn the startup check green again (it did until Dec 25 2026).
set -uo pipefail
cd "$(dirname "$0")"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
fail=0

started='[17:57:50] [Server thread/INFO] [minecraft/DedicatedServer]: Done (7.758s)! For help, type "help"'
saved='[17:59:03] [Server thread/INFO] [minecraft/MinecraftServer]: ThreadedAnvilChunkStorage: All dimensions are saved'
watchdog='[17:58:57] [Server Watchdog/FATAL] [ne.ne.ne.co.NeoForgeMod/]: Preparing crash report with UUID 0'

# check <name> <expected exit code> <Gradle exit code> <crash report: yes|no> <log line>...
check() {
  local name="$1" expected="$2" gradle_exit="$3" report="$4" got=0
  shift 4
  rm -rf "$work/case"; mkdir -p "$work/case/crash-reports"
  printf '%s\n' "$@" > "$work/case/log"
  if [ "$report" = yes ]; then echo "---- Minecraft Crash Report ----" > "$work/case/crash-reports/crash-server.txt"; fi
  bash ./server-ran-clean.sh "$work/case/log" "$gradle_exit" "$work/case/crash-reports" > "$work/case/out" 2>&1 || got=$?
  if [ "$got" -eq "$expected" ]; then echo "ok: $name"; else echo "::error::$name: exit code $got, expected $expected"; sed 's/::error::/  /' "$work/case/out"; fail=1; fi
}

check "a clean run passes" 0 0 no "$started" "$saved"
check "a watchdog after startup fails" 1 0 no "$started" "$watchdog" "$saved"
check "a crash report alone fails" 1 0 yes "$started" "$saved"
check "a failed Gradle task alone fails" 1 1 no "$started" "$saved"
check "a server that never closed fails" 1 124 no "$started"
check "a server that never started fails" 1 0 no "$saved"
check "any other FATAL line fails" 1 0 no "$started" "[17:58:57] [main/FATAL] [mixin/]: broken" "$saved"
check "what really happened on Dec 25 2026 fails" 1 1 yes "$started" "$watchdog" "$saved"
exit "$fail"
