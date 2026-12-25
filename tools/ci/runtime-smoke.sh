#!/usr/bin/env bash
# The ordinary startup check. Run from the repository root with Gradle 8.8.
# Boots the headless dev server, lets DIV build and step a real vehicle in it (made in code by
# GroundSupportFixtureProbe's wheel scenario, so no content pack is needed), closes it, and passes
# only if that vehicle stood with real load on all four wheels AND the server ran and closed
# cleanly from beginning to end (server-ran-clean.sh).
set -uo pipefail

log=server.log
limit=600 # seconds, as before

mkdir -p run/config
echo "eula=true" > run/eula.txt
cat > run/config/dynamic-immersive-vehicles.json <<'EOF'
{"vehicles": {"divtest:wheels": {"massKg": 350.0, "upperMassFraction": 0.5}}}
EOF

mkfifo server.stdin
# Read-write, so opening it can never block, even if Gradle exits before it reads its input.
exec 3<> server.stdin
DIV_GROUND_SUPPORT_FIXTURE=wheels timeout 660 gradle --no-daemon --stacktrace runServer <&3 > "$log" 2>&1 &
gradle_pid=$!
status=ENDED_EARLY
elapsed=0
while kill -0 "$gradle_pid" 2>/dev/null; do
  if grep -qF '[DIV groundSupportFixture] scenario=wheels COMPLETE' "$log" 2>/dev/null; then status=VEHICLE_STOOD; break; fi
  if grep -qE '\[DIV groundSupportFixture\].*FAILED' "$log" 2>/dev/null; then status=VEHICLE_FAILED; break; fi
  if grep -qE '\[[^]]*/FATAL\]|Mixin[A-Za-z]*(Error|Exception)|FAILED TO APPLY MIXIN|Exception in thread "main"' "$log" 2>/dev/null; then status=CRASHED; break; fi
  sleep 3; elapsed=$((elapsed + 3))
  if [ "$elapsed" -ge "$limit" ]; then status=TIMEOUT; break; fi
done
printf 'stop\n' >&3
exec 3>&-
gradle_exit=0
wait "$gradle_pid" 2>/dev/null || gradle_exit=$?
rm -f server.stdin

echo "=== $log (tail -200) ==="
tail -n 200 "$log" || true
echo "=== the test vehicle ==="
grep -F '[DIV groundSupportFixture]' "$log" | cut -c1-600 || true
echo "=== result: $status, Gradle exit code $gradle_exit ==="

fail=0
if [ "$status" != VEHICLE_STOOD ]; then
  echo "::error::no vehicle came to stand on its wheels in the test server (result: $status)"
  fail=1
fi
# A vehicle check that failed while the server was closing must not slip through either.
if grep -qE '\[DIV groundSupportFixture\].*FAILED' "$log"; then
  echo "::error::the test vehicle's own checks failed"
  fail=1
fi
bash tools/ci/server-ran-clean.sh "$log" "$gradle_exit" || fail=1
exit "$fail"
