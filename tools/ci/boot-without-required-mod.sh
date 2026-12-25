#!/usr/bin/env bash
# Missing required mod check (John, Dec 20 2026). Run from the repository root with Gradle 8.8.
#   tools/ci/boot-without-required-mod.sh <omitted loader ID> <mod whose requirement must be named>
# Boots the headless dev server with exactly one required mod left off the runtime classpath
# (-PdivOmitRequiredMod) and passes only if NeoForge refuses to start with a clear message naming
# that mod: a ModLoadingException, a "Mod <requirer> requires <omitted> ..." line, a
# "Currently, <omitted> is not installed" line, and no "Done (" startup line. Gradle's own exit
# code is not used, because runServer can exit 0 after the server itself failed to start.
set -uo pipefail

omit="$1"
requirer="$2"
log="missing-$omit.log"

mkdir -p run
echo "eula=true" > run/eula.txt
mkfifo server.stdin
exec 3<> server.stdin
timeout 660 gradle --no-daemon --stacktrace runServer "-PdivOmitRequiredMod=$omit" <&3 > "$log" 2>&1 &
gradle_pid=$!
elapsed=0
while kill -0 "$gradle_pid" 2>/dev/null; do
  if grep -qE 'Done \([0-9.]+s\)! For help, type "help"' "$log" 2>/dev/null; then
    printf 'stop\n' >&3
    break
  fi
  sleep 3; elapsed=$((elapsed + 3))
  if [ "$elapsed" -ge 600 ]; then break; fi
done
exec 3>&-
wait "$gradle_pid" 2>/dev/null || true
rm -f server.stdin

echo "=== $log (tail -200) ==="
tail -n 200 "$log" || true

fail=0
if grep -qE 'Done \([0-9.]+s\)! For help, type "help"' "$log"; then
  echo "::error::the server started without $omit; the requirement is not enforced"
  fail=1
fi
if ! grep -q 'net.neoforged.fml.ModLoadingException' "$log"; then
  echo "::error::expected a net.neoforged.fml.ModLoadingException (the server either started or failed for another reason)"
  fail=1
fi
if ! grep -qE "Mod $requirer requires $omit " "$log"; then
  echo "::error::expected a line saying 'Mod $requirer requires $omit ...'"
  fail=1
fi
if ! grep -qF "Currently, $omit is not installed" "$log"; then
  echo "::error::expected the line 'Currently, $omit is not installed'"
  fail=1
fi
if [ "$fail" -eq 0 ]; then
  echo "confirmed: without $omit, NeoForge refused to start and named $requirer's requirement on $omit"
fi
exit "$fail"
