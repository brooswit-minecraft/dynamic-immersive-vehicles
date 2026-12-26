# Dynamic Immersive Vehicles

Independent experimental companion for Immersive Vehicles 24.0.0, Sable 2.0.5,
NeoForge 21.1.265, and Minecraft 1.21.1. No upstream source, assets, or dependency
jars are modified, copied, bundled, or published here.

> **Unverified prototype:** hosted compilation and focused tire-math/
> classification tests are separate from in-game acceptance. Do not deploy
> this build to an existing world until the runtime checklist in
> [VERIFICATION.md](VERIFICATION.md) passes.

## Runtime requirements

DIV refuses to load unless all of these are installed, on both client and server:

| Mod | Loader ID | Supported version | Notes |
| --- | --- | --- | --- |
| Immersive Vehicles | `mts` | 24.x (`[24.0.0,25)`) | Pinned for builds as `curse.maven:minecraft-transport-simulator-286703:7926606`. |
| Sable | `sable` | 2.0.x (`[2.0.5,2.1)`) | |
| Sable Companion | `sablecompanion` | 1.6.x (`[1.6.0,1.7)`) | |
| Layered Block Generation | `smoothslopes` | 0.4.0 or newer | [layered-block-generation](https://github.com/brooswit-minecraft/layered-block-generation) releases. |
| Layered Block Slopes | `layeredblockslopes` | 0.1.0 or newer | The thin add-on from [layered-block-slopes](https://github.com/brooswit-minecraft/layered-block-slopes) releases. It requires Layered Blocks 0.8.0 or newer. |

Layered Blocks (loader ID `layeredslopes`, from
[layered-blocks](https://github.com/brooswit-minecraft/layered-blocks)) is
also needed, but DIV does not declare it: Layered Block Generation and Layered
Block Slopes both require it, so NeoForge names it through them if it is
missing. DIV uses no code from Layered Blocks, Generation or Slopes; it only
requires them to be present. None of them depends on DIV, so there is no
dependency cycle.

The optional DIV erosion compatibility mod and the Layered Block Vanilla
Immersion (Grading) relationship are unchanged: DIV still declares neither,
and the erosion mod still lists DIV as optional.

The exact supported stack is pinned in `gradle.properties`
(`layeredblockgeneration_*`, `layeredblocks_*`, `layeredblockslopes_*`) as
GitHub release assets with sha512s. `build.gradle` downloads and checks those
jars and puts them on the dev/CI runtime classpath only (never compiled
against, never bundled). The release build adds `REQUIRED_DEPENDENCIES.txt`
with the exact versions, download links and sha512s to attach next to the
jar.

## Scope

Companion physics now applies to every eligible IV vehicle **by default**,
across content packs, with no per-car registration or opt-in. It classifies
each vehicle from IV's own definition at the moment it is needed:

- **Ground vehicles (wheeled or tracked), any wheel/track count.** Not just
  four-wheel cars: one wheel, three wheels, six wheels, and tracked vehicles
  all map their installed ground-contact devices, vehicle mass, and chassis
  bounds to one server-owned Sable rigid body with raycast spring/damper
  suspension and combined tire/track grip. A track-steered vehicle
  (`hasSkidSteer`) turns by differential track force instead of a steerable
  wheel. IV remains responsible for models, seats, controls, persistence, and
  movement packets.
- **Fixed-wing aircraft and blimps** (`motorized.isAircraft` / `isBlimp`,
  with no installed rotor propeller): a server-owned Sable rigid body using a
  separate flight force model instead of the ground solver - wing lift
  (IV's own lift curve and flaps, holding at the stall angle), parasitic+induced drag,
  aileron/elevator/rudder control torques, and thrust. The thrust is the sum
  of what every installed propeller and jet pushes with, by IV's own formulas
  and along each one's own axis, so more or bigger engines pull harder and one
  dead engine pulls to its side; a vehicle whose own config entry sets
  `driveForce` keeps that one force along the nose instead, linear in the
  throttle. Wings, control surfaces and propellers in content packs are made for
  IV's own airspeed, which is a vehicle's speed through the world divided by its
  speed factor (0.35), so the forces here are worked out from that too. They are also made
  for IV's own gravity, which through the world is a third of the physics engine's
  (3.4 against 11 m/s²). So a plane fast enough for its wings to carry that weight
  weighs what it does in IV; below that speed the rest comes back bit by bit, and a
  plane that stands or falls flat keeps its whole weight. On the ground it stands, steers and brakes on its own landing gear
  (see below). A blimp with a configured, nonzero `ballastVolume`
  additionally gets mass/gravity-compatible neutral-buoyancy lift plus
  ballast trim - gated and scaled the way IV's own ballast system is, not a
  literal displaced-air calculation on that field's raw number (which is
  normally `emptyMass / 1000`, a small control-authority number, not an SI
  volume sized to displace the vehicle's mass) and not tied to
  `gravityFactor`, whose own IV runtime default actually resolves to full
  gravity when a pack leaves it unset. A blimp with no configured
  `ballastVolume` gets ordinary gravity, matching IV. An optional, independent,
  bounded angular-rate damping torque (`fixedWingAngularDampingCoefficient` -
  MINECRAFT-542) can additionally be configured on top of the control torques
  above - a dissipative drag opposing the body's own existing roll/pitch/yaw
  rate (never the pilot's aileron/elevator/rudder input), off by default,
  reusing the same inertia-aware, no-reversal model `rotorAngularDampingCoefficient`
  (MINECRAFT-537) uses but as a wholly separate, never-shared field. Fixed-wing
  only - a blimp (no wing) is completely unaffected by this field regardless of
  how it is configured. See
  [`FlightForces`](src/main/java/io/github/brooswitminecraft/div/FlightForces.java)
  for the exact model and its stated simplifications (no post-stall/spin
  behavior, no weather, no pitch stability beyond elevator input) and
  [`AircraftThrust`](src/main/java/io/github/brooswitminecraft/div/AircraftThrust.java)
  for the thrust. No wheel or track device is required for this category to be
  eligible.
- **Landing gear** (every fixed-wing aircraft, blimp and rotorcraft): installed
  wheels, treads and skids carry the aircraft through the same suspension, tire
  grip and brakes a ground vehicle has, whether or not its engines run. They
  never drive it. Gear that is folded up counts where it is then, so the
  aircraft comes down on its belly. A steered wheel at the tail turns against the rudder, so the
  aircraft still turns the way the pilot asks. Floats stay with the water
  model. The collision box is raised just clear of the gear
  ([`LandingGear`](src/main/java/io/github/brooswitminecraft/div/LandingGear.java)),
  because an airframe that rises toward its tail would otherwise rest on the
  box and not on its wheels.
  Where the middle of that box, which is where the physics engine puts the
  weight, isn't over the gear, as on a helicopter with a long tail boom, the far
  end of the box is drawn in until it is. That end stays solid as a second, very
  light box held to the first, as wide, low and high as the hull is there.
- **Rotorcraft** (any vehicle with an installed `isRotor` propeller, e.g. a
  helicopter - checked directly against the installed part, independent of
  the `motorized.isAircraft`/`isBlimp` flag, so a rotor-carrying vehicle with
  neither flag set is still eligible as a rotorcraft rather than being
  deactivated or stuck on the ground solver): a server-owned Sable rigid body
  using a separate rotor force model instead of the fixed-wing model above,
  which has no wing for a rotorcraft to generate lift from - collective-pitch
  vertical thrust from what its own rotors lift with at their size, speed and
  blade pitch, by IV's own formula (a vehicle whose own config entry sets
  `driveForce` keeps that force times the collective instead), cyclic tilt
  from elevator/aileron input that steers that thrust vector forward/sideways for the hover-to-forward-flight
  transition and separately drives attitude (roll/pitch) torque, and
  rudder-driven yaw/anti-torque authority. Unlike a fixed-wing control
  surface, this attitude and yaw authority scales with available thrust, not
  airspeed, so a helicopter keeps full control hovering at zero airspeed.
  The cyclic tilt clamp and cyclic/yaw torque authority are optionally
  configurable per vehicle (`cyclicLimitDegrees`, `cyclicAuthorityScale`,
  `yawAuthorityScale` - MINECRAFT-522); unconfigured, they default to the
  model's original 20-degree clamp and 1.0 (unit) scaling - see
  [Configuration](#configuration) below. An optional, independent, bounded
  angular-rate damping torque (`rotorAngularDampingCoefficient` -
  MINECRAFT-537) can additionally be configured on top of this - a
  dissipative drag opposing the body's own existing roll/pitch/yaw rate
  (never the pilot's cyclic/yaw input), off by default. A separate
  optional, bounded translational (linear) air drag force
  (`rotorAirDragCoefficient` - MINECRAFT-543) opposes the body's own
  existing linear velocity instead, also off by default. See
  [`RotorForces`](src/main/java/io/github/brooswitminecraft/div/RotorForces.java)
  for the exact model and its stated simplifications (no translational-lift
  efficiency gain in forward flight, no retreating-blade stall, no
  autorotation/engine-out descent, no ground effect, and every installed
  rotor propeller treated as one lumped main lift rotor rather than modeling
  an individual tail rotor's own thrust/mount orientation). No wheel or track
  device is required for this category to be eligible, and an installed
  rotor always takes priority over wheels/tracks for dispatch (a wheeled
  rotor-equipped vehicle still gets rotor physics, not the ground solver).
- **Boats and other float-only hulls** (at least one installed ground device
  with `canFloat`, and no wheel or track, and no installed rotor propeller).
  Each installed float device gets its own Archimedes buoyant force and
  quadratic water drag, sampled at that device's own position against the
  local Minecraft water surface; a hull resting unevenly in the water is
  righted by that per-device force distribution rather than a separate
  stability calculation. An optional, configurable rotational water-drag
  coefficient (`angularWaterDrag`, MINECRAFT-518) additionally damps the
  hull's own roll/pitch/yaw directly - a dedicated stability knob on top
  of (never a replacement for) that per-float righting torque, applied as
  a direct, implicit (unconditionally stable - never overshoots or
  reverses the hull's spin, regardless of the configured value) velocity
  retention rather than a force, defaulting to 0 (no change from prior
  behavior) unless configured. An optional, configurable set of bounded
  body-local directional multipliers (`longitudinalWaterDragMultiplier`/
  `lateralWaterDragMultiplier`/`verticalWaterDragMultiplier`, MINECRAFT-535)
  additionally lets the SAME per-float quadratic drag above resist motion
  along the hull's own forward/sideways/vertical axes by different amounts
  (e.g. a knife-edged hull that slices forward easily but resists sideways
  drift) - each defaults to 1.0, a pure no-op reproducing the exact prior
  isotropic drag force, unless configured. Installed non-rotor `PartPropeller`s add forward/
  reverse thrust, steered by the rudder input, allocated per actual
  engine-to-propeller linkage rather than one vehicle-wide signal applied to
  every installed propeller. IV exposes neither that linkage nor a
  propeller's live RPM through its public API, so this bridge reads them the
  same way it already reads `EntityVehicleF_Physics`'s own protected
  `getRecursiveTowingThrust()` for towing (see
  [`PartEngineAccessor`](src/main/java/io/github/brooswitminecraft/div/mixin/PartEngineAccessor.java)/
  [`PartPropellerAccessor`](src/main/java/io/github/brooswitminecraft/div/mixin/PartPropellerAccessor.java),
  version-pinned `@Accessor` Mixins, not an edit to IV's own source). Thrust
  direction comes from the propeller's own public `desiredLinearVelocity`
  (driven by `currentPitch` - a fixed sign for a static-pitch propeller, or
  one swung between forward and reverse by `vehicle.reverseThrustVar` for a
  dynamic-pitch one), never from engine transmission gear state: a propeller
  has no gearbox of its own, so an engine sitting in neutral still drives a
  turning, correctly-pitched propeller, and a dynamic-pitch propeller
  reversed via `reverseThrustVar` thrusts backward even while the
  transmission itself stays in a forward gear (see
  [`Buoyancy.signedPropellerDrive`](src/main/java/io/github/brooswitminecraft/div/Buoyancy.java)).
  A propeller thrusts only while it is underwater, not destroyed/removed
  (`isActiveVar`), not a spare, actually turning (`currentRPM` away from
  zero), and linked to a currently-running engine - an unpowered,
  disconnected, or spare propeller produces no thrust regardless of
  throttle, submersion, or any other engine's signal. The shared per-car
  `propellerForce` budget is split only across the non-rotor propellers
  actually operational this tick (linked, active, turning) - a vehicle with
  one powered propeller and one unpowered one gives the powered propeller
  the full configured thrust, not half of it just because a second,
  unpowered propeller also happens to be installed.
- **Amphibious and float-equipped flight/rotor vehicles** (a drivable wheel/
  track device, a fixed-wing/blimp flag, or a rotor propeller, AND at least
  one `canFloat` device on the same chassis - an amphibious car, a seaplane,
  or a floatplane helicopter). These get *both* domains' forces in the same
  tick, not one at the expense of the other: the ground/flight/rotor forces
  above, plus the same per-float buoyancy/water-drag/underwater-propeller-
  thrust forces applied to their float devices (a rotor propeller's own
  thrust is never double-counted here, since it is excluded from this
  underwater-propeller-thrust pass - see
  [`BuoyantForces`](src/main/java/io/github/brooswitminecraft/div/BuoyantForces.java)).
  There is no separate "amphibious" classification - this is the same ground/
  flight/rotor domain from the bullets above, with buoyancy layered on top
  whenever a float device is present on the chassis.

Known, deliberate exclusions - not silently skipped, each tracked as a
follow-up task rather than faked with an unrelated force model:

- A vehicle whose JSON definition is missing or has a chassis with no finite
  collision volume is left on IV's native physics rather than crashing its
  tick; this is logged once per definition, not per vehicle instance.

## Trailer/hitch coupling

A vehicle actively hitched behind another (a trailer) is eligible for its
own Sable body on the same terms as any other vehicle **in its own
category** - ground, flight, rotorcraft, or (MINECRAFT-545) a float-only
hull - jointed to its towing vehicle's body by a Sable
`GenericConstraintConfiguration` hitch (see `HitchJoint` for the
anchor-position/locked-axis math, `HitchRegistry` for the testable joint-
lifecycle bookkeeping - create/replace/release, by key - and
`PhysicsBridge.createHitch`/`reconcileHitch` for how those two are wired to
a live entity/Sable body), rather than IV's native hitch position-snap. The
joint math itself is domain-agnostic - it only connects two already-
classified bodies by their own `JSONConnection.pos` anchors, through the
`HitchAnchor` interface (`level`/`box`/`center`) both `PhysicsBridge.Body`
(ground/flight/rotor) and `BuoyantBody` (float-only) implement - so a towed
aircraft/blimp, rotorcraft, **or float-only hull** is jointed exactly the
same way a towed ground vehicle is, towing or being towed by any other
category in turn (the `activelyTowed` exclusion `Classification.floatEligible`
previously enforced for a float-only hull is gone, now that `BuoyantBody`
has the anchor API this joint needs). The joint anchors each body at its own
`JSONConnection.pos` (the hitch/hookup points IV's own connection group
already defines), always locks the three linear axes (the two anchor points
stay coincident - a hitch is not a sliding coupling), and locks rotation
according to the connection's own flags: a `mounted` connection (e.g. a
flatbed) is fully rigid, a `restricted` one allows only pitch (its own
documented contract), and an ordinary connection leaves all rotation free -
a real ball/pintle hitch, with the towed vehicle's own suspension/
aerodynamics (the same ground/flight solver every other vehicle in that
category uses) keeping it stable rather than the joint.

A towing vehicle's own replicated towing-thrust compensation impulse
(`TowingForces`, its own math unchanged) is still applied on top of this,
so towing is still not lighter than it should be on that axis - but what
gets summed into it changed: `PhysicsBridge.unjointedTowingThrust`
replicates IV's own `getRecursiveTowingThrust` recursion (and its
`mounted`-connection skip) only for a towed vehicle that does **not**
already have its own active hitch joint. A jointed trailer's own engine
thrust is applied directly to its own Sable body by its own step and
already reaches the towing vehicle mechanically through the joint Sable
itself solves; compensating for it again at the towing vehicle would propel
a powered trailer twice (`PhysicsBridge.compensableConnection` is the exact,
unit-tested per-connection decision).

**Ordering dependency, not a classification exclusion:** a towed vehicle
only gets its own body once its towing vehicle already has one active - the
joint has to connect to a live body, not to IV's raw position. This is
normally a same-tick (at most one-tick) wait, not a permanent exclusion;
until it resolves, the towed vehicle stays on IV's native hitch code exactly
as before, so there is never a window with both a snap and a Sable body
moving it (`VehicleForcesMixin` only cancels IV's native forces once
`PhysicsBridge.active()` actually returns true for that entity). Detaching a
towed vehicle (or its towing vehicle losing its own body - opt-out, despawn,
chunk unload) releases the joint without leaking it or touching a body Sable
has already destroyed; the towed vehicle itself keeps its own body and
simply becomes an unjointed, free vehicle in its own category, the same as
any other.

## Wheel/joystick input (G29 and similar)

Steering-wheel/pedal/shifter support (ticket MINECRAFT-504) is **entirely
native to Immersive Vehicles** - this project adds no input-handling code,
keybind GUI, or parallel binding system. Verified by decompiling the exact
pinned installed artifact (`curse.maven:minecraft-transport-simulator-286703:7926606`,
IV 24.0.0), not just upstream source (which can be ahead of what is actually
pinned/installed):

> **Current installed state (ticket comment 53549): capability confirmed,
> binding/calibration still pending.** The running profile's
> `controlsettings.json` has no joystick assignments and `useShifter=false` -
> native support existing in the mod is a different fact from a G29 actually
> being bound on this install. Treat the steps below as what to configure,
> not as something already done.

- **Bind it in IV's own controls GUI/`controlsettings.json`**, the same way
  as any other joystick: per-axis min/max travel, inversion, and a global
  deadzone for `CAR_TURN` (steering), `CAR_GAS` and `CAR_BRAKE` (separate
  analog pedals - a combined pedal works too, just bind both to the same
  axis), and digital shift buttons `CAR_SHIFT_1`-`CAR_SHIFT_R` (H-pattern,
  gated by IV's own `useShifter` setting) or `CAR_SHIFT_U`/`CAR_SHIFT_D`
  (sequential up/down - this is what wheel **paddles** should be bound to:
  each is independently joystick-button-bindable and edge-triggered, exactly
  the "paddle shifts one gear per press" behavior, not the old
  `dynamic-vehicles` prototype's different test-time paddle actions, which
  this project does not reuse).
- **Keyboard/gamepad coexistence and reconnect are both automatic**: every
  bound control falls back to keyboard when no matching joystick is present
  and re-engages the joystick the instant `isJoystickPresent` sees it again
  (polled fresh every tick - there is no persisted "was connected" state that
  can go stale across a disconnect).
- **The one real gap** (not an IV limitation - a loss internal to this
  project): `PhysicsBridge.stepGround` used to collapse the brake pedal to a
  boolean (`v.brakeVar.isActive`) before applying `brakeForce`, discarding
  the real 0-1 analog pedal strength IV's own `brakeVar.currentValue` already
  carries from the wheel's brake axis. Fixed: the full analog magnitude now
  scales the brake force cap proportionally (full press and no press are
  byte-identical to the old boolean behavior; partial presses now stop
  proportionally less than a full press instead of clamping to on/off).
  Parking brake has no pedal-strength axis of its own and forces full (1.0)
  magnitude, same as before.

**Device-tested vs. automated verification**: the native IV binding/
deadzone/inversion/reconnect/sequential-shift behavior above is standard,
widely-used IV functionality and is not re-tested by this project (nothing
in this repository's code could regress it); the analog brake-magnitude fix
has automated unit coverage (`MultiContactFrictionSolverBrakingTest`) proving
proportional behavior and exact parity with the old boolean at both
boundaries. Actually driving with a physical G29 - confirming the paddle
bindings feel right and the wheel reconnects cleanly in practice - is
John's own device-level verification; this project has no CI hardware to
exercise a real wheel.

### Comprehensive G29 + shifter control map (all-native, no DIV code)

Requested scope (ticket comment 53557): map as many of IV's existing car
controls to the wheel's inputs as practical, with a separate H-pattern
shifter and (eventually) a handbrake. Everything below is IV's own control,
bound through its controls GUI/`controlsettings.json` exactly like the pedals
above - there is nothing here for this project to build or ship. Zippy's own
installed profile currently shows **no G29/shifter/handbrake device present**
(ticket comment 53557's device inventory: historical G29/PS4/PS3 compat IDs
all `Present=false`, 83 joystick control entries all unassigned,
`buttonIndex=0` placeholders are not real bindings) - the table below is what
to bind once the wheel is actually connected and its real axis/button indices
are read from IV's controls GUI; **do not guess indices from the historical
IDs**, and do not treat this table as "already configured."

| Car control | IV control(s) | Suggested G29 input |
|---|---|---|
| Steering | `CAR_TURN` | Wheel rotation axis |
| Throttle | `CAR_GAS` | Gas pedal axis |
| Brake (analog, this ticket's fix) | `CAR_BRAKE` | Brake pedal axis |
| Clutch | *(no native IV control)* | not mapped - IV has no clutch input to bind it to |
| Gear up/down (**paddles - required**) | `CAR_SHIFT_U` / `CAR_SHIFT_D` (native, `useShifter=false`) | Left/right paddle buttons |
| Gear select (H-pattern, works alongside paddles) | `CAR_SHIFT_1`-`CAR_SHIFT_9`/`CAR_SHIFT_R` (read directly by this project's `WheelAuxInput` - see below) | Shifter's own per-gear switches |
| Parking brake (digital toggle) | `CAR_PARK` | A spare wheel/shifter button |
| Horn | `CAR_HORN` | A spare wheel button |
| Headlights | `CAR_LIGHTS` | A spare wheel button |
| Turn signals | `CAR_TURNSIGNAL_L` / `CAR_TURNSIGNAL_R` | Wheel's turn-signal stalk/buttons, if present |
| Dashboard/instrument panel | `CAR_PANEL` | A spare wheel button |
| Radio | `CAR_RADIO` | A spare wheel button |
| Camera look / change view / zoom | `CAR_LOOK_*`, `CAR_CHANGEVIEW`, `CAR_ZOOM_I`/`CAR_ZOOM_O` | Wheel's view hat/buttons, if present |
| Joystick input inhibit (disable joystick control temporarily) | `CAR_JS_INHIBIT` | A spare button, optional |

Deliberately **not** mapped: `CAR_GUN_FIRE`/`CAR_GUN_SWITCH` (weapon controls -
"do not map weapons/custom actions blindly" per the ticket; a driving wheel
has no sensible weapon-trigger affordance and nothing in this ticket's scope
calls for one).

### Hybrid H-pattern + paddle shifting, and an analog handbrake (DIV additions)

Two things native IV genuinely cannot do on its own (ticket comment 53577,
John explicit: "they should work together", not merely pick one mode).
Both are small, targeted server+client additions - not a parallel full
control stack - configured via a new `wheel` section in this mod's own
CLIENT config.

- **H-pattern direct-select and paddle sequential-shift simultaneously.**
  IV's own `useShifter` setting is a single exclusive toggle (reading
  `ControlSystem.controlGroundVehicle` directly: `useShifter=true` runs only
  the H-pattern `CAR_SHIFT_1`-`R` branch, `useShifter=false` runs only the
  paddle/sequential `CAR_SHIFT_U`/`CAR_SHIFT_D` branch - never both). Fixed
  with `useShifter=false` (so native's own paddle handling keeps working,
  completely unmodified) plus `HPatternShifter`/`WheelAuxInput`/
  `PhysicsBridge.advanceWheelAuxInputs`: this project reads the H-pattern's
  own `CAR_SHIFT_1`-`R` bindings *directly* (client-side), independent of
  `useShifter`, and drives `PartEngine`'s public `shiftUp()`/`shiftDown()`/
  `shiftNeutral()` itself, server-side, one step per server tick for as
  long as a climb toward the received target is outstanding - not only
  inside the packet handler, since a client only sends a NEW packet when
  the target actually changes, and a multi-gear climb needs several ticks
  against that same stored target (an earlier version of this stalled after
  one gear for exactly that reason). Native's own `shiftSelectionVar`
  (which only `useShifter=true` touches) is never written to, so there is
  nothing left to fight over.
  - Climbs in **both directions** (up and down) toward a forward gear, and
    toward the single reverse slot via neutral, matching `PartEngine.
    shiftUp()`/`shiftDown()`'s own signed-integer gear stepping exactly - no
    separate direction logic.
  - A held H-pattern slot never re-asserts itself once reached, so an
    independent paddle shift that moves `currentGear` away from it is never
    silently reverted back (`HPatternShifter.Tracker` latches "already
    reached" per target value, only resuming a climb when the shifter moves
    to a genuinely different slot) - this is also what keeps native's own
    `simpleThrottle` auto-reverse from fighting a held slot. See
    `HPatternShifterTest` for both scenarios directly.
  - A paddle (or any other external cause) acting **mid-climb**, before the
    H-pattern target is reached, cancels the outstanding climb outright
    instead of being fought (ticket comment 53617): `Tracker.nextAction`
    tracks the gear it expects after its own last issued action
    (`expectedGear`); if the observed gear differs from that expectation and
    the target has not been reached yet, the climb is treated as superseded
    and goes silent on that target until the shifter moves to a genuinely
    new slot. A safety-refused shift (`PartEngine.shiftUp()`/`shiftDown()`
    declining without changing the gear) is distinguished from this via
    `Tracker.recordOutcome(false)` - a refusal retries next tick, it is
    never mistaken for an external intervention.
  - `currentHPatternTarget` distinguishes "no H-pattern device configured
    or present at all" (→ disabled, no action) from "configured, present,
    and genuinely reading released" (→ neutral) - the first case matters
    because `hybridShiftEnabled` defaults on, and a keyboard-only player
    (the common case) must never have their vehicle forced into neutral on
    mount just because no shift button happens to be pressed. The device
    sample is validated for consistency across every CONFIGURED H-pattern
    channel specifically, not merely "any channel active" - if even one
    configured button's device is absent, the whole sample is treated as
    disabled rather than partially trusted. Each configured channel's bound
    index is also checked against `getJoystickComponentCount` AND
    `isJoystickComponentAxis` before ever reading it (the same discipline
    the handbrake axis guard already applied - an out-of-range index, or
    one that is actually an axis rather than a button on the device, makes
    the sample untrustworthy exactly like an absent device does). A sample
    where more than one configured slot reads pressed simultaneously is
    genuinely ambiguous (a device glitch, or a shifter resting between two
    detents) and is rejected outright (disabled) rather than silently
    resolved by picking the lowest index.
  - Server-side authorization/validation (ticket comment 53603): only the
    vehicle's own controlling (driver) seat occupant's packets are accepted
    (`PhysicsBridge.isControllingRider`) - a passenger is rejected outright.
    An out-of-range/invalid target, or a non-finite handbrake magnitude, is
    rejected rather than stored.
  - **Real ownership tracking, not a best-effort dismount packet** (ticket
    comment 53617: a "clear on dismount" packet cannot work, because the
    controller-seat check already fails by the time such a packet could be
    sent). `PhysicsBridge.recordWheelAuxOwner` records the authorized
    player per vehicle; every server tick,
    `advanceWheelAuxInputs` first sweeps every tracked vehicle for
    ownership loss (the recorded owner no longer the controlling rider -
    dismount, seat change, disconnect) and clears its H-pattern/handbrake
    state and tracker outright, BEFORE applying any climb step - so a
    revoked owner can never sneak in one more tick of input. A fresh
    owner's request for the same slot the previous owner held genuinely
    re-climbs to it (never silently treated as "already there" from stale
    tracker state) - including an IMMEDIATE handoff with no intervening
    sweep tick at all: `recordWheelAuxOwner` itself clears the vehicle's
    complete wheel-aux state whenever the recorded owner actually CHANGES,
    before recording the new one, so a new controller's packet arriving
    before the next ownership-loss sweep ever runs cannot silently inherit
    the previous owner's still-latched tracker (a repeat packet from the
    SAME still-current owner is a no-op here, so an in-progress climb is
    never reset merely by that owner sending another packet).
  - **A real per-tick client heartbeat, not only changed-value sends**
    (ticket comment 53617: the server-side staleness timeout was
    independently discovered releasing a continuously-held handbrake after
    5s, because the client only ever sent on change). `WheelAuxInput` now
    resends on every change AND unconditionally every `HEARTBEAT_TICKS`
    (20) ticks even with nothing changed, so a held handbrake or H-pattern
    slot never goes stale merely from being held steady.
  - Any engine/vehicle whose last update is older than the bounded timeout
    (100 ticks / 5s) is still released automatically
    (`PhysicsBridge.advanceWheelAuxInputs`'s own staleness sweep) as a
    backstop - disconnect and genuine client stop are still covered by it -
    but with the heartbeat above, an actively-held control no longer trips
    it by itself.
- **An analog handbrake.** IV has no analog handbrake control at all -
  `CAR_PARK` is the only parking/handbrake-adjacent control, and it is a
  plain digital toggle. This project adds one, as its own SEPARATELY
  selectable device: `wheel.handbrakeJoystickName` (empty = reuse whatever
  device is already configured for `CAR_TURN`; set it to bind a future
  dedicated standalone handbrake device instead) and `wheel.handbrakeAxis`,
  with its own `handbrakeAxisMin`/`Max`/`Invert`/`Deadzone` - genuinely
  independent calibration from the service brake pedal and from `CAR_PARK`.
  The configured axis index is validated against the resolved device's own
  actual axis count before every read, not just checked for `>=0` - an
  out-of-range index can otherwise return 0 from the underlying API, which
  this project's own min/max mapping would silently normalize to a HALF
  pull rather than "no reading."
  - **Rear/handbrake-capable-wheel semantics, not just another service
    brake** (`MultiContactFrictionSolver.FrictionContact.brakeMagnitude` is
    now PER-WHEEL): a non-steering ("rear") wheel's own brake magnitude is
    `max(serviceBrake, handbrake)`; a steering ("front") wheel's is the
    service brake alone, same as before this addition. Parking brake still
    forces every wheel's own magnitude to 1.0, unchanged. Missing/disabled/
    disconnected always resolves to exactly 0.0, never a stale value.

`HPatternShifterTest`/`WheelAxisCalibrationTest`/`WheelAuxStalenessTest`
cover the pure logic above directly, including mid-climb external-change
cancellation and safety-refusal retry. `MultiContactFrictionSolverBrakingTest.
differentPerContactBrakeMagnitudesProduceDistinctBrakingForcesForFrontVsRearWheel`
is the regression for the per-wheel braking change itself: two contacts in the
SAME solve call with different `brakeMagnitude` values (mirroring a
non-steering/handbrake-composed wheel next to a steering/service-brake-only
wheel) must produce distinct braking forces - a regression back to a single
shared magnitude parameter would make them equal.

Everything above that genuinely requires a live IV `EntityVehicleF_Physics`/
`PartEngine`/`PartSeat` (not constructible from a plain unit test - the same
pre-existing boundary VERIFICATION.md documents elsewhere in this project) is
instead covered by `WheelAuxProbe` (ticket comment 53617's own ask: "prove
this against the real production entry points, not a reimplementation
loop") - an opt-in, bounded, CI/isolated-host-only runtime probe following
this project's established pattern (`AnchorFrameProbe`, `BrakeSweepProbe`,
`GroundSurfaceTagProbe`, etc.), gated by `-Ddiv.experimentalWheelAuxProbe=true`
(wired in `build.gradle` via `DIV_WHEEL_AUX_PROBE=true gradle runServer`) and
a strict no-op otherwise. It spawns a real chassis/engine/controller-seat,
then drives `PhysicsBridge.setHPatternTarget`/`setHandbrakeMagnitude`/
`recordWheelAuxOwner`/`advanceWheelAuxInputs` directly against them and
asserts against the real `PartEngine.currentGearVar` and (via
`PhysicsBridge.currentHandbrakeMagnitudeForTesting`, exposed purely for this
kind of direct observation) the real handbrake state:

1. a single recorded H-pattern target - set exactly ONCE, never re-sent -
   climbs multiple gears across multiple real server ticks (the exact
   stall this project's earlier, now-removed
   `HPatternShifterBidirectionalProductionGapTest` claimed to cover by
   looping `Tracker` directly instead - John's review correctly flagged
   that as not actually exercising production code, AND correctly flagged
   an earlier version of this probe's own step 1 for re-sending the target
   every tick, which cannot distinguish "climbs from one input" from
   "climbs because told to every tick"; this probe is the real
   replacement, recording once and relying purely on the actual per-tick
   hook for every subsequent tick)
2. dismounting the controlling seat revokes ownership before a newly
   recorded target can apply
3. a fresh owner remounting the same seat and requesting the same slot
   genuinely re-climbs to it
4. an IMMEDIATE A->B controller handoff, with NO intervening ownership-
   loss sweep tick at all, and B requesting the SAME slot A had already
   achieved, genuinely re-climbs to it rather than silently inheriting A's
   stale "already achieved" tracker latch (review: `recordWheelAuxOwner`'s
   own `put()` could otherwise let B's packet overwrite A's UUID before
   the next sweep ever ran, leaving A's tracker/target to apply to B)
5. a handbrake that is repeatedly RESENT (simulating `WheelAuxInput`'s own
   periodic heartbeat) stays fully applied well past the 100-tick
   staleness timeout, observed directly rather than inferred from an
   unrelated gear change
6. the SAME handbrake, once resends genuinely stop (true silence, not
   merely an unrelated change), actually expires back to 0.0 at that same
   timeout - the genuine staleness-release path, not the achieved-latch
   side effect an earlier version of this probe's step 4 actually measured

Verified locally via `gradle runServer` against a real headless dedicated
server: `[DIV wheelAuxProbe] COMPLETE pass=6 fail=0`. CI cannot currently
run this (the hosted runner's own established billing/spend-capacity
restriction - see ticket comment 53620 - blocks every job from starting,
not a code failure), so this local run plus `gradle clean build`/`gradle
test` passing is the evidence offered in place of it. No hardware G29 is
connected to Zippy right now (ticket comment 53557's device inventory), so
feel/calibration against a real wheel remains John's own verification once
hardware exists - but the correctness fixes above (authorization,
ownership revocation, heartbeat, staleness, bidirectional climb, mid-climb
cancellation, per-wheel braking) are software-correctness concerns this
project is responsible for testing as directly as this environment allows,
not something to defer to his playtesting.

## Configuration

JSON is now **optional per-car tuning**, never an activation prerequisite. A
car with no entry at all still gets physics if its category is eligible. On
first start the mod writes `config/dynamic-immersive-vehicles.json` with an
example entry; the key is the IV definition's `packID:systemName`. The one
activation-relevant field is `enabled`, and it is an opt-**out** only: omit it
(or the whole entry) to use the default behavior above, or set it to `false`
to exclude one specific car even if its category would otherwise qualify.
Setting it to `true` is accepted for backwards compatibility with earlier
opt-in configs but changes nothing beyond what omitting it already does.
Clients and the server must use identical configuration and must restart
after changes.

```json
{
  "vehicles": {
    "examplepack:ordinary_car": {
      "massKg": 1450.0,
      "suspensionTravel": 0.3,
      "friction": 1.0,
      "driveForce": 8000.0,
      "brakeForce": 12000.0,
      "maxSteerDegrees": 30.0
    },
    "examplepack:known_bad_car": {
      "enabled": false
    },
    "examplepack:helicopter": {
      "cyclicLimitDegrees": 15.0,
      "cyclicAuthorityScale": 1.3,
      "yawAuthorityScale": 0.8,
      "rotorAngularDampingCoefficient": 2.5,
      "rotorAirDragCoefficient": 0.6
    },
    "examplepack:ordinary_boat": {
      "massKg": 900.0,
      "hullFillFactor": 0.5,
      "waterDrag": 400.0,
      "propellerForce": 6000.0,
      "angularWaterDrag": 0.0,
      "maxSteerDegrees": 30.0,
      "marineSteerDegrees": 20.0
    },
    "examplepack:ordinary_plane": {
      "driveForce": 9000.0,
      "stallAngleDegrees": 15.0,
      "liftSlope": 6.283185307179586,
      "controlSurfaceSlope": 6.283185307179586,
      "aileronAuthorityScale": 1.2,
      "elevatorAuthorityScale": 1.0,
      "rudderAuthorityScale": 0.8
    }
  }
}
```

`driveForce` and `brakeForce` (newtons over all wheels, defaults `8000` and
`12000`) are used exactly as written when you set them, directly or through a
template. When you leave one out, its default is lowered for a ground vehicle
that it would tip over: at most 65% of the force that lifts the front or rear
wheels, worked out from the vehicle's weight, wheelbase and height
([`TipSafeForce`](src/main/java/io/github/brooswitminecraft/div/TipSafeForce.java)).
A 450 kg quad gets about 2500 N of each. The side grip of a wheel that is
turned far counts too, because part of it then pushes along the vehicle: with
drive and brakes together it stays under 80% of that force, less once the
quad already leans over the wheels it is pushed onto. There is no minimum, so a very short
or tall vehicle can end up with little push of its own; set the two values if
you want more than it can take without tipping. (`gearRatioAware`, off by
default, still scales the drive force per gear afterwards.) An ordinary car, truck or bus is far
under its limit and keeps at least the full defaults on the flat, and so do trailers, vehicles
whose wheels are all on one axle, and a plane's or helicopter's thrust.

Above about 2.7 tonnes the brake default grows with the vehicle's own weight, to
40% of it: 12000 N stop a car well, but not a truck. A trailer has its own
brakes, by its own weight
([`HeavyBrakes`](src/main/java/io/github/brooswitminecraft/div/HeavyBrakes.java)).

On a slope a heavy vehicle gets more than the defaults, because 8000 N holds
only about 3 tonnes on a 1-in-4 ramp: its own weight's pull (and that of a
trailer it tows) is added while it drives uphill, up to 35% of the weight on a
slope of 1 in 4 and up to 56% on one of 1 in 2, and
its brakes stay half again ahead of the slope. The slope is measured between the
points where the wheels touch the ground, so a truck that lifts its nose under
power on a flat road still gets exactly the defaults
([`HillForce`](src/main/java/io/github/brooswitminecraft/div/HillForce.java)).
At part throttle the pedal first takes up what the slope pulls, all of it from half
throttle on, and shares out the rest evenly, so a vehicle climbs without its foot on
the floor. Full throttle gives no more for it.
Nothing changes on the flat, or at full throttle for a vehicle under about 2 tonnes on
a slope of up to 1 in 4. A force you
set yourself is still used exactly as written.

Springs push a vehicle straight out of the road it stands on, not along its own body.
Each wheel goes by the ground right under it, half a block ahead and behind: where a
ramp starts, the rear wheels still stand on the flat and aren't pushed back.
A truck may stand a few degrees nose-up on a flat road, and with the push along the
body it rolled backwards. The same goes for a hitched trailer on one axle: its hitch
holds the nose up, and its wheels still stand on the road. Sideways the push still
follows the body, because bikes turn on their lean, and a vehicle whose wheels can't
tell the slope (in the air, on one axle with nothing towing it) keeps the push along
its body.

`marineSteerDegrees` (optional, 0-60 degrees) is an independent steering
limit for water-propeller thrust direction (float-only hulls, and the water
side of an amphibious vehicle) - a separate bound from `maxSteerDegrees`,
which continues to govern ground wheel steering only. Leaving it unset
inherits whichever `maxSteerDegrees` this same vehicle resolves to, so an
unconfigured vehicle's propeller steering is byte-identical to before this
option existed; setting it lets a vehicle's water handling (e.g. a tighter
or wider rudder-propeller swing) diverge from its wheel steering angle
without touching `maxSteerDegrees` at all. No part-level consumer - rejected
on a `parts` entry, same as `maxSteerDegrees` itself.

`brakeBiasFront` (optional, 0.0-1.0) splits `brakeForce`'s total budget
between the front and rear axle, instead of evenly across every wheel. Axle
grouping is purely geometric (each wheel's own forward/back position),
never "steering wheel == front" - so a rear-steering vehicle still gets a
correct front/rear split. `0.0` sends the whole budget to the rear axle,
`1.0` sends it all to the front axle, `0.5` is the neutral even axle split.
Leaving it unset is a strict no-op: brakeForce is still split evenly across
every wheel exactly as before this option existed. A layout with no
geometrically-distinguishable rear axle (a single wheel, or every wheel at
the same front/back position) ignores whatever bias is configured and
falls back to the even split, rather than fabricate an axle that isn't
there. The parking brake and the separate analog handbrake are both
unaffected by this bias - it only redistributes the adjustable service-
brake pedal's own budget.

`driveBiasFront` (optional, 0.0-1.0) splits `driveForce`'s total budget
between the front and rear axle, instead of evenly across every wheel -
same geometric front/rear axle grouping, same conservation, and the same
unset/degenerate-layout fallback to the even split as `brakeBiasFront`
above (see that field's own paragraph for the full reasoning, and
[`DriveBiasDistribution`](src/main/java/io/github/brooswitminecraft/div/DriveBiasDistribution.java)
for the implementation). `0.0` sends the whole drive budget to the rear
axle, `1.0` sends it all to the front axle, `0.5` is the neutral even axle
split. Leaving it unset is a strict no-op: driveForce is still split evenly
across every wheel exactly as before this option existed. This is a
geometric budget split only - not a differential, not traction control,
and not a gear-ratio simulation.

`axleDriveForceSharing` (optional, boolean, default `false`/unset) opts a
vehicle into contact-aware redistribution of a wheel's own drive-force
share to its grounded same-axle wheel(s) whenever that wheel has no ground
contact this tick - the budget `driveBiasFront` (or the plain even split,
if unset) already assigned that axle stays exactly the same total; this
only changes how it's split among that axle's currently-grounded wheels,
weighted by their own real measured contact load (never by wheel angular
velocity/slip). It never moves budget between the front and rear axle
groups. Leaving it unset is a strict no-op: an airborne wheel's share is
simply unused, exactly as before this option existed. See
[`AxleDriveForceSharing`](src/main/java/io/github/brooswitminecraft/div/AxleDriveForceSharing.java)
for the implementation; this is not a limited-slip differential, wheel-spin
simulation, or traction control.

`suspensionDampingRatio` (optional, dimensionless, strictly positive and
capped at `2.0`) is the per-wheel critical-damping-ratio multiplier
`suspensionSpringForShare`'s own paired damping formula applies - previously
a hardcoded `0.7` shared by every vehicle, now a per-vehicle setting. `1.0`
is critical damping (settles to ride height as fast as possible without
oscillating); below `1.0` is progressively underdamped (bounces/oscillates
more before settling); above `1.0` is progressively overdamped (settles
without oscillating, but more sluggishly). Leaving it unset reproduces the
exact prior `0.7` behavior byte-identically. It is explicitly shared with
the opt-in experimental effective-mass damping candidate
(`-Ddiv.experimentalEffectiveMassDamping`, see
[`PhysicsBridge.effectiveMassDamper`](src/main/java/io/github/brooswitminecraft/div/PhysicsBridge.java)'s
own doc) - when that unrelated candidate is enabled, it still uses this
same configured ratio rather than a second hardcoded `0.7`, so a configured
value never silently disappears depending on whether that candidate happens
to be active. See [Suspension damping ratio](#suspension-damping-ratio-minecraft-523)
below for the full math and a worked example.

`suspensionSpringMultiplier` (optional, dimensionless, strictly above `0.5`
and flat-capped at `4.0`) uniformly scales the calibrated per-wheel SPRING
rate itself (`suspensionSpring`/`suspensionSpringForShare`), previously
never configurable at all. `1.0` is a pure no-op, reproducing the exact
prior calibrated rate byte-identically. Unlike `suspensionDampingRatio`
above, this is NOT a settling-behavior-only knob - it moves the static
ride-height equilibrium: a value above `1.0` (stiffer) settles to LESS
compression (rides higher); below `1.0` (softer) settles to MORE
compression (rides lower). The `0.5` lower bound is not a soft
recommendation - at or below it the equilibrium compression would be at or
past `suspensionTravel` itself (fully bottomed out, with no static rest
position damping can supply), independent of whatever `suspensionTravel` is
actually configured.
See [Suspension spring stiffness](#suspension-spring-stiffness-minecraft-528)
below for the full math, the ride-height consequence, and the combined
stability guard it shares with `suspensionDampingRatio`.

`suspensionSpringMultiplierFront`/`suspensionSpringMultiplierRear` and
`suspensionDampingRatioFront`/`suspensionDampingRatioRear` (optional, same
bounds as `suspensionSpringMultiplier`/`suspensionDampingRatio` above) let
the spring multiplier and damping ratio be set independently per geometric
front/rear axle group - same axle grouping as `brakeBiasFront`/
`driveBiasFront`/`toeFrontDegrees`/`toeRearDegrees`. Leaving an axle field
unset makes that axle INHERIT the vehicle-wide `suspensionSpringMultiplier`/
`suspensionDampingRatio` value above - not a second independent default -
so a vehicle that only sets the vehicle-wide fields (or neither) behaves
exactly as before this option existed on every wheel. An ambiguous layout
(no distinguishable rear axle - a single-axle or side-by-side-only vehicle)
falls back to the vehicle-wide value on every wheel too, same as the
ambiguous-layout fallback `toeFrontDegrees`/`toeRearDegrees` already
documents. The combined travel-aware stability guard (see
[Suspension spring stiffness](#suspension-spring-stiffness-minecraft-528))
is checked per axle too - an axle-specific override that alone would
destabilize the unconfigured default on that axle is rejected even if the
vehicle-wide pair and the other axle are both safe. See
[`AxleSuspensionDistribution`](src/main/java/io/github/brooswitminecraft/div/AxleSuspensionDistribution.java)
for the implementation.

`suspensionDampingRatioCompression`/`suspensionDampingRatioRebound`
(MINECRAFT-551, optional, same `(0, 2.0]` bounds as `suspensionDampingRatio`
above) split the single damping ratio into two independently-configurable
coefficients, selected per tick by the SIGN of the actual suspension
anchor's own signed velocity (never by compression depth alone): the anchor
moving toward the ground - the suspension COMPRESSING further - uses
`suspensionDampingRatioCompression`; the anchor moving away from the ground
- REBOUNDING/extending - uses `suspensionDampingRatioRebound`. At exactly
zero velocity the damping term is zero regardless of which one would be
picked, so there is no third "at rest" case to configure. Leaving a
direction unset makes it inherit whichever per-wheel ratio was already
resolved for that wheel (its own `suspensionDampingRatioFront`/`Rear`
override if set, else the vehicle-wide `suspensionDampingRatio`) - the same
"inherit, don't re-default" shape `suspensionDampingRatioFront`/`Rear`
themselves already use - so a vehicle that never sets either field is
byte-identical to before this option existed, on every wheel, in both
directions, and setting both to the same value reproduces the exact
existing symmetric behavior at that value.
Unlike `suspensionDampingRatioFront`/`Rear`, this pair is deliberately
VEHICLE-WIDE: once set, a directional value applies to every wheel
regardless of axle (a configured compression/rebound value always wins
over an axle-specific `suspensionDampingRatioFront`/`Rear` for that
direction - the axle override still matters only as the inherited fallback
for whichever direction is left unset). A per-axle-AND-per-direction knob
(four more fields) was deliberately left out of scope for this ticket. The
same combined travel-aware stability guard checks a configured directional
value against every axle's own effective spring multiplier (front, rear,
and the vehicle-wide base), since once configured it is applied uniformly
regardless of axle. The opt-in experimental effective-mass damping
candidate (`-Ddiv.experimentalEffectiveMassDamping`) keeps its existing,
unexpanded semantics: when active it still produces exactly one
ratio-driven damper (from `suspensionDampingRatio`/axle overrides, same as
before this ticket), used identically for both directions - the
compression/rebound split only actually differentiates the damper on the
default (candidate off) path. See
[`TireForces.suspension`](src/main/java/io/github/brooswitminecraft/div/TireForces.java)'s
5-arg overload for the implementation and sign convention.

`toeFrontDegrees`/`toeRearDegrees` (optional, degrees, `-20` to `20`) set a
static toe alignment angle for the geometric front/rear axle group
respectively - same axle grouping as `brakeBiasFront`/`driveBiasFront`
above. A positive value is toe-IN (both wheels on that axle angled slightly
toward the vehicle's own centerline); negative is toe-OUT (angled away from
it). Mirrored left/right automatically, by each wheel's own lateral anchor
position, so a symmetric vehicle produces no net lateral force while
driving straight - only the intentional alignment effect (added grip/
stability from toe-in, or reduced rolling resistance/increased turn-in from
toe-out) once the vehicle is actually turning or the surface asks for it.
Leaving either field unset is a strict no-op for that axle: it keeps the
exact pre-ticket zero-offset wheel direction. A layout with no
geometrically-distinguishable rear axle (same ambiguous case
`brakeBiasFront`/`driveBiasFront` fall back on) ignores whatever toe is
configured and applies none, for the same "don't fabricate an axle
distinction that isn't there" reason. See
[`AxleToeDistribution`](src/main/java/io/github/brooswitminecraft/div/AxleToeDistribution.java)
for the implementation.

`camberFrontDegrees`/`camberRearDegrees` (MINECRAFT-507, optional, degrees,
`-10` to `10`) set a static camber angle for the geometric front/rear axle
group respectively - same axle grouping as `toeFrontDegrees`/`toeRearDegrees`
above. Unlike toe, camber is **not** mirrored left/right: a configured
axle's angle applies the exact same lateral-grip multiplier,
`cos(radians(angle))`, to both wheels on that axle. A positive or negative
value of the same magnitude produces the exact same (reduced) grip - this
class takes no position on which sign means "leaning in" vs "leaning out",
that convention is left to the operator/pack author. For example,
`camberFrontDegrees: 5.0` multiplies the front axle's own lateral grip
ratio by `cos(5deg) ≈ 0.9962` (roughly a 0.4% lateral grip reduction);
`camberFrontDegrees: 10.0` (the bound) multiplies it by `cos(10deg) ≈
0.9848` (roughly 1.5%). This composes MULTIPLICATIVELY with
`lateralGripMultiplier` (and any part-level `lateralGripMultiplier`
override) - both feed the same per-wheel lateral grip budget
`MultiContactFrictionSolver.solveFriction` already consumes, never a second
independent friction system. This is a deliberately SIMPLIFIED, STATIC
model: a fixed `cos(angle)` grip reduction for the whole tick, identical on
both sides of a given axle - it is **not** a dynamic camber-gain-under-load
model (real camber gain/loss from suspension travel, body roll, or load
transfer is not modeled at all), and it is **not** a visual change (no
wheel mesh is ever leaned to reflect this value). Leaving either field
unset is a strict no-op for that axle: it keeps the exact pre-ticket 1.0
(no grip change) multiplier. A layout with no geometrically-distinguishable
rear axle (same ambiguous case `toeFrontDegrees`/`toeRearDegrees` fall back
on) ignores whatever camber is configured and applies none, for the same
"don't fabricate an axle distinction that isn't there" reason. See
[`AxleCamberDistribution`](src/main/java/io/github/brooswitminecraft/div/AxleCamberDistribution.java)
for the implementation.

`massKg` is optional; omit it to use IV's calculated vehicle mass. The seven
fields above a boat/pontoon hull specifically uses - `hullFillFactor` (the
fraction of the chassis bounding-box volume the hull actually displaces when
fully submerged, since a real hull is not a solid box), `waterDrag`,
`propellerForce` (split evenly across the non-rotor propellers actually
operational this tick - linked to a running engine, active, and turning -
not every installed propeller), `angularWaterDrag` (an optional
roll/pitch/yaw damping strength, 0 by default - no change from
prior behavior unless configured), and `longitudinalWaterDragMultiplier`/
`lateralWaterDragMultiplier`/`verticalWaterDragMultiplier` (MINECRAFT-535,
each 0.0-5.0, default 1.0 - directional multipliers on top of `waterDrag`
itself, letting a hull resist motion along its own body-local forward/
sideways/vertical axes by different amounts; see
[Directional water drag](#directional-water-drag-minecraft-535) below) -
are ignored by a ground/flight vehicle with no float device, and
`suspensionTravel`/`friction`/`driveForce`/`brakeForce` are ignored by a
float-only hull. `cyclicLimitDegrees` (strictly
positive, capped at 45, default 20), `cyclicAuthorityScale`, and
`yawAuthorityScale` (both strictly positive, capped at 5, default 1.0) only
apply to a rotorcraft
([`RotorForces`](src/main/java/io/github/brooswitminecraft/div/RotorForces.java)):
`cyclicLimitDegrees` is a PER-AXIS clamp (pitch and roll independently, exactly
matching the model's own prior fixed 20-degree clamp - John's review,
comment 53751): it bounds how far EACH axis of cyclic input can tilt the
rotor disk (replacing that 20-degree constant when set), never past 45 on
either axis - a disk cannot be tilted onto its edge - and never zero: a
rotor with zero cyclic authority is not a configuration this ticket
supports; disable the rotorcraft category itself via `enabled: false` if
that's the intent. Because pitch and roll are clamped independently, the
COMBINED disk tilt with both axes at their limit can exceed the configured
number (`hypot(limit, limit)`, e.g. ~63.6deg at the 45deg cap) - this is
unchanged from the model's original behavior (unconfigured, the combined
tilt already reaches `hypot(20,20)` &asymp; 28.3deg) and is not itself a
total-disk-angle bound, and
`cyclicAuthorityScale`/`yawAuthorityScale` multiply the already thrust-gated
cyclic attitude torque and yaw/anti-torque authority respectively - 1.0 is a
no-op, and a zero-thrust rotor still produces zero torque regardless of
scale (no unpowered free torque).

`rotorAngularDampingCoefficient` (MINECRAFT-537, rotorcraft only, finite,
`[0, 1000]`, default `0.0` - off) is a separate, optional, bounded
angular-rate damping torque ADDED to (never replacing) the cyclic/yaw
control torque above. It is a dissipative viscous-drag term, proportional
to this body's own current angular velocity about each axis and that
axis's own moment of inertia (the real-world analogue: rotor gearbox/hub
friction and windage drag opposing shaft rotation whether the engine is
driving it or not) - it reads only the body's own existing angular
velocity, never the pilot's cyclic/yaw input, so it is deliberately NOT
auto-level, NOT a hover autopilot, and NOT cyclic-input filtering, and
cannot substitute for the pilot's own control authority. Per-tick, it is
clamped so it can slow a given axis's rotation to exactly zero but never
reverse its direction ("no-reversal") - a real drag term can only remove
rotational energy, never inject it by overshooting past zero - so it stays
stable at any `dt` and any coefficient up to the documented cap. `0.0`
reproduces the model's exact prior behavior (no angular-rate damping term
at all). See
[`RotorForces#angularDampingTorque`](src/main/java/io/github/brooswitminecraft/div/RotorForces.java)
for the full model.

`fixedWingAngularDampingCoefficient` (MINECRAFT-542, fixed-wing aircraft
only - never a blimp, rotorcraft, or ground vehicle - finite, `[0, 1000]`,
default `0.0` - off) is the same optional, bounded angular-rate damping
torque as `rotorAngularDampingCoefficient` above, ADDED to (never
replacing) the aileron/elevator/rudder control torque, reusing that exact
dissipative viscous-drag, inertia-aware, no-reversal model
(`RotorForces#angularDampingTorque`) - but as a wholly separate,
never-shared field, so configuring one vehicle category's damping can
never silently affect the other's. It is gated on the vehicle actually
having a wing (`aspectRatio>0`, the same gate `parasiticDragMultiplier`/
`oswaldEfficiency` below already use) AND on the vehicle not being a
blimp (the authoritative classification, checked in addition since a
blimp definition can itself carry a positive `wingArea`/`wingSpan`): a
blimp's angular motion stays completely unaffected by this field
regardless of how it OR its wing geometry are configured. `0.0`
reproduces the model's exact prior behavior (no angular-rate damping term
at all).
`fixedWingAngularDampingCoefficientPitch`/`fixedWingAngularDampingCoefficientRoll`/
`fixedWingAngularDampingCoefficientYaw` (MINECRAFT-509, fixed-wing aircraft
only, each finite, `[0, 1000]`, no separate default) let a vehicle
override `fixedWingAngularDampingCoefficient` above independently for one
axis - pitch (about the right/lateral axis), roll (about the
forward/longitudinal axis), yaw (about the up/vertical axis), the same
right/forward/up grouping `aileronAuthorityScale`/`elevatorAuthorityScale`/
`rudderAuthorityScale` already use for control torque. Leaving any of the
three unset is NOT a second hardcoded `0.0`: that axis simply inherits
this same vehicle's own already-resolved `fixedWingAngularDampingCoefficient`,
so a vehicle that never sets any of the three fields is byte-identical, on
every axis, to a vehicle with none of this ticket's fields at all, and a
vehicle that sets only one axis still gets the exact uniform coefficient,
unchanged, on the other two. Each axis is independently passed through the
SAME `aspectRatio>0` AND not-a-blimp gate the base scalar uses above, so a
blimp's angular motion stays completely unaffected regardless of which of
the three are configured. Re-read live every tick, same as
`fixedWingAngularDampingCoefficient`; vehicle-only, like the base field -
not supported as a part override (no part-level consumer yet). See
[`PhysicsBridge#rotorAngularDampingTorque`](src/main/java/io/github/brooswitminecraft/div/PhysicsBridge.java)
for the shared per-axis model.
`rotorAirDragCoefficient` (MINECRAFT-543, rotorcraft only, finite,
`[0, 5]`, default `0.0` - off) is a bounded MULTIPLIER on a quadratic
aerodynamic drag force ADDED to (never replacing) the thrust force above -
the same "multiplier against an existing calibrated/native number" shape
`parasiticDragMultiplier` already establishes for fixed-wing drag, not a
raw drag-strength scalar. The underlying force is the standard explicit
`0.5*airDensity*Cd*A*|v|*v` formulation, built from the SAME native pieces
`stepFlight`'s own parasitic drag already uses rather than a separate
model: the existing sea-level-ISA `AIR_DENSITY` constant; IV's own
`motorized.dragCoefficient`, floored exactly the way a no-wing (blimp)
vehicle's own parasitic drag already is; and IV's own native reference
area (`motorized.wingArea>0?wingArea:crossSectionalArea`, the same
fallback a no-wing vehicle's parasitic drag already uses). It opposes this
body's own current linear (translational) velocity - never the pilot's
throttle/cyclic/yaw input, so it is deliberately not reduced thrust and
cannot substitute for the pilot's own control authority. Per-tick, it is
clamped so it can slow this body's velocity to exactly zero but never
reverse its direction ("no-reversal") - the exact translational
counterpart of `rotorAngularDampingCoefficient`'s own no-reversal clamp
above - so it stays stable at any `dt` and any multiplier up to the
documented cap. Orientation-independent by construction: it opposes the
actual world-frame velocity regardless of the body's attitude, so a
tumbled/rotated rotorcraft gets the identical force for the identical
velocity. `0.0` reproduces the model's exact prior behavior (no
translational drag term at all); a rotorcraft whose native geometry claims
zero frontal area gets zero drag regardless of the multiplier. See
[`RotorForces#translationalDragForce`](src/main/java/io/github/brooswitminecraft/div/RotorForces.java)
for the full model.

A copyable example is also
available at
[`docs/dynamic-immersive-vehicles.example.json`](docs/dynamic-immersive-vehicles.example.json).

The three fields above a fixed-wing aircraft or blimp specifically uses -
`stallAngleDegrees`, `liftSlope`, and `controlSurfaceSlope` (MINECRAFT-521) -
are ignored by a ground or rotorcraft vehicle (a rotorcraft has no wing/
control-surface model for them to act on; see the rotor bullet above):

| Field | Units | Valid range | Default (unconfigured) |
| --- | --- | --- | --- |
| `stallAngleDegrees` | degrees | `(0, 45]` | `15.0` |
| `liftSlope` | per radian of angle of attack | `(0, 10]` | none: IV's own lift curve |
| `controlSurfaceSlope` | per radian of aileron/elevator/rudder deflection | `(0, 10]` | `6.283185307179586` (`2*pi`) |

`stallAngleDegrees` is the hard cutoff angle of attack beyond which wing
lift stops growing (a simplified thin-airfoil model, not a literal
post-stall/spin simulation - see the fixed-wing bullet above); `liftSlope`
is how steeply lift grows with angle of attack below that cutoff, in a
straight line. Leave it out and the wing lifts as in IV itself, for which
packs make their wings: a quarter of a sine up to a coefficient of 2 at
`stallAngleDegrees`, and a little more with the flaps out. And
`controlSurfaceSlope` is the separate, independently-tunable per-radian
authority of the aileron/elevator/rudder control surfaces themselves (no
longer tied to the wing's own `liftSlope`). None of the three has any
effect on a blimp's buoyancy/ballast or on a rotorcraft's rotor lift/
cyclic/yaw authority - only on a fixed-wing vehicle's own wing lift and
control-surface torque. Every field above the documented default (the exact
prior hardcoded behavior) is omittable independently of the other two.

`aileronAuthorityScale`, `elevatorAuthorityScale`, and
`rudderAuthorityScale` (MINECRAFT-541, fixed-wing only - same "ignored by a
ground, blimp, or rotorcraft vehicle" scope as the three fields above) each
independently multiply the roll/pitch/yaw control torque `controlSurfaceSlope`
already produces for that one axis, so changing one axis's authority never
scales the others, the shared `controlSurfaceSlope` baseline, or either
control surface's own native area/lever-arm geometry. All three are
non-negative, capped at `5` (unlike `cyclicAuthorityScale`/
`yawAuthorityScale` below, `0` is explicitly valid here too - there is no
other per-axis knob to turn off just one axis's authority, e.g. a glider
with no rudder authority at all), and default to `1.0` - a pure no-op
reproducing the exact prior shared-`controlSurfaceSlope`-only torque for an
unconfigured vehicle. `rudderAuthorityScale` scales the yaw torque AFTER the existing
sideslip-restoring term (`sideslip - rudderDeflection`) is already folded
in, so it changes that combined torque's magnitude only, never the
sideslip-restoring term's own semantics.

### Part overrides, templates, and `extends`

Alongside `vehicles`, the config accepts two more top-level maps:

- `parts`, keyed `partPackID:partSystemName` (the part definition's own
  identity, same shape as a vehicle's `packID:systemName`) - for tuning a
  part independently of any one vehicle it happens to be installed on.
  Four fields are currently supported, each completely REPLACING (never
  multiplying) the vehicle's own resolved value for that one installed
  part, independently of each other:
  - `driveForce` - an installed, running engine part's own drive force.
  - `friction` (MINECRAFT-529) - an installed tire/ground-device part's
    own overall grip, applied to that one contacted wheel only.
  - `rollingResistance` (MINECRAFT-534) - that same tire's own rolling
    drag, independent of `friction`.
  - `lateralGripMultiplier` (MINECRAFT-552) - that same tire's own
    LATERAL-only friction-ellipse semi-axis (`normal*friction*
    lateralGripMultiplier` in `TireForces.frictionAnisotropic`); the
    longitudinal (drive/brake) semi-axis is untouched by it, same scope
    as the vehicle-level field of the same name.

  Setting any other field on a `parts` entry - directly, or inherited
  through `extends` - fails config load/reload loudly (the same as an
  out-of-range value) rather than being silently accepted and ignored;
  every other field has no part-level consumer yet.
- `templates`, an arbitrary-named map of reusable tuning fragments. Any
  `vehicles` or `parts` entry (or another template) can set `"extends":
  "<template name>"` to inherit every field it leaves unset from that
  template (chained through multiple templates if needed); a field the
  entry itself sets always wins over its template. An unknown `extends`
  target or an extends cycle fails config load/reload loudly, the same as
  an out-of-range field.

```json
{
  "templates": {
    "sporty-base": { "friction": 1.2, "driveForce": 10000.0 }
  },
  "vehicles": {
    "examplepack:sporty_car": { "extends": "sporty-base", "massKg": 1250.0 }
  },
  "parts": {
    "examplepack:high_output_engine": { "driveForce": 9500.0 },
    "examplepack:slick_tire": { "friction": 1.4, "lateralGripMultiplier": 0.5 }
  }
}
```

### Hot reload

The server polls the config file's own last-modified time (every few
seconds, not every tick) and, on a real change, re-reads and fully
validates it. A clean reload reports how many vehicle/part overrides it
picked up and is logged; a malformed file (bad JSON, an out-of-range
field, an unknown `extends` target, a cycle) is also logged, as a failure,
and changes **nothing** - the previously-loaded config stays in effect
(last-known-good), so a bad edit while the server is live cannot itself
break anything already running.

A successful reload only live-updates fields every active vehicle already
re-reads every tick: `suspensionTravel`, `friction`, `driveForce`,
`brakeForce`, `maxSteerDegrees`, `marineSteerDegrees`, `lateralGripMultiplier`, `waterDrag`,
`propellerForce`, `angularWaterDrag`, `antiRollStiffness`, `stallAngleDegrees`, `liftSlope`,
`controlSurfaceSlope`, `aileronAuthorityScale`, `elevatorAuthorityScale`, `rudderAuthorityScale`,
`cyclicLimitDegrees`, `cyclicAuthorityScale`,
`yawAuthorityScale`, `rotorAngularDampingCoefficient`, `rotorAirDragCoefficient`, `brakeBiasFront`, `driveBiasFront`, `suspensionDampingRatio`,
`suspensionSpringMultiplier`, `longitudinalWaterDragMultiplier`, `lateralWaterDragMultiplier`,
`verticalWaterDragMultiplier`, `parasiticDragMultiplier`, `oswaldEfficiency`, `fixedWingAngularDampingCoefficient`,
`fixedWingAngularDampingCoefficientPitch`, `fixedWingAngularDampingCoefficientRoll`,
`fixedWingAngularDampingCoefficientYaw`, `toeFrontDegrees`,
`toeRearDegrees`, `camberFrontDegrees`, `camberRearDegrees`, `axleDriveForceSharing`, `suspensionSpringMultiplierFront`,
`suspensionSpringMultiplierRear`, `suspensionDampingRatioFront`, `suspensionDampingRatioRear`,
`suspensionDampingRatioCompression`, `suspensionDampingRatioRebound`.
Fields baked in at vehicle construction - `massKg`,
`hullFillFactor`, `upperMassFraction`, every `selfRight*` field and every
`chassisEndTaper*` field - are
**not** applied to an already-spawned vehicle; re-enter (or otherwise
respawn) the vehicle to pick up a changed value for one of those. The
reload log names exactly which changed fields, if any, fell into this
"needs respawn" set, rather than claiming everything applied.

The same periodic watcher independently tracks and reloads
`dynamic-immersive-vehicles-surfaces.json` (MINECRAFT-531) - see "Ground-
surface tire response" below for that file's own load-timing/validation
details.

### Axle anti-roll (MINECRAFT-519)

`antiRollStiffness` runs from `0.0` (no coupling at all) to `1.0`. Leave it out
and DIV works it out from the vehicle's own shape: springs hold a wide, low
vehicle level by themselves, and it gets exactly 0, so ordinary cars, trucks and
trailers don't change. A narrow, tall one, like a quad, gets as much as it is
missing (see `AntiRoll.derivedStiffness`). A value you set always counts as it
is, 0 included. It is the coupling strength for a genuinely
RESTORING anti-roll bar between a left/right pair of wheels on the SAME
axle: it amplifies the pair's roll-induced load difference (the same
direction a stiffer real anti-roll bar does), it does not equalize their
raw loads. It runs after each wheel's own independently-computed suspension
load (static load share, spring, damper, compression, the existing
per-wheel ground solve - see [`WheelLoadDistribution`](src/main/java/io/github/brooswitminecraft/div/WheelLoadDistribution.java)),
and derives the coupling from each side's DIFFERENTIAL TRAVEL (raw
suspension compression), not its load - every wheel's calibrated rest
compression is the same regardless of its own static share, so a true
common-mode heave/bounce (both sides moving the same real distance) or a
common sink velocity produces zero transfer, even though an asymmetric
axle's (COM off-center between the pair) two wheels legitimately run
different spring rates and therefore different loads for that same shared
compression. The travel difference is converted to a force via the pair's
own average calibrated spring rate before being applied. The rest of the
solve (friction budget, drive/brake, native sync) then sees that
already-redistributed load like any other.

Axle/side pairing is purely geometric - two wheels pair iff they share the
same longitudinal anchor and sit on strictly opposite sides of the chassis
centerline (see [`AntiRoll`](src/main/java/io/github/brooswitminecraft/div/AntiRoll.java)
for the exact rule) - never a vehicle-ID table. Any other layout at that
axle (a single wheel, three or more sharing it, a centered skid-steer wheel,
two wheels on the same side) is left completely uncoupled. A wheel whose
paired partner is airborne (or otherwise has no contact) this tick is also
left untouched - there is no real partner load to redistribute with. The
one equal-and-opposite transfer is always bounded against whichever side is
actually donating load this tick (never an independent per-side clamp), so
neither side can go negative, and the pair's total load is always exactly
conserved.

```json
{
  "vehicles": {
    "examplepack:ordinary_car": {
      "antiRollStiffness": 0.4
    }
  }
}
```

### Suspension damping ratio (MINECRAFT-523)

Optional, per-vehicle `suspensionDampingRatio` - a dimensionless, strictly
positive, `2.0`-capped multiplier
[`PhysicsBridge.suspensionDamperForShare`](src/main/java/io/github/brooswitminecraft/div/PhysicsBridge.java)
(and its non-share-based counterpart `suspensionDamper`) apply on top of
each wheel's own calibrated spring rate:
`damper = 2 * sqrt(spring * mass * loadShare) * suspensionDampingRatio`.
`1.0` is critical damping - the fastest a wheel can settle to ride height
without oscillating. Leaving it unset (the documented fallback) is `0.7`,
reproducing this project's exact prior hardcoded constant - no change in
behavior for a vehicle that never configures this field. Values below `1.0`
make the suspension progressively underdamped (it overshoots ride height
and bounces before settling); values above `1.0` make it progressively
overdamped, settling without overshooting but more sluggishly, WITHIN the
validated `(0, 2.0]` range. That cap is not an arbitrary headroom number:
`Body.stepGround`'s own fixed-timestep semi-implicit integration treats the
damping term explicitly, which has a real numerical-stability bound (an
independently-measured settling sweep at this project's documented default
example found sustained, non-converging chatter starting around ratio
`2.2`-`2.3`) - `2.0` keeps a real margin below that measured onset. A value
above `2.0` is rejected at config load/reload, the same as any other
out-of-range field.

**That flat `2.0` ceiling is not provably stable on its own for every
`suspensionTravel`.** The actual stability bound is travel-dependent (via
the per-wheel natural frequency, `omega = sqrt(2*gravity/suspensionTravel)`
- mass/loadShare cancel out of it entirely): a smaller configured
`suspensionTravel` raises that frequency enough to destabilize a ratio well
under `2.0` too. Config load/reload therefore also rejects any configured
`(suspensionDampingRatio, suspensionTravel)` PAIR that would already be
numerically unstable, using this same vehicle's own `suspensionTravel` (or
the documented `0.3` fallback if it does not set one) - e.g. `2.0` is
rejected at `suspensionTravel: 0.2`, even though `2.0` alone is within the
flat range, while a lower ratio (around `1.77` or less at that same travel)
is still accepted. The computed bound itself applies a modest (0.5%) safety
margin below the exact linearized stability threshold - the exact threshold
is itself a sustained, non-decaying oscillation (confirmed by sweep), not
genuinely stable, so it is rejected too, not merely values past it. This
never narrows or widens `suspensionTravel`'s own
already-independently-validated `(0,1]` range by itself - an extremely
small travel with NO `suspensionDampingRatio` configured at all is
unaffected; that combination's own numerical behavior (even at the
unconfigured `0.7` default) is a pre-existing property of `suspensionTravel`
this ticket does not change or newly guard.

This is purely a DAMPING change - it never touches the calibrated spring
rate, the `travel*.5` ride-height equilibrium a wheel settles toward, or
the static-load geometry [anti-roll](#axle-anti-roll-minecraft-519) and
[wheel-load-share](src/main/java/io/github/brooswitminecraft/div/WheelLoadDistribution.java)
already apply; an asymmetric axle's heavier and lighter wheels still settle
at the same equilibrium height with a shared configured ratio, only the
approach speed/overshoot differs between them (each keeps its own
geometry-derived spring/damper magnitude - this setting only scales the
ratio, not the absolute rate).

Explicitly interacts with the opt-in experimental effective-mass damping
candidate (`-Ddiv.experimentalEffectiveMassDamping`,
[`PhysicsBridge.effectiveMassDamper`](src/main/java/io/github/brooswitminecraft/div/PhysicsBridge.java)):
whichever basis actually computes a wheel's damper this tick - the shared
per-share formula above, or that candidate's own per-contact effective-mass
formula - both use this SAME configured ratio, never a second hardcoded
`0.7`. A configured `suspensionDampingRatio` therefore never silently stops
applying depending on whether that unrelated, separately-opt-in candidate
happens to be enabled for a given run.

```json
{
  "vehicles": {
    "examplepack:ordinary_car": {
      "suspensionDampingRatio": 0.85
    }
  }
}
```

### Suspension spring stiffness (MINECRAFT-528)

Optional, per-vehicle `suspensionSpringMultiplier` - a dimensionless,
strictly-above-`0.5`, `4.0`-capped multiplier
[`PhysicsBridge.suspensionSpringForShare`](src/main/java/io/github/brooswitminecraft/div/PhysicsBridge.java)
(and its non-share-based counterpart `suspensionSpring`) apply to each
wheel's own calibrated static-load spring rate, uniformly: `spring =
mass * loadShare * gravity / (suspensionTravel * .5) *
suspensionSpringMultiplier`. `1.0` (the documented fallback) reproduces the
exact prior calibrated rate byte-identically - no change in behavior for a
vehicle that never configures this field.

**This moves the static ride-height equilibrium - unlike
`suspensionDampingRatio`, which never does.** The unconfigured spring rate
is calibrated so a wheel's static load exactly balances at `suspensionTravel
* .5` compressed; scaling that rate by a multiplier `m` moves where that
balance point sits, to `(suspensionTravel * .5) / m`:

- `m > 1.0` (a stiffer spring) settles to LESS compression - the vehicle
  rides HIGHER, a harder/sportier setup.
- `m < 1.0` (a softer spring) settles to MORE compression - the vehicle
  rides LOWER, a plusher/softer setup.

**The `0.5` lower bound is load-bearing, not a style preference.** Damping
supplies no static support at zero velocity, so the spring alone must be
able to hold the wheel's real static load at some compression strictly
below `suspensionTravel` (the hard ceiling the raycast length and
`TireForces.suspension`'s own geometry enforce). Substituting the
equilibrium formula above, `(suspensionTravel * .5) / m < suspensionTravel`
reduces to `m > 0.5` - with `suspensionTravel` cancelling out entirely, so
this bound holds regardless of whatever `suspensionTravel` a vehicle
actually configures. At or below `0.5` there is no reachable static rest
position at all - config load/reload rejects it outright, the same as any
other out-of-range field (and, same as `suspensionDampingRatio`'s own
exact-boundary rejection, `0.5` itself is rejected too: it is already fully
bottomed out, not a working suspension).

Load-share geometry and anti-roll conservation are both preserved exactly:
every per-wheel call site that computes a calibrated spring rate (the main
per-wheel suspension force, and the anti-roll transfer's own paired rate
comparison) applies the SAME configured multiplier, so an asymmetric axle's
heavier and lighter wheels still settle at the same (multiplier-scaled)
equilibrium height, and anti-roll's restoring transfer still compares the
pair's rates on a consistent, equally-scaled basis - only the absolute rate
changes, never the relative geometry between wheels.

**Stability is a COMBINED guard shared with `suspensionDampingRatio`, not an
independent one.** Scaling the spring raises the same per-wheel natural
frequency (`omega = sqrt(2 * gravity * suspensionSpringMultiplier /
suspensionTravel)`) `suspensionDampingRatio`'s own travel-aware stability
check (see [Suspension damping ratio](#suspension-damping-ratio-minecraft-523)
above) is written against - a configured spring multiplier can destabilize
even the UNCONFIGURED `0.7` default damping ratio, and a configured damping
ratio can be destabilized by the UNCONFIGURED `1.0` default multiplier being
scaled up elsewhere in the same check. Config load/reload therefore
validates whichever of the two is actually configured (falling back to the
other's own documented default when only one is set) as a single pair
against `Body.stepGround`'s own numerical-stability bound, exactly the same
formula and safety margin `suspensionDampingRatio`'s own cross-field check
already uses - a vehicle that never configures either field is entirely
unaffected by this check, same as before this ticket.

```json
{
  "vehicles": {
    "examplepack:ordinary_car": {
      "suspensionSpringMultiplier": 1.15
    }
  }
}
```

### Tapered chassis ends

The underside of the main chassis collider slants upward at the front and rear,
so a step, a ramp riser or a kerb meets a sloped face that lifts the car instead
of a vertical corner that stops it. A pack draws one box around the whole body,
bumper to bumper; without this, a car whose nose reaches past its front wheels
stops at the first slab of a ramp.

DIV works the slant out for every wheeled ground vehicle from its own shape: how
far the box reaches past the last axle at each end, how high it sits and how big
the wheels are. An end that already clears a half-block step, and past the tire
a slope of one slab per block, stays square. It has to clear them with 0.15
blocks to spare, because the springs give that much when a wheel runs into the
slope and the car hasn't tipped up yet. A vehicle on tracks or skids keeps
square ends as well. A rise never uses more than 85% of the collider's height.
It also never ends within 0.15 blocks of the top of a full block: the edge of a
step one block high meets the upright front of the box, or passes under it and
meets the tires, instead of the last part of the slant. A car with big tires and
a high nose can still get its front onto such a step, as it can in Immersive
Vehicles alone. A higher upright wall stops it level.

A low, long car also gets its whole underside raised. Between axles that far
apart, the edge at the top of a ramp would lift it off its wheels and it would
lie there on its belly. The raise is what that edge needs on the same slope of
one slab per block, with 0.05 blocks to spare, and never more than 35% of
the collider's height. A vehicle whose underside clears the edge already keeps
it where it was, and so does a trailer with its axles close together. The
slanted ends still start from the collider's own underside, so that raising a
small car's middle doesn't cost its nose the height it needs.

A trailer's axles usually sit close together behind its middle. Its nose is what
it rests on when it is let go, so the nose stays square; its tail, which would
scrape when the truck pulls the nose up a ramp, gets a slant like any other end.
With the axles right under the middle both ends stay square.

`chassisEndTaperLength`, `chassisEndTaperFrontRise` and
`chassisEndTaperRearRise` (all in blocks) replace that with your own numbers for
one vehicle. A length on its own, with no rise, keeps both ends square.

- `chassisEndTaperLength`: how far in from **each** end the slope starts
  (same at both ends, must be greater than 0).
- `chassisEndTaperFrontRise` / `chassisEndTaperRearRise`: how far that end's
  underside lifts at the bumper (0 or more; leave one out or set it to 0 to keep
  that end square). At least one rise must be above 0, and a rise without a
  length is rejected at load.
- `chassisEndTaperUndersideRaise` (optional; 0 once you set any of these
  yourself): lifts the bottom of
  the tapered collider by this much along its whole length, ends included, for
  a low car that would otherwise rest on the middle of its underside at the top
  of a ramp. To keep the centre of mass and every joint where they were, the
  top of that collider comes down by the same amount; on the default two-body
  chassis that is the lower half, so a gap of the same size opens between the
  lower and upper halves along the sides. The upper half, wheels, suspension and
  visuals do not change. It needs a taper (it is rejected without one) and may
  be at most 35% of the collider's height (0.2625 for the Mercedes 230's
  lower half).

How it is built: Sable 2.0.5, DIV's physics backend, only creates plain boxes
(one cuboid collider per body; no convex hull, wedge or compound shape). So the
taper is made of real geometry the solver can use, not a raised box: the
chassis box (the lower half on the default two-body chassis, otherwise the
single box) is shortened by the taper length at each end, and each end gets its
own box, **tilted** by `atan(rise / length)` and fixed-jointed to it with
contacts between the pieces switched off. The tilted box's bottom face is an
inclined plane to the contact solver, so an edge pushing on it gets a normal
tipped back by the taper angle, which turns forward drive into lift. The
middle of the underside stays where it was unless it is raised, by DIV or by
`chassisEndTaperUndersideRaise` (ground clearance between the wheels is
otherwise unchanged), the footprint and visuals do not change, the total mass
and the centre of mass are preserved exactly, and wheels, suspension and grip
are untouched. Rotational inertia changes slightly (the trimmed corners); the
log line below reports it next to the plain-box value.

A taper that does not fit a vehicle's collider (longer than the box, taller
than it, or end boxes that would meet in the middle) is logged once as
`[DIV chassisEndTaper] ... not applied ... keeping the plain box`, and the
vehicle keeps its plain box. A taper that is applied logs
`[DIV chassisEndTaper] applied key=... target=lower|single ...` once, with the
angles, masses and inertia. Tapered ends are built only for ground vehicles
without flotation. A changed value needs a respawn.

Example, the Mercedes 230 (its lower half is 0.75 blocks tall and 5.625 long):

```json
{
  "vehicles": {
    "mtsofficialpack:merc230": {
      "chassisEndTaperLength": 1.0,
      "chassisEndTaperFrontRise": 0.3,
      "chassisEndTaperRearRise": 0.3
    }
  }
}
```

The on-demand `chassis-end-taper-ramp` job in the Diagnostics workflow
(`gh workflow run diagnostics.yml -f probe=chassis-end-taper-ramp`) compares a
plain and a tapered Mercedes-sized chassis under the same capped push on gentle
and steep stepped ramps (nose-first and tail-first), flat ground and a wall. It
has no wheels, so it checks the collider contact itself, not a drive of the real
car.

### Directional water drag (MINECRAFT-535)

Optional, per-vehicle `longitudinalWaterDragMultiplier`/
`lateralWaterDragMultiplier`/`verticalWaterDragMultiplier` - each a
dimensionless, `0.0`-`5.0`-bounded multiplier
[`BuoyantForces.apply`](src/main/java/io/github/brooswitminecraft/div/BuoyantForces.java)
applies to the SAME per-float quadratic point-velocity drag `waterDrag`
already scales, but independently along the hull's own body-local
longitudinal (bow/stern), lateral (port/starboard), and vertical (heave)
axes instead of a single isotropic coefficient. `1.0` (the documented
fallback for all three) reproduces the exact prior isotropic drag force,
component-for-component - no change in behavior for a vehicle that never
configures any of these three fields.

Each tick, every submerged float's own point velocity (already computed in
world frame for the existing buoyancy/drag calculation) is transformed into
the hull's own body-local basis, each axis's component is scaled by that
axis's own multiplier (via
[`Buoyancy.directionalDragForce`](src/main/java/io/github/brooswitminecraft/div/Buoyancy.java)),
and the result is transformed back to world frame before being combined
with buoyancy into the force actually applied. Rotating the hull therefore
rotates which world directions these three axes damp - they are always
relative to the hull itself, never to world north/south/east/west.

**Dissipative only, same as the isotropic baseline.** Every multiplier is
bounded at `0.0` on the low end (a real, legitimate extreme - e.g. a
keel-less hull with no lateral resistance at all - not a degenerate value)
and `5.0` on the high end (a documentable ceiling, not an unbounded drag
force); a negative multiplier is rejected outright, since it would flip the
drag force to push WITH motion instead of against it, adding energy no
water-drag model should ever add.

```json
{
  "vehicles": {
    "examplepack:knife_hull_boat": {
      "longitudinalWaterDragMultiplier": 0.6,
      "lateralWaterDragMultiplier": 2.5,
      "verticalWaterDragMultiplier": 1.0
    }
  }
}
```

This example hull slices forward with 40% less drag than the isotropic
baseline, while resisting sideways drift 2.5x as strongly - a plausible
sailboat/canoe-style hull shape, without any change to its buoyancy,
propeller thrust, or the existing angular (roll/pitch/yaw) water drag from
`angularWaterDrag` (MINECRAFT-518, see "Boats and other float-only hulls"
above) - a hull's own roll/pitch/yaw rotation is not given separate
coefficients by this ticket, only its translational point-velocity motion.

### Ground-surface tire response (MINECRAFT-508)

Separate, optional config for the five baseline ground surfaces (pavement,
dirt, grass, gravel, ice) a wheel's actual terrain contact resolves to (see
`GroundSurfaces`/`GroundSurface` for how a block maps to one of these). On
first start the mod writes `config/dynamic-immersive-vehicles-surfaces.json`
with no entries (every surface uses its hardcoded default); add an entry
only for a surface you want to retune:

```json
{
  "surfaces": {
    "ice": {
      "frictionMultiplier": 0.05,
      "rollingResistanceMultiplier": 0.5
    },
    "gravel": {
      "frictionMultiplier": 0.75
    }
  }
}
```

Both fields are optional per entry (sparse, same convention as the vehicle
config above) - an omitted field keeps that surface's hardcoded default for
that field alone. `frictionMultiplier` must be in `[0, 3]`;
`rollingResistanceMultiplier` must be in `[0, 10]`; both are relative to dry
pavement's own `1.0`/`1.0`. A missing, malformed, or out-of-range file is
never fatal - startup logs a warning/error and continues with the hardcoded
defaults (see `GroundSurfaceOverrides`'s own class doc for the self-review
finding this guarantees).

**Load timing (MINECRAFT-531): this file now also hot-reloads.**
`GroundSurfaceOverrides.load()` runs once, at mod construction (same as
`Overrides.load()`). `GroundSurfaceOverrides.reload()` is now wired into the
same bounded, periodic `OverridesHotReload` mechanism the per-vehicle config
above uses (MINECRAFT-505) - editing `dynamic-immersive-vehicles-surfaces.json`
while the server is running takes effect within the same ~5s check period,
with no restart needed. The two files are watched independently (their own
last-seen-mtime state each), so editing one can never mask an edit to the
other. A malformed or out-of-range edit is rejected and the previous
last-known-good surface overrides stay in effect, logged once per check
period rather than repeatedly. No per-vehicle respawn is ever needed for a
surface-config change: ground contact resolves the effective surface fresh
on every lookup, unlike the per-vehicle `Tuning` fields above.

### Directional block-face tire response (MINECRAFT-517)

Layered on top of the MINECRAFT-508 baseline above, not a replacement for it:
`DirectionalGroundSurface` reads the CANONICAL texture Minecraft/NeoForge/this
mod ship for the contacted block's contacted face - read straight off the
classpath, never through the active resource pack, so the result is the same
on a bare dedicated server with no resource pack installed and cannot be
changed by a cosmetic pack - and adjusts `frictionMultiplier` by how rough
that texture is in the direction the wheel is actually travelling. A log
lying on its side shows its end-grain texture on whichever world faces its
axis points at (`BlockModelResolver`/`Face#rotate` carry a blockstate's own
right-angle `x`/`y` variant rotation through, something Dynamic Terrain's own
resolver - this logic is adapted from, not a dependency on, DT - deliberately
refuses to do), so travelling along that grain reads as smoother than crossing
it, a difference that could not exist under M508's one-multiplier-per-block
baseline.

This is always a bounded ADJUSTMENT, never a replacement: `rollingResistanceMultiplier`
is untouched, and `frictionMultiplier` is never reduced by more than
`DirectionalGroundSurface.MAX_GRAIN_PENALTY` (25%) off the M508 baseline.
Whenever the canonical texture, the block's model, or its rotation can't be
resolved honestly (an unsupported block shape, a missing asset, a model this
doesn't understand, no travel-direction evidence at all), `DirectionalGroundSurface.at`
returns the exact M508 baseline unchanged - see that class's own doc for the
full fallback contract.

## Physics groups, for content pack developers

Some of DIV's physics applies only to one kind of vehicle: a bike has to lean into its turns, a
car must not. DIV sorts vehicles into groups for that, by itself, from where a vehicle's own
wheels stand and how high its center of mass is. **A pack needs to do nothing**, and there is no
list a new vehicle has to be on.

| Group | What puts a vehicle in it | What it does |
|---|---|---|
| `dynamicimmersivevehicles:single_track` | all wheels on one line | leans into its turns and stands up straight again out of them |
| `dynamicimmersivevehicles:narrow_track` | more than one track, but narrow for its height, like an ATV, a trike or a tall truck | its own tires no longer tip it over in a turn: the narrower it is and the harder the turn, the more help. It doesn't lean, and it can still be rolled over |

A vehicle in neither, like any ordinary car, is left alone. Both work only with a rider on and
wheels on the ground, and only on the roll.

Where the geometry says the wrong thing (a bike with twin rear wheels, a tall van that is meant
to tip), a content pack or a data pack can say so, in any number of files at

`data/<your namespace>/dynamicimmersivevehicles/vehicle_groups/<any name>.json`

```json
{
  "format": 1,
  "vehicles": {
    "mypack:chopper_twin_rear": { "add": ["dynamicimmersivevehicles:single_track"] },
    "mypack:tall_van": { "remove": ["dynamicimmersivevehicles:narrow_track"] }
  }
}
```

A vehicle's name is `packID:systemName`, the same as in the settings file. It and the names of
groups follow Minecraft's rule for names: lower case letters, digits, `_`, `-` and `.`, and `/`
after the colon. `format` is the number 1. The file is plain data
in your own jar: it needs no dependency on DIV and no code, and without DIV nothing reads it. A
server's data packs work the same way, and `/reload` applies a change to vehicles that are already
standing in the world.

What happens when several files speak about one vehicle never depends on which is found first:

1. The groups its geometry puts it in.
2. DIV's own list of vehicles that were tested (`data/dynamicimmersivevehicles/...`).
3. Every other file, all together: yours counts over DIV's list.

Within one step, naming a group twice is the same as naming it once, and a removal wins over an
addition (the log names the vehicle). A vehicle can be in several groups; no help is ever given
twice, and in both of the groups above it leans. Groups DIV doesn't know, such as your own or a
later version's, are ignored. A file with a mistake in it is left out as a whole and named in the
log; all others still count. As with any data pack, a file at the very same path replaces the one
below it.

Groups never carry numbers. Numbers are for a server's own settings file, and those win: a vehicle
with its own `selfRight...` values there gets exactly those, whatever its groups say.

`/div tuning <vehicle>` shows the groups a vehicle is in, or says that its own `selfRight...` values
count instead.

## Body tilt from IV's animations

While DIV drives a vehicle, its pitch and roll come from the rigid body. IV packs can also tilt a
vehicle's body object from its acceleration and sideways slip (`acceleration`, `slip`, the
vertical and lateral accelerations, `load_factor`, or a pack variable built from them with
`variableModifiers`). Those values are frame-to-frame differences of the motion DIV writes, so on a
DIV vehicle they add a second, jerky tilt on top of a pose that is already physical (PR #64's
driven Mercedes A/B, review 6472434252).

So on the client, for vehicles DIV is driving, DIV does not draw those motion-derived pitch/roll
rotations on the vehicle's chassis/body root: a model object named `body` or `chassis` (any case)
that has no `applyAfter` of its own. Objects attached to it with `applyAfter` follow its corrected
pose and keep their own animations. Everything else is drawn as IV draws it: gauges, antennas and
other details even when they use the same motion variables, steering, doors, lights,
translations, yaw rotations, wheels and other parts, the camera code, and every vehicle DIV is not
driving. The server never changes, so physics, collision and part
positions are untouched. The first time a vehicle type renders, the log has one
`[DIV body tilt]` line naming which object rotations were dropped (or that none were found).

A pack whose chassis object has another name can be covered with
`-Ddiv.bodyTiltObjects=name1,name2`, which replaces the default `body` and `chassis`. To get IV's
own tilt back on every vehicle, launch with `-Ddiv.keepIvBodyTilt=true`.

## Build

CI uses Java 21 and Gradle 8.8 and is split across these workflows
(MINECRAFT-550), each with a different trigger and purpose:

- **`ci.yml`** (every PR and `main` push) - the ordinary regression gate.
  `build` compiles and runs the full automated test suite; it does not
  package or upload the addon jar (that is release packaging, not routine
  validation - see below). `runtime-smoke` boots a headless dedicated
  server with the same pinned dependencies, checks that NeoForge starts and
  this addon's Mixins apply, stands one vehicle made in code on its wheels,
  and closes the server; a freeze, crash, failing exit or missing vehicle
  fails it, also after startup; see [VERIFICATION.md](VERIFICATION.md) for
  what it does and does not prove. A newer push to the same PR/branch
  cancels a still-running older run for it. `required-dependency-pins`
  checks every required runtime mod pin is filled in, downloads it fresh from
  its repo with the pinned sha512, and checks DIV's `neoforge.mods.toml`
  still requires Immersive Vehicles and each directly required mod; it fails
  if any pin is set back to pending. `missing-required-mod`
  boots the server once per required mod with that mod left out
  (`-PdivOmitRequiredMod=<loader ID>`) and passes only if NeoForge refuses to
  start with a message naming it.
  `changelog` checks that a pull request which changes what ships adds a
  `changelog.d` entry, and tests the prerelease tool.
- **`diagnostics.yml`** (manual - `gh workflow run diagnostics.yml`, or the
  Actions tab) - the investigation-only runtime probes from past reviews
  (`anchor-frame-probe`, `two-body-impulse-probe`, `ground-support-fixture`).
  These settle specific past questions by booting a real headless server;
  they are not ordinary per-PR regression checks, so they run on demand
  instead of on every push, while staying available rather than being
  silently dropped. See VERIFICATION.md for what each one proves.
- **`auto-prerelease.yml`** (by itself, after `ci.yml` passes on `main`) -
  publishes `v0.1.0-experimental.N` as a GitHub prerelease when a new
  `changelog.d` entry asks for one, with the jar, its SHA-256,
  `REQUIRED_DEPENDENCIES.txt` and `RELEASE_MANIFEST.json`. The notes say per
  change whether anyone tried it in the game. The rules for entries, versions,
  reruns and labels are in [changelog.d/README.md](changelog.d/README.md).
  `release-rehearsal.yml` runs the same packaging on a pull request that
  changes it, without publishing.
- **`release.yml`** (manual - `gh workflow run release.yml -f ref=<ref>`) -
  builds the addon jar and its checksum from a chosen branch/tag/commit and
  attaches them to the workflow run as a downloadable artifact. It first runs
  the same required-pin check (so it cannot package DIV while a required mod
  has no pinned release) and adds `REQUIRED_DEPENDENCIES.txt` to the
  artifact. It does not create or publish a GitHub Release.

To run the same compile/test task locally with Gradle 8.8:

```text
gradle --no-daemon clean build
```

Never commit jars under `libs/`. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
and [PROVENANCE.md](PROVENANCE.md) before changing dependency handling or making
the repository public.
