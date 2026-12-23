# DIV QA driver (test only)

A small companion mod for test clients only. It lets the person in a vehicle's driver seat start
the engine and make one fixed, repeatable drive with typed chat commands, so a test input tool that
can't hold a key down can still drive. It never ships: DIV's own build, jar and release workflows
don't include it, and it does nothing unless the game starts with `-Ddivqa.driver=true`.

It depends only on Immersive Vehicles 24.0.0, so it loads next to any DIV test jar (for example the
PR #64 body trace jar or the PR #65 end taper jar), one DIV jar at a time.

## Why typed commands

Immersive Vehicles reads its vehicle keys (W, S, U, R, N and the rest) by asking whether the key is
down at the moment it checks, once per client tick (`ControlSystem.ControlsKeyboard#isPressed`, which
calls `glfwGetKey`). A key pressed and released between two checks is never seen. Holding the
starter on IV's panel also needs the mouse button held down (`GUIPanel` engages the starter on press
and lets go on release). Typed chat arrives as characters, however briefly each key is pressed.

## What it does, and what it doesn't

Nothing here moves the vehicle or changes DIV. Each command changes the same IV state that IV's own
controls change, on the server:

- `/divqa start` does what IV's autostart does when a driver sits down: asks for neutral, sends the
  engine's autostart signal (IV turns on the magneto and runs the electric starter until the engine
  catches, using fuel and battery as usual) and releases the parking brake.
- `/divqa drive [throttle] [ticks]` shifts from neutral into first with IV's own shift, holds IV's
  throttle at `throttle` (default 0.3) for `ticks` server ticks (default 100, which is 5 seconds),
  then sets throttle to 0 and the brake to full. It stops early if the driver gets out, the engine
  stops, or the driver presses the brake or parking brake. Engine power, gears, tires and DIV's
  physics do the rest.
- `/divqa reverse [throttle] [ticks]` is the same hold in reverse. It shifts into reverse with IV's
  own shifts (from a forward gear through neutral, then down one; IV refuses while the car is still
  moving forward, and chat says so), then holds the throttle the same way.
- Both take an optional fourth value, a distance in blocks (0.5 to 256): `/divqa drive 0.3 400 12`
  or `/divqa reverse 0.3 400 6`. The hold stops as soon as the car is that far, in a straight line,
  from where the drive started, or at the tick limit, whichever comes first. The brake starts at
  that distance, so the car rolls on for its braking distance; the log's `travelled=` shows where it
  stopped. Leave room behind the stop point.
- `/divqa neutral` shifts into neutral, for example before a forward drive after a reverse one
  (a forward drive still refuses to start from reverse).
- The hold also stops if IV's gear leaves the drive's direction (reason `gear`).
- `/divqa stop` ends a drive now: throttle 0, brake full.
- `/divqa status` shows engine, gear, brake, fuel and battery in chat and in the log.

Each command acts only on the vehicle whose driver seat the person typing it sits in. No operator
permission or cheats are needed.

## Set up once (test client only, never John's client or saves)

1. Put two jars in the test client's `mods` folder: the DIV jar under test and `divqadriver-0.2.0-qa.jar`.
2. In the test client's `config/mtsconfigclient.json`, set `controlSettings` → `simpleThrottle` →
   `"value": false`. With IV's default (`true`), IV holds the brake whenever the car is stopped and W
   is up, and `/divqa drive` will say so and not start.
3. Add `-Ddivqa.driver=true` to the client's JVM arguments, along with the run's own flags. For the
   PR #64 body trace, leave out `-Ddiv.debugBodyPoseDrive`: this mod replaces that hold, and the
   trace window still opens on the first tick with throttle.
4. Play in creative mode in a disposable world copy. A creative driver needs no fuel.

## Make the start positions once

In a disposable copy of the test world, for each route:

1. Place the Mercedes on the route's start mark, facing straight along the route (the flat line, or
   straight at the sandstone seam). Get out.
2. Save and quit, then copy that save (for example `flat-start` and `seam-start`).

Restore the matching copy before every launch. The car then starts in exactly the same place each
time. Every drive logs `pos=` and `angles=` at the start and the end, so two runs can be checked for
the same start.

## Each launch (single taps only)

1. Restore the route's world copy, launch the test client and load the world.
2. Right-click the Mercedes's driver seat. Gauges at the bottom of the screen mean it's the driver seat.
3. Press T, type `/divqa start`, press Enter. Chat says `Engine running (… rpm)` when it catches
   (or `Engine running already`), the engine sound starts and the tachometer needle rises.
4. Press T, type `/divqa drive`, press Enter. Chat says `Driving: throttle 0.3000 for 100 ticks`.
   Touch nothing. After 5 seconds the car brakes by itself: `Throttle off, brake on (interval)`,
   then `Stopped. Drive finished.`
5. To stop at any moment: T, `/divqa stop`, Enter.
6. Save and quit. Keep `logs/latest.log`.

If a command can't go ahead, chat says why (driver seat, engine not running, brake on, empty tank).

Use the same throttle and ticks for every run you compare. `/divqa drive 0.2 160` would be 20%
throttle for 8 seconds.

For a reverse run, start facing away from the ramp (or reverse back down it) and type
`/divqa reverse 0.3 100`, or with a distance limit `/divqa reverse 0.3 400 6`. After a reverse run,
type `/divqa neutral` before the next `/divqa drive`.

## Log lines

All start with `[DIV QA driver]`: `start`, `engine running`, `drive start` or `reverse start` (with
`direction=` and `maxDistance=`), `drive stop reason=…` (`interval`, `distance`, `gear`, `brake`,
`dismount`, `engine` or `command`) and `drive end reason=rest|timeout`, each with engine state,
throttle, brake, fuel, battery, `axialVelocity`, `pos=` and `angles=`; stop and end lines also
carry `direction=` and `travelled=` (blocks in a straight line from the start). `neutral` logs the
gear change.
A fair A/B pair has the same `pos=`/`angles=` at `drive start` and close `axialVelocity` at
`drive stop` on the same route.

## What CI checks, and what only a real drive shows

CI (`.github/workflows/qa-driver.yml`) compiles the mod against Immersive Vehicles 24.0.0, runs the
unit tests for the drive's start, stop and refusal rules, boots a headless server with IV and this
mod, and runs `/divqa status`, `/divqa reverse 0.3 100 6` and `/divqa drive 0.3 100 6` from the
console to check the commands, including the distance argument, are registered and answer.
CI has no vehicle pack, so only a real drive shows that the Mercedes's engine catches, how fast 0.3
for 100 ticks goes, and whether that reaches the seam.
