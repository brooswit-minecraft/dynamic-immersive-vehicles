# Body pose ownership comparison (QA only, opt-in)

Question: does anything besides DIV's physics pose rotate the rendered vehicle body, so that the
body looks jerky even while large tires drive smoothly? This is a measurement, not a fix. Every
flag below is off by default; with none set, no code path changes.

## What the code shows (main a6afc0b, IV read from upstream source)

For an active, untowed DIV vehicle each side has one writer of `orientation`:

- **Server:** `PhysicsBridge.Body#step` copies the Sable solver pose into `v.orientation`
  (`r.m00=m.m00() ... r.convertToAngles()`). `captureReplacementState` also writes it, but only
  when a body is replaced.
- **Client:** `VehicleMovementMixin#div$move` adds the received server rotation delta to
  `orientation.angles` and calls `updateToAngles()`, once per tick, in full (no smoothing).

IV's own orientation writers in `AEntityVehicleD_Moving#moveVehicle` (the `multiply(rotationApplied)`
step, the client delta correction and the towed `set(rotation)`) never run, because `div$move`
cancels `moveVehicle` at HEAD. IV still copies `orientation` into `prevOrientation` at the start of
each tick and draws the body at `getInterpolatedOrientation(prev, current, partialTicks)`.

The one IV contribution left is per model object: `RenderableModelObject#render` multiplies each
object's render transform by its JSON animation matrix (`switchbox.netMatrix`). If a vehicle's JSON
animates a body object from motion or suspension variables, that rotation is drawn on top of
DIV's pose. Review on PR #64 found that the Mercedes 230 in MTS Official Pack V29 applies
`body_roll` and `body_pitch` rotations to its `body` object, fed by sideways movement and
acceleration. That is a second visual rotation layer, not a second writer of the physics
orientation, and it is not yet shown to cause the jerk. The comparison below measures it.

## Flags

| Flag | Meaning |
| --- | --- |
| `-Ddiv.debugBodyPose=true` | Turns the trace on. |
| `-Ddiv.debugBodyPoseVehicle=<packID:systemName or entity UUID>` | Required. The vehicle to trace. `/div tuning` prints the key while you look at the vehicle. |
| `-Ddiv.debugBodyPoseTicks=<n>` | Ticks per side, from that side's first throttled tick. Default 200 (10 s), max 2400. |
| `-Ddiv.debugBodyPoseSuppressBodyAnimation=true` | Renderer only: the selected vehicle's own model objects are drawn without their JSON animation matrices. |
| `-Ddiv.debugBodyPoseSuppressObjects=a,b` | Optional: suppress only these object names (from a run A summary line). |
| `-Ddiv.debugBodyPoseObject=<name>` | Optional: sample this one object by name on every frame (`body` for the Mercedes), and build `renderedBodyAngles` from it instead of from the frame's largest animation. |
| `-Ddiv.debugBodyPoseDrive=<throttle>,<ticks>` | Optional, QA only. Once per vehicle per launch: after one gas tap from a player in the driver seat with no brake or parking brake on, the server holds the throttle at `<throttle>` (above 0, up to 1) for `<ticks>` ticks (default 100, max 400), then sets it to 0. It stops early, also setting 0, on dismount or on any brake. Needs the two flags above it on; a malformed value logs one warning and drives nothing. |

