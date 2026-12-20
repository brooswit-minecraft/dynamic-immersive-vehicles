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

1. Same everything across runs: the same Mercedes 230 variant, the same tires, the same DIV jar
   and config, and the same two routes:
   - **Flat control:** low speed (light throttle) in a straight line on flat ground for ~10 s.
   - **Sandstone seam:** the same approach onto the sandstone entry seam at the speed John used.
2. Find the key: spawn the car, look at it, run `/div tuning`, note the `packID:systemName`.
3. Run A (trace only), once per route, restoring the world copy before each launch:
   `-Ddiv.debugBodyPose=true -Ddiv.debugBodyPoseVehicle=<key> -Ddiv.debugBodyPoseObject=body`
4. Run B (only the `body` object's animation suppressed), the same two routes:
   `-Ddiv.debugBodyPose=true -Ddiv.debugBodyPoseVehicle=<key> -Ddiv.debugBodyPoseObject=body -Ddiv.debugBodyPoseSuppressBodyAnimation=true -Ddiv.debugBodyPoseSuppressObjects=body`
5. Keep `logs/latest.log` from each of the four launches.

Both windows wait for the first tick with throttle above zero, so nothing is logged until the
car is driven. Each window traces one drive per launch (it closes after its tick budget), which is why each route
gets its own launch. Raise `-Ddiv.debugBodyPoseTicks` if a route takes longer than 10 s.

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