The throttle hold writes only the selected vehicle's throttle, and only while it runs plus once
to 0 when it stops. Steering, brake, gear and every other input stay with the driver, and physics
runs unchanged on whatever throttle it sees. It does not touch the production taper (#65).

Suppression is reversible by relaunching without the flag. It skips one matrix multiply in the
client's render call and nothing else: IV's animations still evaluate (visibility and light state
are unchanged), wheels and other parts render through their own entities with their own
animation, the camera is computed separately, and the server and Sable never see it.

## Log lines

All lines start with `[DIV debugBodyPose]`.

- `armed` once per side: the key, tick budget and suppression settings in effect.
- `tick side=server`: `solverAngles` (the solver pose just copied into the vehicle), `prevAngles`,
  `tickDeltaR` (the Euler delta IV sends this tick) and the cumulative `serverDeltaR`.
- `tick side=client`: cumulative `serverDeltaR` as received, `clientDeltaRBefore`, the
  `rotationApplied` this tick, and IV's `prevAngles` and `currAngles` after it.
- `frame` once per opaque render pass while the client window is open: `ticksExisted`,
  `partialTicks`, `prevAngles`, `currAngles`, `interpAngles` (what IV draws the entity at),
  `animatedObjects`, `animMaxObject` and `animMaxAngles` (the largest object animation this
  frame), `renderedBodyAngles` (interpolated pose times the body object's animation, or the
  interpolated pose when it was suppressed), `suppressedObjects` and `animationHookApplied`.
  With `-Ddiv.debugBodyPoseObject` set, also `sampleObject`, `sampleSeen`, `sampleAngles` and
  `sampleSuppressed` for that object, and `renderedBodyAngles` uses it. `sampleSeen=false` means
  the object was not drawn through an animation that frame (a wrong name, or no animation on it).
- `drive armed` once, then `drive start` (tap throttle, hold throttle, gear, `axialVelocity`),
  `drive stop reason=interval|dismount|brake` (`heldTicks`, gear, `axialVelocity`,
  `indicatedSpeed`), or `drive waiting ignoredTap=brake` once if the tap came with a brake on.
  Only with `-Ddiv.debugBodyPoseDrive`.
- `summary` once when the client window ends: every object that showed any animation rotation,
  with its largest angle, or `none`.

Angles are IV's degrees: x pitch, y yaw, z roll. Every line carries `nanoTime`; in single player
the server and client share one JVM, so `nanoTime` puts server ticks, client ticks and frames on
one clock. Join frames to client ticks by `ticksExisted`, and order within a tick by `partialTicks`.

If `tick` lines appear but no `frame` lines, the render hook did not bind to this IV build. If
`frame` lines show `animationHookApplied=false`, the animation hook did not bind, and the
animation columns mean nothing for that run.

## Procedure

Do not use John's current client or his existing save. Use a separate client instance and a
fresh world (or a copy made for this test), restored from the same copy before every launch.

### One-trigger drive (QA throttle hold)

The hold replaces holding W, so every run gets the same throttle for the same time.

Set once in the test client only: `config/mtsconfigclient.json`, `controlSettings.simpleThrottle`
`"value": false`. With IV's default (true), letting go of W below about 7 m/s makes IV apply the
brake by itself, and the brake stops the hold.

Per launch:

1. Stand the Mercedes at the route's start mark, facing the route. Sit in the driver seat.
2. Start the engine: open the panel (U), click the right half of ENGINE (ignition), then click
   and hold it until the engine runs (starter). Close the panel.
3. If the parking brake is on, press N. Press R once to shift from neutral into first.
4. Tap W once and let go. The log shows `drive start`. Steer only; do not touch W or S.
5. The hold ends by itself (`drive stop reason=interval`). Pressing S or getting out ends it early
   (`reason=brake` or `reason=dismount`), which spoils that run.

A tap made with a brake on logs `drive waiting ignoredTap=brake` and does not start; release the
brake and tap again. A second W press during the hold is overridden by the hold.

### Runs

1. Same everything across runs: the same Mercedes 230 variant, the same tires, the same DIV jar
   and config, the same drive flag, and the same two routes:
   - **Flat control:** a straight line on flat ground.
   - **Sandstone seam:** the same start mark facing the sandstone entry seam.
2. Find the key: spawn the car, look at it, run `/div tuning`, note the `packID:systemName`.
3. Run A (body animation on), once per route, restoring the world copy before each launch:
   `-Ddiv.debugBodyPose=true -Ddiv.debugBodyPoseVehicle=<key> -Ddiv.debugBodyPoseObject=body -Ddiv.debugBodyPoseTicks=160 -Ddiv.debugBodyPoseDrive=0.3,100`
4. Run B (only the `body` object's animation suppressed), the same two routes:
   `-Ddiv.debugBodyPose=true -Ddiv.debugBodyPoseVehicle=<key> -Ddiv.debugBodyPoseObject=body -Ddiv.debugBodyPoseTicks=160 -Ddiv.debugBodyPoseDrive=0.3,100 -Ddiv.debugBodyPoseSuppressBodyAnimation=true -Ddiv.debugBodyPoseSuppressObjects=body`
5. Keep `logs/latest.log` from each of the four launches.

`0.3,100` is a starting point for a slow drive (5 s of 30% throttle); change it if the car is too
fast or too slow for the seam, but use the same value for A and B. Compare `drive stop`
`axialVelocity` between A and B for the same route: if they differ by more than a little, the
runs did not match. The trace windows open on the same tap and run 160 ticks (8 s), covering the
hold and some coasting. Each window traces one drive per launch, which is why each route gets
its own launch.

## Reading the result

- Run A `summary ... animatedObjectsSeen=none` and `animatedObjects=0` on every frame: IV body
  animation adds nothing to this vehicle, so the rendered body is DIV's pose alone and the
  two-owner theory is ruled out for this car. Run B is then the same picture by construction.
- Run A shows animated objects whose angles move with speed or terrain: compare frame-to-frame
  steps of `renderedBodyAngles` against `interpAngles` in run A, then against run B. If the steps
  shrink to match `interpAngles` once suppressed, IV animation is the second owner, and the object
  names say which.
- Either way, the tick lines show whether the pose DIV hands to IV is itself uneven: look for
  client ticks with zero `rotationApplied` followed by a double-sized one, or `currAngles` steps
  that differ from the server's `tickDeltaR`.
