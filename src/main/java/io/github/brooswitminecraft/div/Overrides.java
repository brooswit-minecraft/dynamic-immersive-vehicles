package io.github.brooswitminecraft.div;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;
import net.neoforged.fml.loading.FMLPaths;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
/**
 * Optional per-car tuning/override, keyed by packID:systemName. Physics now applies to every
 * eligible vehicle by default (see PhysicsBridge); a car needs no entry here at all. An entry's
 * {@code enabled} is the one activation-relevant field, and it is an opt-OUT only: leaving it
 * unset (or absent) uses the default classification-based behavior, {@code true} is a no-op kept
 * for backwards compatibility with earlier opt-in configs, and {@code false} excludes that one
 * car even if its category would otherwise be eligible. Every other field only tunes an already-
 * eligible car. Restart to reload.
 */
public final class Overrides {
 /**
  * Sparse by design (ticket comment 53181): every tunable field but {@code enabled} is a boxed
  * {@code Double}/{@code Boolean}, not a primitive with a literal default - so Gson leaves an
  * OMITTED field {@code null} instead of silently filling in today's shared number. That null is
  * the signal {@link #resolved} needs to fall through to the next precedence level (pack DIV
  * metadata, an IV-adapted native value, a physically-derived value, then the documented
  * fallback below) rather than an operator's config looking like it explicitly chose 8000N drive
  * force when it never mentioned drive force at all. Only the fallback level exists today - the
  * other three are intentionally not wired yet (ticket comment 53177/53179/53181: native
  * drive/brake/steering/tire semantics and the pack-metadata file format are still being
  * resolved) - {@link #resolved} already has the right shape to add them without another
  * breaking change to this class.
  */
 public static final class Tuning {
  /**
   * Ticket 53518 (MINECRAFT-505): names a {@link #templates} entry this Tuning inherits from -
   * every field THIS entry leaves {@code null} falls through to that template's own resolved
   * value (which may itself extend another template, chained) before the existing operator-
   * override-vs-pack/native/fallback precedence in {@link #resolved}/{@link #resolvedPart} ever
   * runs. {@code null}/absent means no inheritance at all - today's exact prior behavior for
   * every entry already in a loaded config. See {@link #effective} for the resolution/cycle-
   * detection logic; {@link #load}/{@link #reload} both eagerly resolve every entry's chain once
   * at load time so a bad target or a cycle fails loudly then, not on some later vehicle's first
   * tick.
   */
  @SerializedName("extends") public String extendsTemplate;
  public Boolean enabled;
  public Double massKg;
  public Double suspensionTravel;
  public Double friction;
  // MINECRAFT-534: installed-tire rolling-resistance multiplier, independent of friction/grip -
  // see PhysicsBridge.tirePartRollingResistance's own doc for the composition. Vehicle-level,
  // same shape as friction: resolves to the flat FALLBACK (1.0, a true no-op reproducing today's
  // exact ground-surface-only rollingResistanceMultiplier byte-identically) when unconfigured at
  // every precedence level; a part-level entry for THIS SPECIFIC installed tire REPLACES (never
  // multiplies) the vehicle's own resolved value for that one wheel's contact, exactly like
  // friction's own part-level precedence (replacement, not a modifier). Composed MULTIPLICATIVELY
  // with the existing ground-surface rollingResistanceMultiplier by PhysicsBridge.stepGround,
  // never inside MultiContactFrictionSolver itself - no change to that solver's own rolling-
  // resistance formula (F=-k*v*rollingResistanceMultiplier) was needed or made.
  public Double rollingResistance;
  public Double driveForce;
  public Double brakeForce;
  public Double maxSteerDegrees;
  // MINECRAFT-544: independent marine propeller-steering limit, for BuoyantForces.apply's
  // rudder-driven propeller thrust direction only (float-only hulls AND the water side of an
  // amphibious vehicle - never ground wheel steering, which stays on maxSteerDegrees alone, see
  // PhysicsBridge.stepGround's own `steer` computation). Deliberately NOT given a flat {@link
  // #FALLBACK} entry like maxSteerDegrees/driveForce/etc. - null/unset means "no separate marine
  // limit configured", which {@link #resolveFields} resolves to THIS SAME ENTRY's own resolved
  // maxSteerDegrees instead of a second hardcoded constant, so an unconfigured (or amphibious,
  // wheel-steering) vehicle's propeller thrust direction is byte-identical to before this ticket.
  // Re-read live every tick by BuoyantForces.apply, same "no separate cached field" shape as
  // waterDrag/maxSteerDegrees itself - see PhysicsBridge.applyLiveSafeFields. Review correction:
  // unlike maxSteerDegrees' own strictly-positive bound, 0.0 IS a valid value here (inclusive) -
  // a vehicle whose propellers physically cannot swivel (straight thrust only) while its wheels
  // still steer independently through maxSteerDegrees is a real, sensible configuration, not a
  // degenerate one; see #validate's own bound.
  public Double marineSteerDegrees;
  // Float-only hulls (boats/pontoons) only: hullFillFactor shrinks the chassis bounding-box
  // volume down to the fraction of it the actual hull displaces (a real hull is not a solid
  // box), waterDrag scales quadratic water drag, and propellerForce is the thrust budget split
  // across installed propellers.
  public Double hullFillFactor;
  public Double waterDrag;
  public Double propellerForce;
  // MINECRAFT-518: rotational (roll/pitch/yaw) water-drag strength for a floating hull - the
  // rotational analogue of waterDrag, damping the hull's own angular velocity directly rather
  // than only as a side effect of waterDrag applied at each float's off-center position. An
  // inertia-normalized angular decay strength (review correction, comment 53689), not a torque/
  // Nm coefficient - see Buoyancy.angularDragRetention's own doc for why no moment of inertia is
  // involved anywhere in its formula. 0 (the documented FALLBACK) reproduces the exact prior
  // behavior - no dedicated
  // rotational damping term at all. Like waterDrag/propellerForce, re-read live every tick by
  // BuoyantForces.apply - see PhysicsBridge.applyLiveSafeFields.
  public Double angularWaterDrag;
  // Opt-in self-righting assist (ticket comment 53182/53188) - ALL FIVE must be explicitly set
  // together for the assist to activate at all (see Overrides.selfRightingConfig); there is no
  // flat fallback for any of these fields, unlike the physics defaults above - an unconfigured
  // vehicle gets no assist, full stop. Units/semantics match io.github.brooswitminecraft.div.
  // experimental.SelfRightingAssist.Config exactly (strength N*m, damping N*m*s/rad, maxTorque
  // N*m, both fade angles in degrees up to that class's own HARD_SAFETY_CAP_DEGREES).
  public Double selfRightStrength;
  public Double selfRightDamping;
  public Double selfRightMaxTorque;
  public Double selfRightFadeStartDegrees;
  public Double selfRightFadeEndDegrees;
  // Two-half chassis (ticket comment 53236/53240) - upper-half mass fraction f, defaulting to
  // 0.5 (an even split) via FALLBACK below, same simple-field shape as suspensionTravel/friction/
  // etc., NOT an all-or-nothing group like selfRight*. See TwoBodyChassis.Config for the actual
  // geometry/mass/inertia math this value feeds; io.github.brooswitminecraft.div.Overrides#
  // twoBodyConfig builds that Config from a resolved Tuning, validating against the vehicle's
  // real total mass (not just f in isolation - see TwoBodyChassis.Config.validateAgainstTotalMass's
  // own doc for why that distinction matters).
  public Double upperMassFraction;
  // Tapered chassis ends. All null/absent = ChassisEndTaper.derive works them out from the
  // vehicle's own hull and wheels; any of them set = exactly what is set, and a length with no
  // rise = square ends. Slants the front and rear UNDERSIDE of the main chassis collider upward
  // so a ramp riser meets an inclined face instead of a vertical corner. Sable 2.0.5 only builds
  // plain cuboid bodies, so the slope is made of tilted end boxes fixed-jointed to a shortened
  // central box - see ChassisEndTaper's own doc for the geometry, the exact mass/COM
  // preservation and why this is a real inclined contact face rather than a raised box.
  // Length is measured in from EACH end (metres/blocks); each rise is how far that end's
  // underside lifts at the bumper. Construction-only: a live change needs a respawn.
  public Double chassisEndTaperLength;
  public Double chassisEndTaperFrontRise;
  public Double chassisEndTaperRearRise;
  // Optional underside raise for a tapered chassis (blocks, default 0, needs the taper above):
  // lifts the bottom of the tapered collider between the axles so a low car does not rest on its
  // middle at a crest. See ChassisEndTaper's own doc ("Underside raise").
  public Double chassisEndTaperUndersideRaise;
  // Ticket 53331/53332/53335/53337: John's hands-on feedback ("flops over to the side when I
  // turn...also maybe less grip or side force from the tires so the thing slides, rather than
  // violently flipping") - the lateral semi-axis of an ANISOTROPIC (elliptical) friction budget
  // in TireForces.frictionAnisotropic/MultiContactFrictionSolver, shrinking ONLY lateral tire
  // authority (normal*friction*lateralGripMultiplier) while the longitudinal semi-axis
  // (normal*friction, drive/brake) stays exactly what the existing shared `friction` field
  // already gives - per John's own explicit caution against "blindly reducing shared friction
  // if that also destroys drive/brake grip". An earlier design scaling the lateral correction
  // INSIDE the solver's own per-pass PGS loop was reviewed and rejected (53335) as unsound: it
  // only damps convergence RATE, so a high iteration count (the real installed baseline's own
  // 64, confirmed via 53333) would restore nearly full grip regardless of the configured value.
  // 1.0 (FALLBACK) delegates directly to the original circular model (TRUE byte-identical, not
  // merely algebraically close - see frictionAnisotropic's own doc for why that distinction
  // matters); values below 1.0 shrink the ellipse's lateral extent, letting the tire slide
  // sideways sooner. NOT universally longitudinal-neutral in every regime (frictionAnisotropic's
  // own doc): a genuinely combined high-demand tick (e.g. hard braking mid-turn) can still see
  // the shared radial projection reduce achieved longitudinal force somewhat.
  public Double lateralGripMultiplier;
  // MINECRAFT-519: optional, bounded axle anti-roll coupling (see AntiRoll's own doc for the
  // geometric pairing and the exact differential-travel transfer math) - a dimensionless 0 ("no
  // coupling at all") to 1 (the maximum supported restoring-transfer strength) coupling strength. This AMPLIFIES the
  // pair's existing roll-induced load difference (a real anti-roll bar's own effect) - it does
  // NOT equalize the two loads, and with unequal calibrated spring rates (an asymmetric axle) it
  // cannot generally equalize them even at 1.0 (review correction, comment 53781: an earlier
  // version of this doc wrongly described 1.0 as "full equalization"). There is no flat fallback:
  // null means the vehicle's own width and height decide (AntiRoll#derivedStiffness), which is 0 for
  // every wide enough vehicle. A set value counts as it is, 0 included.
  public Double antiRollStiffness;
  // MINECRAFT-521: bounded fixed-wing lift/stall-cap and control-authority tuning, consumed by
  // PhysicsBridge.stepFlight via FlightForces.liftCoefficient/controlSurfaceForce. stallAngleDegrees
  // is the hard stall cutoff (degrees) FlightForces.liftCoefficient clamps angle of attack to;
  // liftSlope is the wing's own per-radian lift-curve slope, with no flat fallback: null means IV's
  // own curve (FlightForces.wingLift), a set value counts as it is; controlSurfaceSlope is the
  // independently-tunable per-radian aileron/elevator/rudder authority slope (previously the same
  // hardcoded constant as liftSlope - see FlightForces's own doc). None of these affect a
  // rotorcraft (stepRotor has no wing/control-surface model to apply them to) or a ground vehicle.
  public Double stallAngleDegrees;
  public Double liftSlope;
  public Double controlSurfaceSlope;
  // MINECRAFT-541: bounded, independent per-axis fixed-wing control AUTHORITY, each a multiplier
  // on top of the existing shared controlSurfaceSlope above (never a replacement for it) -
  // FlightForces.controlSurfaceForce's own callers (PhysicsBridge.stepFlight) scale aileron/
  // elevator/rudder deflection force by controlSurfaceSlope * the matching one of these before
  // applying each axis' own native area and lever arm, so changing one axis's scale never
  // touches the others, native areas, lever arms, or the shared slope baseline. Named after the
  // existing motorized.aileronArea/elevatorArea/rudderArea fields (not roll/pitch/
  // yawAuthorityScale) to stay unambiguous against MINECRAFT-522's rotor-only yawAuthorityScale
  // field above - a distinct Tuning field, not a shared/renamed one. 1.0 (FALLBACK below) is a
  // pure no-op, reproducing the exact prior shared-controlSurfaceSlope-only behavior for an
  // unconfigured vehicle. Fixed-wing stepFlight only; unreachable for a rotorcraft (stepRotor has
  // no aileron/elevator/rudder control-surface model) or a ground/blimp vehicle. Does not affect
  // the existing rudderDeflection-sideslip restoring term's own geometry - only the resulting
  // torque's magnitude, same as controlSurfaceSlope already does.
  public Double aileronAuthorityScale;
  public Double elevatorAuthorityScale;
  public Double rudderAuthorityScale;
  // MINECRAFT-536: bounded fixed-wing parasitic/induced drag tuning, consumed by
  // PhysicsBridge.stepFlight via FlightForces.dragCoefficient. parasiticDragMultiplier scales
  // the existing native-derived parasitic budget (FlightForces.dragCoefficient's own internal
  // Math.max(0.02,motorized.dragCoefficient) floor, unchanged) - 1.0 (FALLBACK) is a pure no-op
  // against that floored native value, same "multiplier against an existing calibrated/native
  // number" shape suspensionSpringMultiplier already established, not a replacement for it.
  // oswaldEfficiency replaces FlightForces' own previously-hardcoded 0.8 induced-drag efficiency
  // constant - see FlightForces.DEFAULT_OSWALD_EFFICIENCY/dragCoefficient's own doc. Review
  // correction: NEITHER field affects a blimp or other no-wing vehicle at all -
  // FlightForces.dragCoefficient's own aspectRatio<=0 branch returns the floored native value
  // completely UNSCALED by parasiticDragMultiplier (and never reaches oswaldEfficiency either) -
  // this ticket's fixed-wing-only scope requires that vehicle's parasitic drag be preserved
  // exactly, not merely still-scaled-by-something. Also unreachable for a rotorcraft (stepRotor
  // has no drag-coefficient model to apply either field to).
  public Double parasiticDragMultiplier;
  public Double oswaldEfficiency;
  // MINECRAFT-542: optional, fixed-wing-only bounded angular-rate damping - see
  // RotorForces.angularDampingTorque's own doc (MINECRAFT-537) for the full dissipative-drag
  // model and the no-reversal/no-free-torque contract REUSED here verbatim via
  // PhysicsBridge.rotorAngularDampingTorque, and PhysicsBridge.stepFlight for how it is ADDED to
  // (never substituted for) the existing aileron/elevator/rudder control torque. 0.0 (FALLBACK
  // below) is the documented off value - RotorForces.angularDampingTorque already returns exactly
  // 0 for a non-positive coefficient, so an unconfigured fixed-wing vehicle's torque is
  // byte-identical to before this ticket. A SEPARATE field from rotorAngularDampingCoefficient
  // (MINECRAFT-537) - deliberately never shared/aliased, so a pack author tuning one vehicle
  // category's damping can never silently affect the other's. Also deliberately independent of
  // stallAngleDegrees/liftSlope/controlSurfaceSlope/parasiticDragMultiplier/oswaldEfficiency
  // above and the MINECRAFT-541 per-axis control-authority fields - this only ever opposes the
  // body's OWN existing angular velocity, never the pilot's control-surface input, so it cannot
  // be mistaken for (or substitute for) autopilot, target attitude, auto-level, or sideslip
  // redesign. Gated in PhysicsBridge.stepFlight on aspectRatio>0 (a real wing present - same
  // "fixed-wing only" gate parasiticDragMultiplier/oswaldEfficiency above already use) AND on
  // !motorized.isBlimp (the authoritative classification, needed IN ADDITION since a blimp
  // definition can itself carry a positive wingArea/wingSpan) - so a blimp's angular motion stays
  // completely unaffected regardless of how it OR its wing geometry are configured. Unreachable
  // for a rotorcraft (stepRotor never reads this field) or a ground/boat vehicle (stepGround
  // never reads it either).
  public Double fixedWingAngularDampingCoefficient;
  // MINECRAFT-509: optional, per-axis override of fixedWingAngularDampingCoefficient immediately
  // above - pitch (about right/lateral), roll (about forward/longitudinal), yaw (about up/
  // vertical), the SAME right/forward/up axis grouping PhysicsBridge.rotorAngularDampingTorque's
  // per-axis assembly already uses and PhysicsBridge.stepFlight's own rollTorque/pitchTorque/
  // yawTorque control-torque assembly already uses - mirrors rotorAngularDampingCoefficientPitch/
  // Roll/Yaw (MINECRAFT-554) exactly, one family later. No FALLBACK entry (same "inherit, don't
  // re-default" shape the rotor trio uses) - null on any one axis means that axis simply inherits
  // the vehicle's own already-resolved fixedWingAngularDampingCoefficient (NOT a separate
  // hardcoded 0.0), so a vehicle that never sets any of these three fields is byte-identical to
  // before this ticket on every axis, and a vehicle that sets only one axis still gets the exact
  // pre-ticket (uniform) coefficient, unchanged, on the other two. Each axis is independently
  // passed through the SAME PhysicsBridge.stepFlight gate (aspectRatio>0 AND !motorized.isBlimp)
  // the base scalar already uses via FlightForces.gatedFixedWingAngularDampingCoefficient, so a
  // blimp's angular motion stays completely unaffected by any of the three regardless of
  // configuration - same reasoning fixedWingAngularDampingCoefficient's own doc gives. Same
  // [0, FlightForces.MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT] bound as
  // fixedWingAngularDampingCoefficient itself (validate() below). Re-read live every tick by
  // PhysicsBridge.stepFlight, same as fixedWingAngularDampingCoefficient - see
  // PhysicsBridge.applyLiveSafeFields. Vehicle-only, like fixedWingAngularDampingCoefficient -
  // rejected at part-override level below (no part-level consumer yet).
  public Double fixedWingAngularDampingCoefficientPitch;
  public Double fixedWingAngularDampingCoefficientRoll;
  public Double fixedWingAngularDampingCoefficientYaw;
  // MINECRAFT-522: rotorcraft-only cyclic/yaw tuning, mirroring RotorForces.cyclicTilt's own
  // bounded-clamp contract and RotorForces.cyclicTorque/yawTorque's new authority-scale overloads
  // - see those methods' own docs. cyclicLimitDegrees bounds how far EACH AXIS (pitch and roll
  // independently, matching the class's prior hardcoded 20-degree clamp exactly) of the disk can
  // be tilted; it is not a combined/total-disk-angle bound - the combined tilt (hypot of both
  // axes) can exceed this number when both axes are near their limit simultaneously, unchanged
  // from the model's original per-axis-clamp behavior (John's review, comment 53751).
  // cyclicAuthorityScale/yawAuthorityScale multiply the already thrust-gated cyclic/yaw torque,
  // never granting unpowered free torque. All three re-read live every tick by
  // PhysicsBridge.stepRotor, same as driveForce/maxSteerDegrees - see
  // PhysicsBridge.applyLiveSafeFields.
  public Double cyclicLimitDegrees;
  public Double cyclicAuthorityScale;
  public Double yawAuthorityScale;
  // MINECRAFT-537: optional, rotorcraft-only bounded angular-rate damping - see
  // RotorForces.angularDampingTorque's own doc for the full dissipative-drag model and the
  // no-reversal/no-free-torque contract, and PhysicsBridge.stepRotor for how it is ADDED to (never
  // substituted for) the existing cyclic/yaw control torque above. 0.0 (FALLBACK below) is the
  // documented off value - RotorForces.angularDampingTorque already returns exactly 0 for a
  // non-positive coefficient, so an unconfigured rotorcraft's torque is byte-identical to before
  // this ticket. Deliberately independent of cyclicLimitDegrees/cyclicAuthorityScale/
  // yawAuthorityScale (MINECRAFT-522) - this only ever opposes the body's OWN existing angular
  // velocity, never the pilot's cyclic/yaw input, so it cannot be mistaken for (or substitute for)
  // auto-level, a hover autopilot, or cyclic response filtering.
  public Double rotorAngularDampingCoefficient;
  // MINECRAFT-554: optional, per-axis override of rotorAngularDampingCoefficient immediately
  // above - pitch (rotation about the body's own right/lateral axis), roll (about forward/
  // longitudinal), yaw (about up/vertical), the SAME right/forward/up axis grouping
  // PhysicsBridge.rotorAngularDampingTorque's own per-axis assembly already uses (MINECRAFT-537)
  // and PhysicsBridge.stepRotor's own pitchTorque/rollTorque/yawTorque cyclic/yaw control-torque
  // assembly already uses - deliberately a DIFFERENT concept from the MINECRAFT-522/541 per-axis
  // CONTROL-authority fields (cyclicLimitDegrees/cyclicAuthorityScale/aileron-elevator-rudder-
  // AuthorityScale): those scale the pilot's own cyclic/yaw input, these only ever oppose the
  // body's OWN existing angular velocity, same "cannot substitute for the pilot's control
  // authority" contract rotorAngularDampingCoefficient itself already documents. No FALLBACK
  // entry (same "inherit, don't re-default" shape suspensionDampingRatioFront/Rear/Compression/
  // Rebound already use) - null on any one axis means that axis simply inherits the vehicle's own
  // already-resolved rotorAngularDampingCoefficient (NOT a separate hardcoded 0.0), so a vehicle
  // that never sets any of these three fields is byte-identical to before this ticket on every
  // axis, and a vehicle that sets only one axis still gets the exact pre-ticket (uniform)
  // coefficient, unchanged, on the other two. Setting all three equal to
  // rotorAngularDampingCoefficient's own resolved value reproduces the EXACT existing uniform
  // damping behavior, vehicle-wide - the required default/equal-value equivalence. Same
  // [0, RotorForces.MAX_ANGULAR_DAMPING_COEFFICIENT] bound as rotorAngularDampingCoefficient
  // itself (validate() below) - a usability/sanity ceiling, not a load-bearing safety bound,
  // same reasoning rotorAngularDampingCoefficient's own doc gives (RotorForces.
  // angularDampingTorque's own no-reversal clamp is unconditionally safe for any finite,
  // non-negative coefficient on any axis). Re-read live every tick by PhysicsBridge.stepRotor,
  // same as rotorAngularDampingCoefficient - see PhysicsBridge.applyLiveSafeFields. Vehicle-only,
  // like rotorAngularDampingCoefficient - rejected at part-override level below (no part-level
  // consumer yet).
  public Double rotorAngularDampingCoefficientPitch;
  public Double rotorAngularDampingCoefficientRoll;
  public Double rotorAngularDampingCoefficientYaw;
  // MINECRAFT-543: optional, rotorcraft-only bounded quadratic (aerodynamic) drag opposing the
  // body's OWN actual linear (translational) velocity - see RotorForces.translationalDragForce's
  // own doc for the full model and the no-reversal/no-free-force contract, and
  // PhysicsBridge.stepRotor for how it is ADDED to (never substituted for) the existing thrust
  // force. This is a MULTIPLIER on a native-geometry-derived force (airDensity*motorized.
  // dragCoefficient*referenceArea, the SAME pieces stepFlight's own parasitic drag already uses -
  // not a raw drag-strength scalar), the same "multiplier against an existing calibrated/native
  // number" shape parasiticDragMultiplier/suspensionSpringMultiplier already establish. 0.0
  // (FALLBACK below) is the documented off value - RotorForces.translationalDragForce already
  // returns an exact-zero vector for a non-positive multiplier, so an unconfigured rotorcraft's
  // force - and therefore handle.applyLinearImpulse - is byte-identical to before this ticket.
  // Deliberately independent of cyclicLimitDegrees/cyclicAuthorityScale/yawAuthorityScale
  // (MINECRAFT-522) and rotorAngularDampingCoefficient (MINECRAFT-537) - this only ever opposes
  // the body's OWN existing linear velocity, never attitude/yaw authority or angular rate.
  public Double rotorAirDragCoefficient;
  // MINECRAFT-520: configurable front/rear SERVICE-brake distribution - 0.0 sends the whole
  // tuning.brakeForce budget to the geometric rear axle group, 1.0 sends it all to the front
  // group, 0.5 is the neutral/even axle split. No FALLBACK entry (like selfRight*/massKg/
  // enabled above, NOT like brakeForce/friction/etc.) - null/unset means "no operator bias
  // configured at all", which PhysicsBridge/BrakeBiasDistribution treats as the exact pre-
  // ticket behavior (plain brakeForce/wheelCount for every wheel), not merely a 0.5 default;
  // see BrakeBiasDistribution's own doc for why an explicit 0.5 is a materially different claim
  // from "unset" on an asymmetric axle-count vehicle. Deliberately independent of the parking
  // brake and the separate analog handbrake - see PhysicsBridge.perWheelBrakeMagnitude's own doc
  // for why those two never get redistributed by this bias.
  public Double brakeBiasFront;
  // MINECRAFT-524: configurable front/rear DRIVE-force distribution, same shape as
  // brakeBiasFront immediately above (same geometric front/rear axle grouping, same
  // conservation, same fallback) but for tuning.driveForce's budget instead of brakeForce's -
  // see DriveBiasDistribution's own doc for the full reasoning, deliberately mirrored field-for-
  // field. 0.0 sends the whole drive budget to the geometric rear axle group, 1.0 sends it all
  // to the front group, 0.5 is the neutral/even axle split. No FALLBACK entry (like
  // brakeBiasFront) - null/unset means "no operator bias configured at all", reproducing the
  // exact pre-ticket behavior (plain driveForce/wheelCount for every wheel), not merely a 0.5
  // default. This is a geometric budget split only - not a differential, not traction control,
  // and not a gear-ratio simulation (see DriveBiasDistribution's own doc).
  public Double driveBiasFront;
  // MINECRAFT-523: optional, per-vehicle dimensionless suspension damping ratio - the critical-
  // damping-ratio multiplier PhysicsBridge.suspensionDamperForShare/suspensionDamper/
  // effectiveMassDamper already apply (2*sqrt(spring*mass)*ratio), previously a hardcoded
  // 0.7 shared by every vehicle. 0.7 (FALLBACK below) reproduces that exact prior constant - a
  // byte-identical default equivalence for every vehicle that never sets this field, same as
  // suspensionTravel/friction/etc. 1.0 is critical damping (fastest non-oscillating settle);
  // below 1.0 (toward the strictly-positive lower bound) is progressively underdamped
  // (oscillates more before settling); above 1.0 (up to the documented upper bound) is
  // progressively overdamped (settles without oscillating, but more sluggishly). Re-read live
  // every tick by PhysicsBridge.stepGround, same as brakeBiasFront - see
  // PhysicsBridge.applyLiveSafeFields. Explicitly shared with the opt-in experimental
  // effective-mass damping candidate (-Ddiv.experimentalEffectiveMassDamping, see
  // PhysicsBridge.effectiveMassDamper's own doc) - when that candidate is active it still uses
  // THIS configured ratio, never a second hardcoded 0.7, so a configured value never silently
  // disappears depending on whether that unrelated experimental candidate happens to be enabled.
  public Double suspensionDampingRatio;
  // MINECRAFT-528: optional, per-vehicle dimensionless suspension SPRING-stiffness multiplier -
  // uniformly scales the calibrated per-wheel spring rate PhysicsBridge.suspensionSpring/
  // suspensionSpringForShare already compute (mass*gravity*loadShare/(travel*.5)), previously
  // never configurable at all. 1.0 (FALLBACK below) reproduces that exact calibrated rate - a
  // byte-identical default equivalence for every vehicle that never sets this field, same shape
  // as suspensionDampingRatio immediately above. UNLIKE suspensionDampingRatio, this is NOT a
  // settling-behavior-only knob: the spring rate itself sets the static ride-height equilibrium
  // (PhysicsBridge.suspensionSpring's own doc - compression balances gravity at exactly
  // travel*.5 for the CALIBRATED rate), so scaling it moves that equilibrium. A multiplier m
  // settles to compression (travel*.5)/m instead: m>1 (stiffer) sits HIGHER (less compression,
  // a harder/sportier ride), m<1 (softer) sits LOWER (more compression, a plusher/softer ride).
  // Review finding: m<=0.5 is not merely "soft" - it is PHYSICALLY UNREACHABLE. Equilibrium
  // (travel*.5)/m must stay strictly below suspensionTravel itself (the hard compression ceiling
  // PhysicsBridge's raycast length and TireForces.suspension's own geometry enforce; damping
  // supplies no static support at zero velocity, so it cannot make up a shortfall at rest) -
  // algebraically (travel*.5)/m < travel reduces to m > 0.5, independent of suspensionTravel's
  // own configured value entirely (the travel cancels out). At or below 0.5 the wheel has no
  // static rest position short of fully bottomed out (zero remaining travel, and strictly below
  // 0.5 the vehicle's real weight permanently exceeds what the spring can ever support at rest,
  // regardless of travel) - rejected here, not merely documented as a caveat. Lower-bounded at
  // a strict 0.5 (never inclusive, same "reject the exact boundary too" reasoning
  // suspensionDampingRatio's own STABILITY_MARGIN uses - 0.5 exactly is already fully bottomed,
  // not a working suspension), capped at 4.0 as a documentable flat ceiling on the stiff end;
  // the REAL stability guard on the stiff end is the travel/damping-ratio-aware cross-field check
  // below (see maxStableSuspensionDampingRatio's own doc, now generalized to take this
  // multiplier too) - scaling the spring raises the per-wheel natural frequency by sqrt(m),
  // which can destabilize Body.stepGround's explicit-damping-term integration exactly the same
  // way an excessive suspensionDampingRatio alone already could, so the two fields share one
  // combined stability check rather than two independent ones that could each pass alone while
  // their combination does not. Re-read live every tick by PhysicsBridge.stepGround, same as
  // suspensionDampingRatio/brakeBiasFront - see PhysicsBridge.applyLiveSafeFields.
  public Double suspensionSpringMultiplier;
  // MINECRAFT-539: optional, per-GEOMETRIC-AXLE overrides of suspensionSpringMultiplier/
  // suspensionDampingRatio immediately above - same geometric front/rear axle grouping
  // AxleToeDistribution/BrakeBiasDistribution/DriveBiasDistribution already use (max-z-within-
  // AXLE_EPSILON is front, every other wheel lumped into rear), consumed by the new
  // AxleSuspensionDistribution helper. No FALLBACK entry (same "no operator override at all"
  // shape as toeFrontDegrees/toeRearDegrees/brakeBiasFront/driveBiasFront above) - null for a
  // given axle means that axle simply INHERITS the vehicle's own already-resolved
  // suspensionSpringMultiplier/suspensionDampingRatio value (NOT a separate hardcoded FALLBACK),
  // so a vehicle that never sets any of these four fields is byte-identical to before this
  // ticket, and a vehicle that sets only one axle's field still gets the exact pre-ticket
  // (uniform) behavior on the OTHER axle. Same bounds as the base fields they override
  // (validate() below), and the SAME ambiguous/multi-axle fallback AxleToeDistribution's own doc
  // documents (ambiguous layout - ignore every axle-specific field, apply the vehicle-wide
  // value to every wheel exactly as before this ticket). Re-read live every tick by
  // PhysicsBridge.stepGround, same as suspensionDampingRatio/suspensionSpringMultiplier - see
  // PhysicsBridge.applyLiveSafeFields.
  public Double suspensionSpringMultiplierFront;
  // Same shape as suspensionSpringMultiplierFront immediately above, for the geometric rear
  // axle group instead.
  public Double suspensionSpringMultiplierRear;
  // Same shape as suspensionSpringMultiplierFront above, overriding suspensionDampingRatio
  // instead of suspensionSpringMultiplier.
  public Double suspensionDampingRatioFront;
  // Same shape as suspensionDampingRatioFront immediately above, for the geometric rear axle
  // group instead.
  public Double suspensionDampingRatioRear;
  // MINECRAFT-551: optional, per-vehicle DIRECTIONAL overrides of suspensionDampingRatio -
  // selected at runtime by the SIGN of the suspension anchor's own actual signed velocity (see
  // TireForces.suspension's 5-arg overload and PhysicsBridge.stepGround's call site), never by
  // compression depth alone. Same dimensionless ratio, same [strictly-positive, 2.0] bound as
  // suspensionDampingRatio (validate() below). No FALLBACK entry (same "inherit, don't re-
  // default" shape suspensionDampingRatioFront/Rear already use) - null means this direction
  // simply inherits whichever per-wheel ratio AxleSuspensionDistribution.dampingRatios already
  // resolved for that wheel (its own axle override if set, else the vehicle-wide
  // suspensionDampingRatio) - so a vehicle that never sets either field is byte-identical to
  // before this ticket, on every wheel, in both directions.
  // <p>Unlike suspensionDampingRatioFront/Rear (which stay scoped to one geometric axle), this
  // pair is intentionally VEHICLE-WIDE and, once set, applies to every wheel in that direction
  // regardless of axle - a configured compression/rebound value always wins over an axle-specific
  // suspensionDampingRatioFront/Rear for that direction (the axle override only still matters as
  // the inherited fallback for the OTHER, unset direction). This is a deliberate, documented
  // precedence choice, not an oversight: a per-axle-AND-per-direction knob (four more fields) is
  // the broader "separate high/low-speed curves"-shaped expansion this ticket's own scope
  // explicitly rules out. Setting suspensionDampingRatioCompression==suspensionDampingRatioRebound
  // to the same value reproduces the EXACT existing symmetric (direction-independent) damping
  // behavior at that value, vehicle-wide - the required default/equal-value equivalence.
  public Double suspensionDampingRatioCompression;
  // Same shape as suspensionDampingRatioCompression immediately above, applied when the
  // suspension anchor's signed velocity indicates the suspension is REBOUNDING/extending
  // (normalSpeed>0) instead of compressing (normalSpeed<0).
  public Double suspensionDampingRatioRebound;
  // MINECRAFT-535: optional, bounded body-local directional multipliers on top of the existing
  // isotropic waterDrag - longitudinal (bow/stern, the hull's own forward axis), lateral
  // (port/starboard), and vertical (heave) each independently scale the SAME quadratic drag
  // model BuoyantForces.apply already computes per float, see Buoyancy.directionalDragForce.
  // Each defaults to 1.0 (FALLBACK below) - a pure no-op multiplier reproducing the exact prior
  // isotropic drag force on that axis, byte-identical for a vehicle that never sets any of these
  // three fields, same "preserved calibrated defaults" shape as lateralGripMultiplier/
  // suspensionSpringMultiplier. Dissipative only (see Buoyancy.directionalDragForce's own doc for
  // why a nonnegative multiplier can never flip an axis's own drag force to push WITH motion
  // instead of against it) - this never adds energy, only varies how much is removed per axis.
  // Re-read live every tick by BuoyantForces.apply, same as waterDrag itself - see
  // PhysicsBridge.applyLiveSafeFields.
  public Double longitudinalWaterDragMultiplier;
  public Double lateralWaterDragMultiplier;
  public Double verticalWaterDragMultiplier;
  // MINECRAFT-533: optional, per-vehicle static toe alignment angle (degrees) for the geometric
  // front/rear axle group (same grouping as brakeBiasFront/driveBiasFront - see
  // AxleToeDistribution's own doc), applied to each wheel's own contact tangent forward/right
  // frame (PhysicsBridge.stepGround's `steer`/`forward`/`right`), mirrored left/right by anchor
  // x-sign so a positive value is toe-IN (converging) and a negative value is toe-OUT
  // (diverging) at THAT axle - never a vehicle-wide concept, unlike maxSteerDegrees. No FALLBACK
  // entry (same shape as brakeBiasFront/driveBiasFront) - null/unset means "no operator toe
  // configured at all" for that axle, which AxleToeDistribution treats as the exact pre-ticket
  // zero-offset behavior, not merely a 0.0 default (a vehicle that never sets either field is
  // byte-identical to before this ticket). Re-read live every tick by PhysicsBridge.stepGround -
  // see PhysicsBridge.applyLiveSafeFields.
  public Double toeFrontDegrees;
  // Same shape as toeFrontDegrees immediately above, for the geometric rear axle group instead.
  public Double toeRearDegrees;
  // MINECRAFT-507: optional, per-vehicle static CAMBER angle (degrees) for the geometric
  // front/rear axle group (same grouping as brakeBiasFront/driveBiasFront/toeFrontDegrees - see
  // AxleCamberDistribution's own doc), consumed as a per-wheel lateral-grip multiplier
  // (cos(radians(angle))) that composes MULTIPLICATIVELY with the existing
  // lateralGripMultiplier/tireLateralGripRatio pipeline right where PhysicsBridge's per-wheel
  // ground-step loop already computes it - never a second independent friction system. Unlike
  // toeFrontDegrees/toeRearDegrees (mirrored left/right by anchor x-sign), a configured axle's
  // multiplier applies UNIFORMLY to every wheel on that axle - this is a deliberately SIMPLIFIED
  // STATIC model (uniform cos(angle) grip reduction, same for both sides of a given axle), NOT a
  // dynamic/asymmetric camber-gain-under-load model and NOT a visual wheel-lean render change
  // (see AxleCamberDistribution's own doc for the full disclaimer). No FALLBACK entry (same shape
  // as toeFrontDegrees/toeRearDegrees) - null/unset means "no operator camber configured at all"
  // for that axle, which AxleCamberDistribution treats as the exact pre-ticket 1.0 (no grip
  // change) no-op, not merely a 0.0-degree default (a vehicle that never sets either field is
  // byte-identical to before this ticket). Re-read live every tick by PhysicsBridge.stepGround -
  // see PhysicsBridge.applyLiveSafeFields.
  public Double camberFrontDegrees;
  // Same shape as camberFrontDegrees immediately above, for the geometric rear axle group instead.
  public Double camberRearDegrees;
  // MINECRAFT-532: opt-in contact-aware axle drive-force sharing - see AxleDriveForceSharing's
  // own doc for the full redistribution reasoning. null/false (the documented default) is a
  // byte-identical no-op: unset reproduces the exact pre-ticket per-wheel drive allocation,
  // same "unset means untouched" shape driveBiasFront/brakeBiasFront already use, not merely a
  // conservative default value. true opts a vehicle INTO redistributing an airborne wheel's own
  // now-unusable drive share to its grounded same-axle wheel(s), weighted by their real measured
  // contact load - never across the front/rear axle boundary. Re-read live every tick by
  // PhysicsBridge.stepGround, same as driveBiasFront - see PhysicsBridge.applyLiveSafeFields.
  public Boolean axleDriveForceSharing;
  // MINECRAFT-540: opt-in geometry-based Ackermann steering - see AckermannSteeringDistribution's
  // own doc for the full bicycle-model geometry. null/false (the documented default) is a
  // byte-identical no-op: unset reproduces the exact pre-ticket uniform per-wheel steer angle,
  // same "unset means untouched" shape axleDriveForceSharing already uses, not merely a
  // conservative default value. true opts a vehicle INTO mirrored inner/outer steer angles for
  // its two turnsWithSteer wheels on a conventional two-axle layout, computed fresh from the
  // same maxSteerDegrees-scaled uniform angle and composed additively with M533 toe exactly as
  // before - never on skid-steer, multi-axle, centered or otherwise ambiguous layouts (an
  // explicit fallback to the unchanged uniform angle, not a crash or a silent wrong answer). Re-
  // read live every tick by PhysicsBridge.stepGround, same as axleDriveForceSharing - see
  // PhysicsBridge.applyLiveSafeFields.
  public Boolean ackermannSteering;
  // MINECRAFT-553: opt-in gear-aware ground drive force - see PhysicsBridge.gearForceScale's own
  // doc for the full native gearRatios/reference-gear reasoning. null/false (the documented
  // default) is a byte-identical no-op: unset reproduces the exact pre-ticket behavior where
  // every forward gear produces the identical drive-force magnitude (only the gear's sign ever
  // changed anything), same "unset means untouched" shape axleDriveForceSharing/ackermannSteering
  // already use, not merely a conservative default value. true opts a vehicle INTO scaling drive
  // force by its current gear's own native ratio magnitude relative to its first forward gear's
  // ratio (so first gear is always unchanged), bounded to PhysicsBridge.MIN_GEAR_FORCE_SCALE/
  // MAX_GEAR_FORCE_SCALE. Re-read live every tick by PhysicsBridge.stepGround, same as
  // ackermannSteering - see PhysicsBridge.applyLiveSafeFields.
  public Boolean gearRatioAware;
  /** Validates only fields this entry actually SET - an omitted (null) field is exactly as
   * valid as a present one; it just means "no operator override at this precedence level",
   * never "zero" or "the documented fallback value" implicitly. */
  public void validate() {
   if (massKg != null && (!Double.isFinite(massKg) || massKg < 50 || massKg > 100000)) throw new IllegalArgumentException("massKg out of range");
   if (suspensionTravel != null && !(suspensionTravel > 0 && suspensionTravel <= 1)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (friction != null && !(friction > 0 && friction <= 3)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-534: strictly positive, same "never zero" reasoning friction's own bound above
   // uses - a zero or negative multiplier is a degenerate tuning value, not a real one. There is
   // no division in the actual composition: PhysicsBridge.tirePartRollingResistance returns this
   // fully-resolved value outright (the part's own override, or else the vehicle's own resolved
   // value unchanged), and PhysicsBridge.stepGround multiplies it directly by the ground
   // surface's own rollingResistanceMultiplier - review correction, PR #30/comment 54071 (an
   // earlier version of this code divided by tuning.rollingResistance here, which silently
   // cancelled a configured vehicle-level value back to 1.0; see this field's own doc above).
   // Capped at 10 to match GroundSurfaceOverrides' own rollingResistanceMultiplier range - a
   // consistent bound across both the ground-surface and tire-part multipliers that compose
   // together.
   if (rollingResistance != null && !(rollingResistance > 0 && rollingResistance <= 10)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (driveForce != null && !(driveForce >= 0 && driveForce <= 100000)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (brakeForce != null && !(brakeForce >= 0 && brakeForce <= 100000)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (maxSteerDegrees != null && !(maxSteerDegrees > 0 && maxSteerDegrees <= 60)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-544: review correction - UNLIKE maxSteerDegrees' own strictly-positive bound,
   // 0.0 is a valid, inclusive lower bound here: a vehicle whose water propellers physically
   // cannot swivel at all (straight thrust only) while its wheels still steer independently
   // through maxSteerDegrees is a real configuration this field must be able to express, not a
   // degenerate one - same "exact 0 is a legitimate extreme" reasoning brakeBiasFront/
   // antiRollStiffness already use. Upper bound stays the documentable 60deg ceiling, same as
   // maxSteerDegrees.
   if (marineSteerDegrees != null && !(marineSteerDegrees >= 0 && marineSteerDegrees <= 60)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (hullFillFactor != null && !(hullFillFactor > 0 && hullFillFactor <= 1)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (waterDrag != null && !(waterDrag >= 0 && waterDrag <= 100000)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (propellerForce != null && !(propellerForce >= 0 && propellerForce <= 100000)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (angularWaterDrag != null && !(angularWaterDrag >= 0 && angularWaterDrag <= 100000)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-535: inclusive 0 (a deliberate, physically sensible extreme - an operator may
   // want an axis with literally no drag, e.g. a keel-less hull sliding sideways with no
   // resistance at all, same "exact 0/1 extremes are normal, not degenerate" reasoning
   // brakeBiasFront/driveBiasFront already use) through a documentable flat 5.0 ceiling (keeps
   // this a tuning knob, not a way to grant an unbounded drag force on one axis - same shape as
   // cyclicAuthorityScale/yawAuthorityScale's own 5x ceiling). Never negative: a negative
   // multiplier would flip Buoyancy.directionalDragForce's sign, turning dissipative drag into a
   // force that pushes WITH motion and adds energy - exactly what this ticket's "no energy
   // addition" requirement forbids.
   if (longitudinalWaterDragMultiplier != null && !(Double.isFinite(longitudinalWaterDragMultiplier) && longitudinalWaterDragMultiplier >= 0 && longitudinalWaterDragMultiplier <= 5)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (lateralWaterDragMultiplier != null && !(Double.isFinite(lateralWaterDragMultiplier) && lateralWaterDragMultiplier >= 0 && lateralWaterDragMultiplier <= 5)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (verticalWaterDragMultiplier != null && !(Double.isFinite(verticalWaterDragMultiplier) && verticalWaterDragMultiplier >= 0 && verticalWaterDragMultiplier <= 5)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (selfRightStrength != null && !(Double.isFinite(selfRightStrength) && selfRightStrength >= 0)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (selfRightDamping != null && !(Double.isFinite(selfRightDamping) && selfRightDamping >= 0)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (selfRightMaxTorque != null && !(Double.isFinite(selfRightMaxTorque) && selfRightMaxTorque >= 0)) throw new IllegalArgumentException("invalid vehicle tuning");
   double hardCap = io.github.brooswitminecraft.div.experimental.SelfRightingAssist.HARD_SAFETY_CAP_DEGREES;
   if (selfRightFadeStartDegrees != null && !(Double.isFinite(selfRightFadeStartDegrees) && selfRightFadeStartDegrees >= 0 && selfRightFadeStartDegrees <= hardCap)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (selfRightFadeEndDegrees != null && !(Double.isFinite(selfRightFadeEndDegrees) && selfRightFadeEndDegrees > (selfRightFadeStartDegrees!=null?selfRightFadeStartDegrees:0) && selfRightFadeEndDegrees <= hardCap)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Strictly between 0 and 1, never 0/1/out-of-range - matches TwoBodyChassis.Config's own
   // constructor validation exactly, checked again here so a malformed config entry fails loudly
   // at load time rather than only when a vehicle actually tries to resolve a two-body config.
   if (upperMassFraction != null && !(Double.isFinite(upperMassFraction) && upperMassFraction > 0 && upperMassFraction < 1)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Load-time bounds only (finite, length > 0, rises >= 0). Whether a given length/rise FITS a
   // vehicle depends on its real collider box, which only exists at Body construction; an entry
   // that doesn't fit is logged there and the vehicle keeps its plain box (see ChassisEndTaper.plan).
   if (chassisEndTaperLength != null && !(Double.isFinite(chassisEndTaperLength) && chassisEndTaperLength > 0 && chassisEndTaperLength <= 64)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (chassisEndTaperFrontRise != null && !(Double.isFinite(chassisEndTaperFrontRise) && chassisEndTaperFrontRise >= 0 && chassisEndTaperFrontRise <= 64)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (chassisEndTaperRearRise != null && !(Double.isFinite(chassisEndTaperRearRise) && chassisEndTaperRearRise >= 0 && chassisEndTaperRearRise <= 64)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (chassisEndTaperUndersideRaise != null && !(Double.isFinite(chassisEndTaperUndersideRaise) && chassisEndTaperUndersideRaise >= 0 && chassisEndTaperUndersideRaise <= 64)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Strictly between 0 (exclusive, never a true zero-lateral-grip vehicle - that would be a
   // physically nonsensical ice-skate tire) and 1 (inclusive - the no-op/unconfigured value).
   // Never above 1: this knob is explicitly for REDUCING lateral grip (John's own "less grip...
   // so it slides"), not for granting more lateral authority than the real friction circle.
   if (lateralGripMultiplier != null && !(Double.isFinite(lateralGripMultiplier) && lateralGripMultiplier > 0 && lateralGripMultiplier <= 1)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Inclusive 0 (the FALLBACK/off value, explicitly valid to set - an operator may want to
   // state "no anti-roll" explicitly rather than merely omit the field) through inclusive 1 (the
   // maximum supported restoring-transfer strength) - see AntiRoll's own doc for why 1 is a real,
   // meaningful upper bound rather than an arbitrary cap. NOT "full equalization" of the pair's
   // loads (review correction, comment 53781) - this amplifies their existing roll-induced
   // difference, and with unequal calibrated rates cannot generally equalize them at any setting.
   if (antiRollStiffness != null && !(Double.isFinite(antiRollStiffness) && antiRollStiffness >= 0 && antiRollStiffness <= 1)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Bounded well short of a literal post-stall simulation (ticket's own "do not claim full
   // post-stall spin/soft-body simulation" constraint): 45deg keeps this a genuine hard stall
   // CAP, never a config path to effectively disabling stall at all.
   if (stallAngleDegrees != null && !(Double.isFinite(stallAngleDegrees) && stallAngleDegrees > 0 && stallAngleDegrees <= 45)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Bounded generously around the thin-airfoil-theory default (2*pi ~= 6.283) - finite, positive,
   // never so large it produces an absurd lift/control force from a tiny angle/deflection.
   if (liftSlope != null && !(Double.isFinite(liftSlope) && liftSlope > 0 && liftSlope <= 10)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (controlSurfaceSlope != null && !(Double.isFinite(controlSurfaceSlope) && controlSurfaceSlope > 0 && controlSurfaceSlope <= 10)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-541 (review correction, comment 54143): capped-at-5x like cyclicAuthorityScale/
   // yawAuthorityScale above, but INCLUSIVE of 0 rather than strictly positive - unlike the
   // rotor fields (which always have cyclicLimitDegrees/disabling the vehicle itself as a
   // separate way to turn off attitude authority entirely), there is no other per-axis knob
   // here, and the ticket's own "test zero/unit/extreme valid values" acceptance requires 0.0 to
   // be a legitimate, explicitly valid way to zero out just ONE axis's authority (e.g. a glider
   // with no rudder authority at all) while leaving the other two, and the shared
   // controlSurfaceSlope baseline, untouched.
   if (aileronAuthorityScale != null && !(Double.isFinite(aileronAuthorityScale) && aileronAuthorityScale >= 0 && aileronAuthorityScale <= 5)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (elevatorAuthorityScale != null && !(Double.isFinite(elevatorAuthorityScale) && elevatorAuthorityScale >= 0 && elevatorAuthorityScale <= 5)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (rudderAuthorityScale != null && !(Double.isFinite(rudderAuthorityScale) && rudderAuthorityScale >= 0 && rudderAuthorityScale <= 5)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-536 review correction: a merely-strictly-positive lower bound (e.g. Double.
   // MIN_VALUE) is not enough - FlightForces.dragCoefficient multiplies the floored native value
   // by this field, and while multiplication alone cannot produce Infinity the way oswaldEfficiency's
   // division below can, a vanishingly tiny legal value is still a physically meaningless
   // "basically zero drag" configuration this knob was never meant to express (an operator who
   // wants that should disable physics/the vehicle instead). 0.1 is a documentable floor kept
   // symmetric with oswaldEfficiency's own real floor immediately below, capped at 5.0 as a
   // documentable ceiling keeping this a tuning knob against the existing native-derived budget,
   // not an unbounded multiplier.
   if (parasiticDragMultiplier != null && !(Double.isFinite(parasiticDragMultiplier) && parasiticDragMultiplier >= 0.1 && parasiticDragMultiplier <= 5.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-536 review correction: a merely-strictly-positive lower bound is NOT enough here -
   // FlightForces.dragCoefficient's induced term divides by Math.PI*aspectRatio*oswaldEfficiency,
   // and a legal tiny value like Double.MIN_VALUE drives that product to a vanishing subnormal
   // (confirmed: ~1.24e-322 for a typical aspectRatio of 8, not exactly zero, but the division
   // still overflows a finite lift-squared numerator to Infinity), producing Infinity drag/force
   // with nonzero lift for any normal fixed wing - the exact "no negative
   // drag/energy addition" and finite-result acceptance intent this ticket requires, violated in
   // the opposite (infinite) direction. 0.5 is a genuine physical floor, not an arbitrary
   // documentable one: real Oswald efficiency for even a poor conventional/strut-braced wing
   // design practically never drops below roughly 0.6-0.7, so 0.5 sits comfortably below every
   // physically sensible real-wing value while still keeping Math.PI*aspectRatio*efficiency
   // bounded well away from the underflow-to-zero region for any sane aspect ratio - capped at
   // the real Oswald-efficiency ceiling, 1.0 (the ideal elliptical lift distribution is the
   // theoretical maximum; no real wing exceeds it).
   if (oswaldEfficiency != null && !(Double.isFinite(oswaldEfficiency) && oswaldEfficiency >= 0.5 && oswaldEfficiency <= 1.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-542: inclusive 0 (the FALLBACK/off value, explicitly valid to set, same reasoning
   // rotorAngularDampingCoefficient's own inclusive-zero bound below uses) through
   // FlightForces.MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT - see that constant's own doc for why
   // this is a usability/sanity ceiling rather than a load-bearing safety bound
   // (RotorForces.angularDampingTorque's own no-reversal clamp, reused verbatim here, is
   // unconditionally safe for any finite, non-negative coefficient). A separate bound from
   // rotorAngularDampingCoefficient's own ceiling, matching that field being a wholly separate,
   // never-shared setting.
   if (fixedWingAngularDampingCoefficient != null && !(Double.isFinite(fixedWingAngularDampingCoefficient) && fixedWingAngularDampingCoefficient >= 0 && fixedWingAngularDampingCoefficient <= FlightForces.MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-509: same inclusive-zero-through-MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT bound
   // as fixedWingAngularDampingCoefficient immediately above, for each of the three per-axis
   // overrides independently - each axis is validated on its own regardless of whether the other
   // axes or the base scalar are set.
   if (fixedWingAngularDampingCoefficientPitch != null && !(Double.isFinite(fixedWingAngularDampingCoefficientPitch) && fixedWingAngularDampingCoefficientPitch >= 0 && fixedWingAngularDampingCoefficientPitch <= FlightForces.MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (fixedWingAngularDampingCoefficientRoll != null && !(Double.isFinite(fixedWingAngularDampingCoefficientRoll) && fixedWingAngularDampingCoefficientRoll >= 0 && fixedWingAngularDampingCoefficientRoll <= FlightForces.MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (fixedWingAngularDampingCoefficientYaw != null && !(Double.isFinite(fixedWingAngularDampingCoefficientYaw) && fixedWingAngularDampingCoefficientYaw >= 0 && fixedWingAngularDampingCoefficientYaw <= FlightForces.MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-522: bounded the same way the class doc on RotorForces.MAX_CYCLIC_LIMIT_DEGREES
   // explains - a real rotor disk cannot be tilted onto its edge, so even an operator-configured
   // limit is capped there, never just "whatever value was typed".
   if (cyclicLimitDegrees != null && !(Double.isFinite(cyclicLimitDegrees) && cyclicLimitDegrees > 0 && cyclicLimitDegrees <= io.github.brooswitminecraft.div.RotorForces.MAX_CYCLIC_LIMIT_DEGREES)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Authority scale multiplies already thrust-gated torque (RotorForces.cyclicTorque/yawTorque) -
   // strictly positive (a zero or negative scale would be a confusing way to disable attitude/yaw
   // authority entirely; that is what cyclicLimitDegrees/disabling the rotorcraft itself is for),
   // capped at 5x to keep this a tuning knob, not a way to grant unbounded attitude/yaw torque.
   if (cyclicAuthorityScale != null && !(Double.isFinite(cyclicAuthorityScale) && cyclicAuthorityScale > 0 && cyclicAuthorityScale <= 5)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (yawAuthorityScale != null && !(Double.isFinite(yawAuthorityScale) && yawAuthorityScale > 0 && yawAuthorityScale <= 5)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-537: inclusive 0 (the FALLBACK/off value, explicitly valid to set, same reasoning
   // antiRollStiffness's own inclusive-zero bound above uses) through
   // RotorForces.MAX_ANGULAR_DAMPING_COEFFICIENT - see that constant's own doc for why this cap is
   // a usability/sanity ceiling rather than a load-bearing safety bound (RotorForces.
   // angularDampingTorque's own no-reversal clamp is unconditionally safe for any finite,
   // non-negative coefficient).
   if (rotorAngularDampingCoefficient != null && !(Double.isFinite(rotorAngularDampingCoefficient) && rotorAngularDampingCoefficient >= 0 && rotorAngularDampingCoefficient <= io.github.brooswitminecraft.div.RotorForces.MAX_ANGULAR_DAMPING_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-554: same inclusive-zero-through-MAX_ANGULAR_DAMPING_COEFFICIENT bound as
   // rotorAngularDampingCoefficient immediately above, for each of the three per-axis overrides
   // independently - each axis is validated on its own regardless of whether the other axes or
   // the base scalar are set.
   if (rotorAngularDampingCoefficientPitch != null && !(Double.isFinite(rotorAngularDampingCoefficientPitch) && rotorAngularDampingCoefficientPitch >= 0 && rotorAngularDampingCoefficientPitch <= io.github.brooswitminecraft.div.RotorForces.MAX_ANGULAR_DAMPING_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (rotorAngularDampingCoefficientRoll != null && !(Double.isFinite(rotorAngularDampingCoefficientRoll) && rotorAngularDampingCoefficientRoll >= 0 && rotorAngularDampingCoefficientRoll <= io.github.brooswitminecraft.div.RotorForces.MAX_ANGULAR_DAMPING_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (rotorAngularDampingCoefficientYaw != null && !(Double.isFinite(rotorAngularDampingCoefficientYaw) && rotorAngularDampingCoefficientYaw >= 0 && rotorAngularDampingCoefficientYaw <= io.github.brooswitminecraft.div.RotorForces.MAX_ANGULAR_DAMPING_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-543: inclusive 0 (the FALLBACK/off value, same reasoning rotorAngularDampingCoefficient's
   // own inclusive-zero bound immediately above uses) through RotorForces.MAX_AIR_DRAG_COEFFICIENT -
   // see that constant's own doc for why this cap is a usability/sanity ceiling rather than a
   // load-bearing safety bound (RotorForces.translationalDragForce's own no-reversal clamp is
   // unconditionally safe for any finite, non-negative coefficient).
   if (rotorAirDragCoefficient != null && !(Double.isFinite(rotorAirDragCoefficient) && rotorAirDragCoefficient >= 0 && rotorAirDragCoefficient <= io.github.brooswitminecraft.div.RotorForces.MAX_AIR_DRAG_COEFFICIENT)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Inclusive at both ends (0.0 all-rear, 1.0 all-front are the documented, legitimate
   // extremes - see BrakeBiasDistributionTest's own front/rear-extreme coverage), unlike
   // lateralGripMultiplier's exclusive-zero: a brake bias of exactly 0 or 1 is a normal,
   // physically sensible configuration (e.g. a rear-brakes-only trike), not a degenerate one.
   if (brakeBiasFront != null && !(Double.isFinite(brakeBiasFront) && brakeBiasFront >= 0 && brakeBiasFront <= 1)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Same inclusive [0,1] shape as brakeBiasFront above, for the same reason: an exact 0 or 1
   // drive bias (e.g. a front-wheel-drive-only or rear-wheel-drive-only configuration) is a
   // normal, physically sensible setting, not a degenerate one.
   if (driveBiasFront != null && !(Double.isFinite(driveBiasFront) && driveBiasFront >= 0 && driveBiasFront <= 1)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Bounded well short of a real steering angle (maxSteerDegrees's own range) - toe is a static
   // alignment trim, not a second steering input; +-20deg is already far beyond any real-world
   // toe setting (typically under a few degrees) while still leaving room for exaggerated/arcade
   // tuning. Inclusive of 0 and of either sign (toe-out is a normal, legitimate setting, not a
   // degenerate one) - same "both signed extremes are real configurations" reasoning
   // suspensionDampingRatio/brakeBiasFront's own bounds use.
   if (toeFrontDegrees != null && !(Double.isFinite(toeFrontDegrees) && toeFrontDegrees >= -20 && toeFrontDegrees <= 20)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (toeRearDegrees != null && !(Double.isFinite(toeRearDegrees) && toeRearDegrees >= -20 && toeRearDegrees <= 20)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Bounded well short of toe's own +-20deg range - unlike toe (a steering-angle-shaped trim),
   // camber is a pure grip multiplier, and +-10deg is already representative of extreme real-
   // world static camber (a typical street alignment sits under 1-2deg; dedicated track/drift
   // setups can reach several degrees - 10 comfortably covers even deliberately exaggerated/
   // arcade tuning without approaching the physically-meaningless territory a wider bound would).
   // Inclusive of 0 and of either sign (this class takes no position on which sign means "leaning
   // in" vs "leaning out" - see AxleCamberDistribution's own doc) - same "both signed extremes are
   // real configurations" reasoning toeFrontDegrees/suspensionDampingRatio's own bounds use.
   if (camberFrontDegrees != null && !(Double.isFinite(camberFrontDegrees) && camberFrontDegrees >= -10 && camberFrontDegrees <= 10)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (camberRearDegrees != null && !(Double.isFinite(camberRearDegrees) && camberRearDegrees >= -10 && camberRearDegrees <= 10)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Strictly positive (a zero or negative ratio is an undamped or energy-adding oscillator -
   // never a sensible suspension, and not what "configurable damping" is meant to permit; a
   // vehicle that truly wants no settling behavior should disable physics for it instead, the
   // same reasoning cyclicAuthorityScale/yawAuthorityScale's own strictly-positive bound above
   // uses), hard-capped at 2.0 - never exceedable regardless of travel, a documentable ceiling
   // even though (see maxStableSuspensionDampingRatio's own doc) it is NOT provably stable for
   // every travel on its own; the real, travel-dependent bound below is what actually guards
   // stability.
   if (suspensionDampingRatio != null && !(Double.isFinite(suspensionDampingRatio) && suspensionDampingRatio > 0 && suspensionDampingRatio <= 2.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Review finding: strictly positive is not enough - a multiplier at or below 0.5 is
   // physically unreachable at rest regardless of suspensionTravel (see suspensionSpringMultiplier's
   // own doc for the full "(travel*.5)/m < travel reduces to m > 0.5, travel cancels out"
   // derivation), so the lower bound is a strict 0.5 (the exact boundary itself is already fully
   // bottomed out, not a working suspension - rejected too, same "reject the exact boundary"
   // reasoning suspensionDampingRatio's own STABILITY_MARGIN uses), flat-capped at 4.0 on the
   // stiff end as a documentable ceiling - the real stiff-end stability guard is the combined
   // cross-field check below, not this flat range alone.
   if (suspensionSpringMultiplier != null && !(Double.isFinite(suspensionSpringMultiplier) && suspensionSpringMultiplier > 0.5 && suspensionSpringMultiplier <= 4.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-539: same bounds as suspensionDampingRatio/suspensionSpringMultiplier above -
   // an axle-specific override is still the same dimensionless ratio/multiplier, just scoped to
   // one geometric axle instead of the whole vehicle, so it is rejected by the exact same rule.
   if (suspensionDampingRatioFront != null && !(Double.isFinite(suspensionDampingRatioFront) && suspensionDampingRatioFront > 0 && suspensionDampingRatioFront <= 2.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (suspensionDampingRatioRear != null && !(Double.isFinite(suspensionDampingRatioRear) && suspensionDampingRatioRear > 0 && suspensionDampingRatioRear <= 2.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   // MINECRAFT-551: same bounds as suspensionDampingRatio above - a directional override is
   // still the same dimensionless ratio, just selected by anchor-velocity sign instead of applied
   // uniformly.
   if (suspensionDampingRatioCompression != null && !(Double.isFinite(suspensionDampingRatioCompression) && suspensionDampingRatioCompression > 0 && suspensionDampingRatioCompression <= 2.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (suspensionDampingRatioRebound != null && !(Double.isFinite(suspensionDampingRatioRebound) && suspensionDampingRatioRebound > 0 && suspensionDampingRatioRebound <= 2.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (suspensionSpringMultiplierFront != null && !(Double.isFinite(suspensionSpringMultiplierFront) && suspensionSpringMultiplierFront > 0.5 && suspensionSpringMultiplierFront <= 4.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   if (suspensionSpringMultiplierRear != null && !(Double.isFinite(suspensionSpringMultiplierRear) && suspensionSpringMultiplierRear > 0.5 && suspensionSpringMultiplierRear <= 4.0)) throw new IllegalArgumentException("invalid vehicle tuning");
   // Review finding (comments 53839/53840): the flat 2.0 ceiling above only proves stable at
   // this project's documented default suspensionTravel (0.3) - Body.stepGround's own explicit-
   // damping-term integration has a REAL, travel-dependent stability bound (confirmed against an
   // independent settling sweep reproducing the reviewer's own numbers exactly: ratio 2.0 at
   // travel 0.2 settles into a sustained .0807-.0991 chatter against a .10 target, never
   // converging), so a flat ratio cap alone cannot bound it across suspensionTravel's own already-
   // validated (0,1] range. Reject whenever the CONFIGURED pair would already be unstable, using
   // this same entry's own suspensionTravel if set, else the documented flat fallback (0.3) as the
   // conservative assumed travel - see maxStableSuspensionDampingRatio's own doc for the formula
   // and its one remaining (pre-existing, out-of-scope) assumption.
   //
   // Review finding (comment 53844): the underlying linearized stability condition is a STRICT
   // inequality - AT the computed bound exactly, the integration's characteristic root sits at
   // magnitude exactly 1, which is a sustained, non-decaying oscillation (confirmed by an
   // independent sweep at travel 0.2's own exact bound, 1.7758240724699157: a constant
   // .093125/.106875 alternation around the .1 target, never converging), not the "still
   // stable" a non-strict `>` comparison alone would wrongly accept. STABILITY_MARGIN applies a
   // modest (0.5%) safety factor below the computed bound - confirmed by the same sweep to
   // actually converge - so this check rejects the exact boundary too, not only values past it.
   // MINECRAFT-528: this check now also triggers whenever suspensionSpringMultiplier alone is
   // configured (suspensionDampingRatio left null/default) - scaling the spring raises the same
   // per-wheel natural frequency the ratio-only check below is written against (see
   // maxStableSuspensionDampingRatio's own doc, now generalized to take the multiplier too), so
   // a configured multiplier can destabilize the UNCONFIGURED 0.7 default ratio exactly the way
   // an excessive configured ratio alone already could against the unconfigured 1.0 multiplier.
   // Both fields default to their own FALLBACK (never to "skip the check") whenever only one is
   // actually set, so this is a true combined check, not two independent ones that could each
   // pass alone while their actual configured combination does not.
   if (suspensionDampingRatio != null || suspensionSpringMultiplier != null
     || suspensionDampingRatioFront != null || suspensionDampingRatioRear != null
     || suspensionSpringMultiplierFront != null || suspensionSpringMultiplierRear != null
     || suspensionDampingRatioCompression != null || suspensionDampingRatioRebound != null) {
    double travelForStabilityCheck = suspensionTravel != null ? suspensionTravel : FALLBACK.suspensionTravel;
    double baseRatio = suspensionDampingRatio != null ? suspensionDampingRatio : FALLBACK.suspensionDampingRatio;
    double baseMultiplier = suspensionSpringMultiplier != null ? suspensionSpringMultiplier : FALLBACK.suspensionSpringMultiplier;
    if (baseRatio > maxStableSuspensionDampingRatio(travelForStabilityCheck, baseMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
    // MINECRAFT-539: the vehicle-wide check above alone is not enough once an axle can override
    // either field independently - EACH axle's own EFFECTIVE ratio/multiplier (its own override
    // if set, else falling through to the vehicle-wide value above, the exact same inheritance
    // resolveFields/AxleSuspensionDistribution apply at runtime) must itself stay within
    // maxStableSuspensionDampingRatio, since Body.stepGround's per-wheel integration is run
    // against whichever ratio/multiplier that wheel's own axle actually resolves to - a front
    // axle configured with a destabilizing ratio must be rejected even if the vehicle-wide/rear
    // value alone would pass.
    double frontRatio = suspensionDampingRatioFront != null ? suspensionDampingRatioFront : baseRatio;
    double frontMultiplier = suspensionSpringMultiplierFront != null ? suspensionSpringMultiplierFront : baseMultiplier;
    if (frontRatio > maxStableSuspensionDampingRatio(travelForStabilityCheck, frontMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
    double rearRatio = suspensionDampingRatioRear != null ? suspensionDampingRatioRear : baseRatio;
    double rearMultiplier = suspensionSpringMultiplierRear != null ? suspensionSpringMultiplierRear : baseMultiplier;
    if (rearRatio > maxStableSuspensionDampingRatio(travelForStabilityCheck, rearMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
    // MINECRAFT-551: suspensionDampingRatioCompression/Rebound are VEHICLE-WIDE (see their own
    // doc) - once set, either one applies to every wheel in that direction regardless of axle, so
    // it must be checked against EVERY axle's own effective spring multiplier (base/front/rear),
    // not only the vehicle-wide one, since Body.stepGround's per-wheel integration runs against
    // that wheel's own axle-resolved spring rate. When unset, the directional value simply
    // inherits the already-checked base/frontRatio/rearRatio above, so no new check is needed for
    // that direction.
    if (suspensionDampingRatioCompression != null) {
     if (suspensionDampingRatioCompression > maxStableSuspensionDampingRatio(travelForStabilityCheck, baseMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
     if (suspensionDampingRatioCompression > maxStableSuspensionDampingRatio(travelForStabilityCheck, frontMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
     if (suspensionDampingRatioCompression > maxStableSuspensionDampingRatio(travelForStabilityCheck, rearMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
    }
    if (suspensionDampingRatioRebound != null) {
     if (suspensionDampingRatioRebound > maxStableSuspensionDampingRatio(travelForStabilityCheck, baseMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
     if (suspensionDampingRatioRebound > maxStableSuspensionDampingRatio(travelForStabilityCheck, frontMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
     if (suspensionDampingRatioRebound > maxStableSuspensionDampingRatio(travelForStabilityCheck, rearMultiplier)*STABILITY_MARGIN) throw new IllegalArgumentException("invalid vehicle tuning");
    }
   }
  }
  /** See the {@code suspensionDampingRatio} cross-field check in {@link #validate()} - a modest
   * safety factor applied to {@link #maxStableSuspensionDampingRatio} so the exact computed
   * boundary (a sustained non-decaying oscillation, confirmed by sweep - not actually stable
   * despite satisfying a naive non-strict {@code <=} comparison) is rejected too, not merely
   * values past it. */
  private static final double STABILITY_MARGIN = 0.995;
  /**
   * MINECRAFT-523 review (comments 53839/53840): the largest {@code suspensionDampingRatio}
   * that stays numerically stable at a given {@code suspensionTravel}, under {@code
   * Body.stepGround}'s own explicit-damping-term semi-implicit Euler integration at this
   * project's fixed {@link PhysicsBridge#DT}. Derived from the per-wheel natural frequency
   * {@code omega = sqrt(2*gravity/travel)} (mass/loadShare cancel out of the stability term
   * entirely - confirmed algebraically and by sweep) and the reviewer's own linearized stability
   * condition {@code (DT*omega)^2 + 4*ratio*DT*omega < 4}, solved for {@code ratio}:
   * {@code ratio < (4 - (DT*omega)^2) / (4*DT*omega)}. A {@code travel} small enough that even
   * {@code DT*omega >= 2} (so the spring term ALONE already exceeds the stability budget, before
   * any damping at all) returns {@code 0} - meaning no positive ratio is stable there; that is a
   * pre-existing property of {@code suspensionTravel}'s own already-validated {@code (0,1]} range
   * (an extremely small configured travel destabilizes even the unconfigured {@code 0.7} default),
   * not something introduced by this field, and this ticket does not attempt to fix it.
   * <p>Uses this project's own documented default gravity (the Sable {@code DimensionPhysics.
   * DEFAULT_GRAVITY} magnitude, 11 - see {@link PhysicsBridge#suspensionSpring}'s own doc) as a
   * conservative standard assumption, since gravity is a live per-dimension physics property,
   * never a {@code Tuning} field this validator can see - an unusually high dimension-configured
   * gravity could still destabilize a configuration this check accepts, exactly the same
   * pre-existing, out-of-{@code Tuning}-scope limitation every other hardcoded physics default in
   * this class (spring/damper calibration included) already carries.
   * <p>MINECRAFT-528: generalized to also take a configured {@code springMultiplier} - the per-
   * wheel spring rate {@code PhysicsBridge.suspensionSpringForShare}/{@code suspensionSpring}
   * compute is now scaled by that multiplier before the damper formula ever sees it, so the
   * natural frequency this method is already written against becomes {@code omega =
   * sqrt(2*gravity*springMultiplier/travel)} - still with mass/loadShare cancelling out of the
   * stability term entirely (the multiplier scales spring only, not mass or loadShare, so the
   * same cancellation argument applies unchanged). At {@code springMultiplier==1.0} this is
   * algebraically IDENTICAL to the original fixed-multiplier formula - the exact "preserved
   * calibrated defaults" equivalence this ticket requires for a vehicle that never configures
   * {@code suspensionSpringMultiplier}.
   */
  private static double maxStableSuspensionDampingRatio(double travel, double springMultiplier) {
   double gravity = 11.0;
   double omega = Math.sqrt(2*gravity*springMultiplier/travel);
   double dtOmega = PhysicsBridge.DT*omega;
   double headroom = 4 - dtOmega*dtOmega;
   if (headroom <= 0) return 0;
   return headroom/(4*dtOmega);
  }
  /**
   * Review finding (ticket 53518/MINECRAFT-505, self-review 53556/PR comment 6854012663):
   * "narrow the accepted part schema/docs to only supported attributes" - a {@code parts} entry
   * may ONLY set {@code driveForce}, {@code friction}, (MINECRAFT-534) {@code rollingResistance},
   * or (MINECRAFT-552) {@code lateralGripMultiplier} (plus {@code extends}, which is structural,
   * not itself a tuning field) today, since those are the four fields
   * {@link io.github.brooswitminecraft.div.PhysicsBridge#enginePartDriveForce}/{@link
   * io.github.brooswitminecraft.div.PhysicsBridge#tirePartFriction}/{@link
   * io.github.brooswitminecraft.div.PhysicsBridge#tirePartRollingResistance}/{@link
   * io.github.brooswitminecraft.div.PhysicsBridge#tirePartLateralGripMultiplier} actually consume.
   * {@code friction} was added by MINECRAFT-529 (installed tire-specific grip overrides) - an
   * installed ground-device/tire part's own {@code friction} REPLACES (never multiplies) the
   * vehicle's resolved {@code friction} for that one wheel's contact only, same "complete
   * replacement, not a modifier" precedence {@code driveForce} already established for engine
   * parts; see {@code PhysicsBridge.tirePartFriction}'s own doc for the full composition.
   * {@code rollingResistance} was added by MINECRAFT-534 (installed-tire rolling-resistance
   * overrides), same replace-not-multiply precedence - see {@code
   * PhysicsBridge.tirePartRollingResistance}'s own doc. {@code lateralGripMultiplier} was added by
   * MINECRAFT-552 (installed-tire lateral-grip overrides), same exact replace-not-multiply
   * precedence applied to ONLY this one contacted tire's lateral friction-ellipse semi-axis - see
   * {@code PhysicsBridge.tirePartLateralGripMultiplier}'s own doc; the longitudinal semi-axis
   * (drive/brake authority) is untouched by this field, same as the vehicle-level field's own
   * documented lateral-only scope. Every other field - {@code brakeForce}/{@code
   * maxSteerDegrees}/{@code waterDrag}/{@code propellerForce}/{@code massKg}/{@code
   * hullFillFactor}/{@code upperMassFraction}/every {@code selfRight*}/{@code enabled} - has no
   * part-level consumer, so a part entry that sets one would silently do nothing; this fails
   * loudly at load/reload instead, the same as an out-of-range value already does, rather than
   * accepting a config an operator would reasonably expect to have an effect. Called on the
   * MERGED (post-{@code extends}) entry, same as {@link #validate} already is for every {@code
   * parts} entry in {@link Overrides#readAndValidate} - a part inheriting an unsupported field
   * from a template is exactly as rejected as setting it directly; a part that inherits {@code
   * friction}/{@code rollingResistance}/{@code lateralGripMultiplier} from a template is exactly
   * as ACCEPTED as setting it directly.
   */
  void validateSupportedForPart() {
   if (enabled != null) throw new IllegalArgumentException("part overrides do not support 'enabled' (vehicle-only concept)");
   if (massKg != null) throw new IllegalArgumentException("part overrides do not support 'massKg' (no part-level consumer yet)");
   if (suspensionTravel != null) throw new IllegalArgumentException("part overrides do not support 'suspensionTravel' (no part-level consumer yet)");
   // MINECRAFT-529: friction is now a supported part-level field (installed tire-specific grip
   // overrides) - see PhysicsBridge.tirePartFriction. Bounds are still exactly validate()'s
   // existing friction>0 && friction<=3 check above (run on this same merged entry by
   // Overrides.validateConfig right after this method), no new/different bound was introduced.
   // MINECRAFT-534: rollingResistance is likewise a supported part-level field (installed tire
   // rolling-resistance overrides) - see PhysicsBridge.tirePartRollingResistance. Bounds are
   // still exactly validate()'s own rollingResistance>0 && rollingResistance<=10 check above.
   if (brakeForce != null) throw new IllegalArgumentException("part overrides do not support 'brakeForce' (no part-level consumer yet)");
   if (maxSteerDegrees != null) throw new IllegalArgumentException("part overrides do not support 'maxSteerDegrees' (no part-level consumer yet)");
   if (marineSteerDegrees != null) throw new IllegalArgumentException("part overrides do not support 'marineSteerDegrees' (vehicle-only concept - no part-level consumer yet)");
   if (hullFillFactor != null) throw new IllegalArgumentException("part overrides do not support 'hullFillFactor' (no part-level consumer yet)");
   if (waterDrag != null) throw new IllegalArgumentException("part overrides do not support 'waterDrag' (no part-level consumer yet)");
   if (propellerForce != null) throw new IllegalArgumentException("part overrides do not support 'propellerForce' (no part-level consumer yet)");
   if (angularWaterDrag != null) throw new IllegalArgumentException("part overrides do not support 'angularWaterDrag' (no part-level consumer yet)");
   if (longitudinalWaterDragMultiplier != null) throw new IllegalArgumentException("part overrides do not support 'longitudinalWaterDragMultiplier' (no part-level consumer yet)");
   if (lateralWaterDragMultiplier != null) throw new IllegalArgumentException("part overrides do not support 'lateralWaterDragMultiplier' (no part-level consumer yet)");
   if (verticalWaterDragMultiplier != null) throw new IllegalArgumentException("part overrides do not support 'verticalWaterDragMultiplier' (no part-level consumer yet)");
   if (selfRightStrength != null || selfRightDamping != null || selfRightMaxTorque != null
     || selfRightFadeStartDegrees != null || selfRightFadeEndDegrees != null)
    throw new IllegalArgumentException("part overrides do not support selfRight* fields (no part-level consumer yet)");
   if (upperMassFraction != null) throw new IllegalArgumentException("part overrides do not support 'upperMassFraction' (no part-level consumer yet)");
   if (chassisEndTaperLength != null || chassisEndTaperFrontRise != null || chassisEndTaperRearRise != null || chassisEndTaperUndersideRaise != null)
    throw new IllegalArgumentException("part overrides do not support chassisEndTaper* fields (vehicle-only concept)");
   // MINECRAFT-552: lateralGripMultiplier is now a supported part-level field (installed-tire
   // lateral-grip overrides) - see PhysicsBridge.tirePartLateralGripMultiplier. Bounds are still
   // exactly validate()'s own existing lateralGripMultiplier>0 && lateralGripMultiplier<=1 check
   // above, no new/different bound was introduced.
   if (antiRollStiffness != null) throw new IllegalArgumentException("part overrides do not support 'antiRollStiffness' (no part-level consumer yet)");
   if (stallAngleDegrees != null) throw new IllegalArgumentException("part overrides do not support 'stallAngleDegrees' (no part-level consumer yet)");
   if (liftSlope != null) throw new IllegalArgumentException("part overrides do not support 'liftSlope' (no part-level consumer yet)");
   if (controlSurfaceSlope != null) throw new IllegalArgumentException("part overrides do not support 'controlSurfaceSlope' (no part-level consumer yet)");
   if (aileronAuthorityScale != null) throw new IllegalArgumentException("part overrides do not support 'aileronAuthorityScale' (no part-level consumer yet)");
   if (elevatorAuthorityScale != null) throw new IllegalArgumentException("part overrides do not support 'elevatorAuthorityScale' (no part-level consumer yet)");
   if (rudderAuthorityScale != null) throw new IllegalArgumentException("part overrides do not support 'rudderAuthorityScale' (no part-level consumer yet)");
   if (parasiticDragMultiplier != null) throw new IllegalArgumentException("part overrides do not support 'parasiticDragMultiplier' (no part-level consumer yet)");
   if (oswaldEfficiency != null) throw new IllegalArgumentException("part overrides do not support 'oswaldEfficiency' (no part-level consumer yet)");
   if (fixedWingAngularDampingCoefficient != null) throw new IllegalArgumentException("part overrides do not support 'fixedWingAngularDampingCoefficient' (vehicle-only concept - no part-level consumer yet)");
   if (fixedWingAngularDampingCoefficientPitch != null) throw new IllegalArgumentException("part overrides do not support 'fixedWingAngularDampingCoefficientPitch' (vehicle-only concept - no part-level consumer yet)");
   if (fixedWingAngularDampingCoefficientRoll != null) throw new IllegalArgumentException("part overrides do not support 'fixedWingAngularDampingCoefficientRoll' (vehicle-only concept - no part-level consumer yet)");
   if (fixedWingAngularDampingCoefficientYaw != null) throw new IllegalArgumentException("part overrides do not support 'fixedWingAngularDampingCoefficientYaw' (vehicle-only concept - no part-level consumer yet)");
   if (cyclicLimitDegrees != null) throw new IllegalArgumentException("part overrides do not support 'cyclicLimitDegrees' (no part-level consumer yet)");
   if (cyclicAuthorityScale != null) throw new IllegalArgumentException("part overrides do not support 'cyclicAuthorityScale' (no part-level consumer yet)");
   if (yawAuthorityScale != null) throw new IllegalArgumentException("part overrides do not support 'yawAuthorityScale' (no part-level consumer yet)");
   if (rotorAngularDampingCoefficient != null) throw new IllegalArgumentException("part overrides do not support 'rotorAngularDampingCoefficient' (vehicle-only concept - no part-level consumer yet)");
   if (rotorAngularDampingCoefficientPitch != null) throw new IllegalArgumentException("part overrides do not support 'rotorAngularDampingCoefficientPitch' (vehicle-only concept - no part-level consumer yet)");
   if (rotorAngularDampingCoefficientRoll != null) throw new IllegalArgumentException("part overrides do not support 'rotorAngularDampingCoefficientRoll' (vehicle-only concept - no part-level consumer yet)");
   if (rotorAngularDampingCoefficientYaw != null) throw new IllegalArgumentException("part overrides do not support 'rotorAngularDampingCoefficientYaw' (vehicle-only concept - no part-level consumer yet)");
   if (rotorAirDragCoefficient != null) throw new IllegalArgumentException("part overrides do not support 'rotorAirDragCoefficient' (vehicle-only concept - no part-level consumer yet)");
   if (brakeBiasFront != null) throw new IllegalArgumentException("part overrides do not support 'brakeBiasFront' (vehicle-only concept - a part has no own axle position)");
   if (driveBiasFront != null) throw new IllegalArgumentException("part overrides do not support 'driveBiasFront' (vehicle-only concept - a part has no own axle position)");
   if (suspensionDampingRatio != null) throw new IllegalArgumentException("part overrides do not support 'suspensionDampingRatio' (no part-level consumer yet)");
   if (suspensionSpringMultiplier != null) throw new IllegalArgumentException("part overrides do not support 'suspensionSpringMultiplier' (vehicle-only concept - no part-level consumer yet)");
   if (suspensionDampingRatioFront != null) throw new IllegalArgumentException("part overrides do not support 'suspensionDampingRatioFront' (vehicle-only concept - a part has no own axle position)");
   if (suspensionDampingRatioRear != null) throw new IllegalArgumentException("part overrides do not support 'suspensionDampingRatioRear' (vehicle-only concept - a part has no own axle position)");
   if (suspensionDampingRatioCompression != null) throw new IllegalArgumentException("part overrides do not support 'suspensionDampingRatioCompression' (vehicle-only concept - no part-level consumer yet)");
   if (suspensionDampingRatioRebound != null) throw new IllegalArgumentException("part overrides do not support 'suspensionDampingRatioRebound' (vehicle-only concept - no part-level consumer yet)");
   if (suspensionSpringMultiplierFront != null) throw new IllegalArgumentException("part overrides do not support 'suspensionSpringMultiplierFront' (vehicle-only concept - a part has no own axle position)");
   if (suspensionSpringMultiplierRear != null) throw new IllegalArgumentException("part overrides do not support 'suspensionSpringMultiplierRear' (vehicle-only concept - a part has no own axle position)");
   if (toeFrontDegrees != null) throw new IllegalArgumentException("part overrides do not support 'toeFrontDegrees' (vehicle-only concept - a part has no own axle position)");
   if (toeRearDegrees != null) throw new IllegalArgumentException("part overrides do not support 'toeRearDegrees' (vehicle-only concept - a part has no own axle position)");
   if (camberFrontDegrees != null) throw new IllegalArgumentException("part overrides do not support 'camberFrontDegrees' (vehicle-only concept - a part has no own axle position)");
   if (camberRearDegrees != null) throw new IllegalArgumentException("part overrides do not support 'camberRearDegrees' (vehicle-only concept - a part has no own axle position)");
   if (axleDriveForceSharing != null) throw new IllegalArgumentException("part overrides do not support 'axleDriveForceSharing' (vehicle-only concept - a part has no own axle position)");
   if (ackermannSteering != null) throw new IllegalArgumentException("part overrides do not support 'ackermannSteering' (vehicle-only concept - a part has no own axle position)");
   if (gearRatioAware != null) throw new IllegalArgumentException("part overrides do not support 'gearRatioAware' (vehicle-only concept for this ticket - no part-level consumer yet)");
  }
 }
 /** Documented fallback for every field, used only once every higher precedence level (operator
  * override, pack DIV metadata, IV-adapted native value, physically-derived value) has nothing
  * to say - the bottom of the chain, never the implicit result of an omitted field on its own.
  * Values/units/provenance unchanged from the shared numbers this ticket's physics work has
  * always used: driveForce 8000N, brakeForce 12000N, suspensionTravel 0.3m, friction mu=1.0
  * (dimensionless), maxSteerDegrees 30deg, hullFillFactor 0.5 (dimensionless), waterDrag 400
  * (solver-internal units), propellerForce 6000N. MINECRAFT-521: stallAngleDegrees/
  * controlSurfaceSlope fall back to {@link FlightForces}'s own DEFAULT_* constants - the exact
  * values that class previously hardcoded, and
  * liftSlope has none (IV's own lift curve then counts). MINECRAFT-522: cyclicLimitDegrees 20deg and
  * cyclicAuthorityScale/yawAuthorityScale 1.0 (unit scaling) reproduce RotorForces' own prior
  * hardcoded constant/behavior exactly - see that class's doc. MINECRAFT-536:
  * parasiticDragMultiplier 1.0 is a pure no-op against the existing native-derived parasitic
  * budget; oswaldEfficiency falls back to {@link FlightForces#DEFAULT_OSWALD_EFFICIENCY} (0.8),
  * the exact value that class previously hardcoded - an unconfigured fixed-wing vehicle's drag
  * is byte-identical to before this ticket. MINECRAFT-544: marineSteerDegrees deliberately has NO
  * entry here (same "no flat fallback" shape as brakeBiasFront/toeFrontDegrees) - its own
  * fallback, this same resolved entry's maxSteerDegrees, is vehicle-instance-dependent whenever
  * maxSteerDegrees itself comes from pack/native/physically-derived data rather than this flat
  * 30deg, so it cannot be a single constant here; see resolveFields' own marineSteerDegrees line. */
 private static final Tuning FALLBACK = new Tuning();
 static {
  FALLBACK.suspensionTravel=0.3; FALLBACK.friction=1.0; FALLBACK.driveForce=8000.0; FALLBACK.brakeForce=12000.0;
  // MINECRAFT-534: 1.0 is a pure no-op multiplier against the ground-surface
  // rollingResistanceMultiplier - an unconfigured vehicle/tire-part rolls byte-identically to
  // before this ticket.
  FALLBACK.rollingResistance=1.0;
  FALLBACK.maxSteerDegrees=30.0; FALLBACK.hullFillFactor=0.5; FALLBACK.waterDrag=400.0; FALLBACK.propellerForce=6000.0;
  FALLBACK.upperMassFraction=0.5;
  FALLBACK.lateralGripMultiplier=1.0;
  FALLBACK.angularWaterDrag=0.0;
  // No antiRollStiffness here: without a set value the vehicle's own width and height decide, see
  // AntiRoll#derivedStiffness. It comes to exactly 0 for every wide enough vehicle.
  FALLBACK.stallAngleDegrees=FlightForces.DEFAULT_STALL_ANGLE_DEGREES;
  // No liftSlope here: without a set value the wing has IV's own lift curve, see FlightForces#wingLift.
  FALLBACK.controlSurfaceSlope=FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE;
  // MINECRAFT-541: 1.0 on every axis is a pure no-op multiplier against the existing shared
  // controlSurfaceSlope-derived force - an unconfigured fixed-wing vehicle's roll/pitch/yaw
  // control torque stays byte-identical to before this ticket.
  FALLBACK.aileronAuthorityScale=1.0;
  FALLBACK.elevatorAuthorityScale=1.0;
  FALLBACK.rudderAuthorityScale=1.0;
  FALLBACK.cyclicLimitDegrees=20.0;
  FALLBACK.cyclicAuthorityScale=1.0;
  FALLBACK.yawAuthorityScale=1.0;
  // MINECRAFT-537: 0.0 is a true no-op - RotorForces.angularDampingTorque returns exactly 0 for a
  // non-positive coefficient - so an unconfigured rotorcraft's torque is byte-identical to before
  // this ticket (there was no prior angular-rate damping term at all to preserve, unlike
  // cyclicLimitDegrees/cyclicAuthorityScale/yawAuthorityScale above, which preserve a prior
  // non-zero hardcoded behavior).
  FALLBACK.rotorAngularDampingCoefficient=0.0;
  FALLBACK.rotorAirDragCoefficient=0.0;
  // MINECRAFT-523: the exact ratio PhysicsBridge.suspensionDamper/suspensionDamperForShare/
  // effectiveMassDamper previously hardcoded - an unconfigured vehicle settles byte-identically
  // to before this ticket.
  FALLBACK.suspensionDampingRatio=0.7;
  // MINECRAFT-528: 1.0 is a pure no-op multiplier against the calibrated spring rate - an
  // unconfigured vehicle's spring (and therefore ride-height equilibrium) stays byte-identical
  // to before this ticket.
  FALLBACK.suspensionSpringMultiplier=1.0;
  // MINECRAFT-535: 1.0 on every axis is a pure no-op multiplier against the existing isotropic
  // waterDrag - an unconfigured vehicle's water drag stays byte-identical to before this ticket.
  FALLBACK.longitudinalWaterDragMultiplier=1.0;
  FALLBACK.lateralWaterDragMultiplier=1.0;
  FALLBACK.verticalWaterDragMultiplier=1.0;
  // MINECRAFT-536: 1.0 is a pure no-op multiplier against the existing native-derived parasitic
  // drag budget - an unconfigured fixed-wing vehicle's parasitic drag stays byte-identical to
  // before this ticket. oswaldEfficiency reuses FlightForces' own previously-hardcoded constant
  // directly, same "don't re-state the same number twice" convention stallAngleDegrees/liftSlope/
  // controlSurfaceSlope above already use.
  FALLBACK.parasiticDragMultiplier=1.0;
  FALLBACK.oswaldEfficiency=FlightForces.DEFAULT_OSWALD_EFFICIENCY;
  // MINECRAFT-542: 0.0 is a true no-op - RotorForces.angularDampingTorque returns exactly 0 for a
  // non-positive coefficient - so an unconfigured fixed-wing vehicle's torque is byte-identical
  // to before this ticket (there was no prior angular-rate damping term at all to preserve, same
  // "nothing to preserve but zero" shape rotorAngularDampingCoefficient's own FALLBACK uses).
  FALLBACK.fixedWingAngularDampingCoefficient=0.0;
 }
 private static Tuning copy(Tuning t) {
  Tuning c = new Tuning();
  c.extendsTemplate=t.extendsTemplate;
  c.enabled=t.enabled; c.massKg=t.massKg; c.suspensionTravel=t.suspensionTravel; c.friction=t.friction;
  c.rollingResistance=t.rollingResistance;
  c.driveForce=t.driveForce; c.brakeForce=t.brakeForce; c.maxSteerDegrees=t.maxSteerDegrees;
  c.marineSteerDegrees=t.marineSteerDegrees;
  c.hullFillFactor=t.hullFillFactor; c.waterDrag=t.waterDrag; c.propellerForce=t.propellerForce;
  c.selfRightStrength=t.selfRightStrength; c.selfRightDamping=t.selfRightDamping; c.selfRightMaxTorque=t.selfRightMaxTorque;
  c.selfRightFadeStartDegrees=t.selfRightFadeStartDegrees; c.selfRightFadeEndDegrees=t.selfRightFadeEndDegrees;
  c.upperMassFraction=t.upperMassFraction; c.lateralGripMultiplier=t.lateralGripMultiplier;
  c.chassisEndTaperLength=t.chassisEndTaperLength; c.chassisEndTaperFrontRise=t.chassisEndTaperFrontRise; c.chassisEndTaperRearRise=t.chassisEndTaperRearRise; c.chassisEndTaperUndersideRaise=t.chassisEndTaperUndersideRaise;
  c.angularWaterDrag=t.angularWaterDrag;
  c.antiRollStiffness=t.antiRollStiffness;
  c.stallAngleDegrees=t.stallAngleDegrees; c.liftSlope=t.liftSlope; c.controlSurfaceSlope=t.controlSurfaceSlope;
  c.aileronAuthorityScale=t.aileronAuthorityScale; c.elevatorAuthorityScale=t.elevatorAuthorityScale; c.rudderAuthorityScale=t.rudderAuthorityScale;
  c.cyclicLimitDegrees=t.cyclicLimitDegrees; c.cyclicAuthorityScale=t.cyclicAuthorityScale; c.yawAuthorityScale=t.yawAuthorityScale;
  c.rotorAngularDampingCoefficient=t.rotorAngularDampingCoefficient;
  c.rotorAngularDampingCoefficientPitch=t.rotorAngularDampingCoefficientPitch;
  c.rotorAngularDampingCoefficientRoll=t.rotorAngularDampingCoefficientRoll;
  c.rotorAngularDampingCoefficientYaw=t.rotorAngularDampingCoefficientYaw;
  c.rotorAirDragCoefficient=t.rotorAirDragCoefficient;
  c.brakeBiasFront=t.brakeBiasFront;
  c.driveBiasFront=t.driveBiasFront;
  c.suspensionDampingRatio=t.suspensionDampingRatio;
  c.suspensionSpringMultiplier=t.suspensionSpringMultiplier;
  c.suspensionDampingRatioFront=t.suspensionDampingRatioFront;
  c.suspensionDampingRatioRear=t.suspensionDampingRatioRear;
  c.suspensionDampingRatioCompression=t.suspensionDampingRatioCompression;
  c.suspensionDampingRatioRebound=t.suspensionDampingRatioRebound;
  c.suspensionSpringMultiplierFront=t.suspensionSpringMultiplierFront;
  c.suspensionSpringMultiplierRear=t.suspensionSpringMultiplierRear;
  c.longitudinalWaterDragMultiplier=t.longitudinalWaterDragMultiplier;
  c.lateralWaterDragMultiplier=t.lateralWaterDragMultiplier;
  c.verticalWaterDragMultiplier=t.verticalWaterDragMultiplier;
  c.parasiticDragMultiplier=t.parasiticDragMultiplier; c.oswaldEfficiency=t.oswaldEfficiency;
  c.fixedWingAngularDampingCoefficient=t.fixedWingAngularDampingCoefficient;
  c.fixedWingAngularDampingCoefficientPitch=t.fixedWingAngularDampingCoefficientPitch;
  c.fixedWingAngularDampingCoefficientRoll=t.fixedWingAngularDampingCoefficientRoll;
  c.fixedWingAngularDampingCoefficientYaw=t.fixedWingAngularDampingCoefficientYaw;
  c.toeFrontDegrees=t.toeFrontDegrees;
  c.toeRearDegrees=t.toeRearDegrees;
  c.camberFrontDegrees=t.camberFrontDegrees;
  c.camberRearDegrees=t.camberRearDegrees;
  c.axleDriveForceSharing=t.axleDriveForceSharing;
  c.ackermannSteering=t.ackermannSteering;
  c.gearRatioAware=t.gearRatioAware;
  return c;
 }
 /** Every field of {@code child} that is {@code null} falls through to {@code parent}'s own
  * (already-resolved) value - {@code child}'s own non-null fields always win. Used only to
  * fold one step of an {@code extends} chain; {@link #effective} is what walks the whole chain. */
 private static Tuning mergeOntoParent(Tuning child, Tuning parent) {
  Tuning m = new Tuning();
  m.enabled = child.enabled!=null?child.enabled:parent.enabled;
  m.massKg = child.massKg!=null?child.massKg:parent.massKg;
  m.suspensionTravel = child.suspensionTravel!=null?child.suspensionTravel:parent.suspensionTravel;
  m.friction = child.friction!=null?child.friction:parent.friction;
  m.rollingResistance = child.rollingResistance!=null?child.rollingResistance:parent.rollingResistance;
  m.driveForce = child.driveForce!=null?child.driveForce:parent.driveForce;
  m.brakeForce = child.brakeForce!=null?child.brakeForce:parent.brakeForce;
  m.maxSteerDegrees = child.maxSteerDegrees!=null?child.maxSteerDegrees:parent.maxSteerDegrees;
  m.marineSteerDegrees = child.marineSteerDegrees!=null?child.marineSteerDegrees:parent.marineSteerDegrees;
  m.hullFillFactor = child.hullFillFactor!=null?child.hullFillFactor:parent.hullFillFactor;
  m.waterDrag = child.waterDrag!=null?child.waterDrag:parent.waterDrag;
  m.propellerForce = child.propellerForce!=null?child.propellerForce:parent.propellerForce;
  m.selfRightStrength = child.selfRightStrength!=null?child.selfRightStrength:parent.selfRightStrength;
  m.selfRightDamping = child.selfRightDamping!=null?child.selfRightDamping:parent.selfRightDamping;
  m.selfRightMaxTorque = child.selfRightMaxTorque!=null?child.selfRightMaxTorque:parent.selfRightMaxTorque;
  m.selfRightFadeStartDegrees = child.selfRightFadeStartDegrees!=null?child.selfRightFadeStartDegrees:parent.selfRightFadeStartDegrees;
  m.selfRightFadeEndDegrees = child.selfRightFadeEndDegrees!=null?child.selfRightFadeEndDegrees:parent.selfRightFadeEndDegrees;
  m.upperMassFraction = child.upperMassFraction!=null?child.upperMassFraction:parent.upperMassFraction;
  m.chassisEndTaperLength = child.chassisEndTaperLength!=null?child.chassisEndTaperLength:parent.chassisEndTaperLength;
  m.chassisEndTaperFrontRise = child.chassisEndTaperFrontRise!=null?child.chassisEndTaperFrontRise:parent.chassisEndTaperFrontRise;
  m.chassisEndTaperRearRise = child.chassisEndTaperRearRise!=null?child.chassisEndTaperRearRise:parent.chassisEndTaperRearRise;
  m.chassisEndTaperUndersideRaise = child.chassisEndTaperUndersideRaise!=null?child.chassisEndTaperUndersideRaise:parent.chassisEndTaperUndersideRaise;
  m.lateralGripMultiplier = child.lateralGripMultiplier!=null?child.lateralGripMultiplier:parent.lateralGripMultiplier;
  m.angularWaterDrag = child.angularWaterDrag!=null?child.angularWaterDrag:parent.angularWaterDrag;
  m.antiRollStiffness = child.antiRollStiffness!=null?child.antiRollStiffness:parent.antiRollStiffness;
  m.stallAngleDegrees = child.stallAngleDegrees!=null?child.stallAngleDegrees:parent.stallAngleDegrees;
  m.liftSlope = child.liftSlope!=null?child.liftSlope:parent.liftSlope;
  m.controlSurfaceSlope = child.controlSurfaceSlope!=null?child.controlSurfaceSlope:parent.controlSurfaceSlope;
  m.aileronAuthorityScale = child.aileronAuthorityScale!=null?child.aileronAuthorityScale:parent.aileronAuthorityScale;
  m.elevatorAuthorityScale = child.elevatorAuthorityScale!=null?child.elevatorAuthorityScale:parent.elevatorAuthorityScale;
  m.rudderAuthorityScale = child.rudderAuthorityScale!=null?child.rudderAuthorityScale:parent.rudderAuthorityScale;
  m.cyclicLimitDegrees = child.cyclicLimitDegrees!=null?child.cyclicLimitDegrees:parent.cyclicLimitDegrees;
  m.cyclicAuthorityScale = child.cyclicAuthorityScale!=null?child.cyclicAuthorityScale:parent.cyclicAuthorityScale;
  m.yawAuthorityScale = child.yawAuthorityScale!=null?child.yawAuthorityScale:parent.yawAuthorityScale;
  m.rotorAngularDampingCoefficient = child.rotorAngularDampingCoefficient!=null?child.rotorAngularDampingCoefficient:parent.rotorAngularDampingCoefficient;
  m.rotorAngularDampingCoefficientPitch = child.rotorAngularDampingCoefficientPitch!=null?child.rotorAngularDampingCoefficientPitch:parent.rotorAngularDampingCoefficientPitch;
  m.rotorAngularDampingCoefficientRoll = child.rotorAngularDampingCoefficientRoll!=null?child.rotorAngularDampingCoefficientRoll:parent.rotorAngularDampingCoefficientRoll;
  m.rotorAngularDampingCoefficientYaw = child.rotorAngularDampingCoefficientYaw!=null?child.rotorAngularDampingCoefficientYaw:parent.rotorAngularDampingCoefficientYaw;
  m.rotorAirDragCoefficient = child.rotorAirDragCoefficient!=null?child.rotorAirDragCoefficient:parent.rotorAirDragCoefficient;
  m.brakeBiasFront = child.brakeBiasFront!=null?child.brakeBiasFront:parent.brakeBiasFront;
  m.driveBiasFront = child.driveBiasFront!=null?child.driveBiasFront:parent.driveBiasFront;
  m.suspensionDampingRatio = child.suspensionDampingRatio!=null?child.suspensionDampingRatio:parent.suspensionDampingRatio;
  m.suspensionSpringMultiplier = child.suspensionSpringMultiplier!=null?child.suspensionSpringMultiplier:parent.suspensionSpringMultiplier;
  m.suspensionDampingRatioFront = child.suspensionDampingRatioFront!=null?child.suspensionDampingRatioFront:parent.suspensionDampingRatioFront;
  m.suspensionDampingRatioRear = child.suspensionDampingRatioRear!=null?child.suspensionDampingRatioRear:parent.suspensionDampingRatioRear;
  m.suspensionDampingRatioCompression = child.suspensionDampingRatioCompression!=null?child.suspensionDampingRatioCompression:parent.suspensionDampingRatioCompression;
  m.suspensionDampingRatioRebound = child.suspensionDampingRatioRebound!=null?child.suspensionDampingRatioRebound:parent.suspensionDampingRatioRebound;
  m.suspensionSpringMultiplierFront = child.suspensionSpringMultiplierFront!=null?child.suspensionSpringMultiplierFront:parent.suspensionSpringMultiplierFront;
  m.suspensionSpringMultiplierRear = child.suspensionSpringMultiplierRear!=null?child.suspensionSpringMultiplierRear:parent.suspensionSpringMultiplierRear;
  m.longitudinalWaterDragMultiplier = child.longitudinalWaterDragMultiplier!=null?child.longitudinalWaterDragMultiplier:parent.longitudinalWaterDragMultiplier;
  m.lateralWaterDragMultiplier = child.lateralWaterDragMultiplier!=null?child.lateralWaterDragMultiplier:parent.lateralWaterDragMultiplier;
  m.verticalWaterDragMultiplier = child.verticalWaterDragMultiplier!=null?child.verticalWaterDragMultiplier:parent.verticalWaterDragMultiplier;
  m.parasiticDragMultiplier = child.parasiticDragMultiplier!=null?child.parasiticDragMultiplier:parent.parasiticDragMultiplier;
  m.oswaldEfficiency = child.oswaldEfficiency!=null?child.oswaldEfficiency:parent.oswaldEfficiency;
  m.fixedWingAngularDampingCoefficient = child.fixedWingAngularDampingCoefficient!=null?child.fixedWingAngularDampingCoefficient:parent.fixedWingAngularDampingCoefficient;
  m.fixedWingAngularDampingCoefficientPitch = child.fixedWingAngularDampingCoefficientPitch!=null?child.fixedWingAngularDampingCoefficientPitch:parent.fixedWingAngularDampingCoefficientPitch;
  m.fixedWingAngularDampingCoefficientRoll = child.fixedWingAngularDampingCoefficientRoll!=null?child.fixedWingAngularDampingCoefficientRoll:parent.fixedWingAngularDampingCoefficientRoll;
  m.fixedWingAngularDampingCoefficientYaw = child.fixedWingAngularDampingCoefficientYaw!=null?child.fixedWingAngularDampingCoefficientYaw:parent.fixedWingAngularDampingCoefficientYaw;
  m.toeFrontDegrees = child.toeFrontDegrees!=null?child.toeFrontDegrees:parent.toeFrontDegrees;
  m.toeRearDegrees = child.toeRearDegrees!=null?child.toeRearDegrees:parent.toeRearDegrees;
  m.camberFrontDegrees = child.camberFrontDegrees!=null?child.camberFrontDegrees:parent.camberFrontDegrees;
  m.camberRearDegrees = child.camberRearDegrees!=null?child.camberRearDegrees:parent.camberRearDegrees;
  m.axleDriveForceSharing = child.axleDriveForceSharing!=null?child.axleDriveForceSharing:parent.axleDriveForceSharing;
  m.ackermannSteering = child.ackermannSteering!=null?child.ackermannSteering:parent.ackermannSteering;
  m.gearRatioAware = child.gearRatioAware!=null?child.gearRatioAware:parent.gearRatioAware;
  return m;
 }
 /**
  * Resolves {@code entry}'s {@code extends} chain (ticket 53518/MINECRAFT-505), walking
  * {@link #templates} until a link with no {@code extends} is reached, folding each step with
  * {@link #mergeOntoParent} (closest entry always wins per field). {@code visiting} detects a
  * cycle (A extends B extends A) - thrown as {@link IllegalArgumentException}, the same failure
  * type every other malformed-config case in this class already uses, so {@link #load}/
  * {@link #reload} fail exactly the same way for a bad chain as for an out-of-range field.
  * {@code entry} itself is never looked up in {@link #templates} by this method - only names
  * {@code entry.extendsTemplate} may reference are; a template extending a vehicle/part key
  * (rather than another template) is therefore an "unknown extends template" failure, not
  * silently resolved - templates are their own namespace, deliberately not unioned with
  * {@link #vehicles}/{@link #parts} to avoid a vehicle entry accidentally becoming a valid
  * (and confusing) extension target for an unrelated vehicle or part. */
 private static Tuning effective(Tuning entry, Map<String,Tuning> templatesMap, Set<String> visiting) {
  if (entry == null || entry.extendsTemplate == null) return entry;
  String key = entry.extendsTemplate;
  if (!visiting.add(key)) throw new IllegalArgumentException("override 'extends' cycle detected at '"+key+"'");
  Tuning parent = templatesMap.get(key);
  if (parent == null) throw new IllegalArgumentException("unknown extends template '"+key+"'");
  Tuning resolvedParent = effective(parent, templatesMap, visiting);
  return mergeOntoParent(entry, resolvedParent);
 }
 /** {@link #effective(Tuning,Map,Set)} against the currently-ACTIVE {@link #templates} - what
  * every real {@link #resolved}/{@link #resolvedPart} call uses. {@link #readAndValidate} calls
  * the other overload directly against a CANDIDATE templates map instead, so a reload's
  * extends-chain validation never depends on (or mutates) the active one. */
 // Package-private, not private (ticket 53518 self-review) - lets OverridesTest directly exercise
 // the extends-merge this class's own readAndValidate uses for its post-merge coupled-field
 // validation, without needing a live FML config file to drive it through reload().
 static Tuning effective(Tuning entry) { return effective(entry, templates, new HashSet<>()); }
 /** Builds a {@code SelfRightingAssist.Config} from a resolved Tuning (ticket comment 53182/
  * 53188) - ALL FIVE selfRight* fields must be present together, or this returns {@code
  * SelfRightingAssist.OFF}. Deliberately all-or-nothing: a partially-configured assist has no
  * sensible meaning (what damping should apply with a strength but no configured maxTorque?),
  * so a vehicle must opt in with every field or get no assist at all, never a silent mix with
  * some other default. */
 public static io.github.brooswitminecraft.div.experimental.SelfRightingAssist.Config selfRightingConfig(Tuning resolved) {
  if (!selfRightingSet(resolved)) {
   return io.github.brooswitminecraft.div.experimental.SelfRightingAssist.OFF;
  }
  return new io.github.brooswitminecraft.div.experimental.SelfRightingAssist.Config(
    resolved.selfRightStrength, resolved.selfRightDamping, resolved.selfRightMaxTorque,
    resolved.selfRightFadeStartDegrees, resolved.selfRightFadeEndDegrees);
 }
 /** Whether an entry gives all five selfRight* fields, and so decides about roll help itself. To
  * have none at all: strength, damping and torque 0, and still a valid fade range, for instance 0
  * to 90 degrees (the end must be above the start, so not 0 too). {@link #selfRightingConfig}'s
  * values alone can't tell that from an entry that says nothing. */
 static boolean selfRightingSet(Tuning resolved) {
  return resolved.selfRightStrength!=null && resolved.selfRightDamping!=null && resolved.selfRightMaxTorque!=null
    && resolved.selfRightFadeStartDegrees!=null && resolved.selfRightFadeEndDegrees!=null;
 }
 /** Review (comment 53184): the shared {@link #FALLBACK} singleton must never be handed out
  * directly - every field on {@code Tuning} is public and mutable (required for Gson), so any
  * caller holding the literal shared instance could corrupt the fallback every other vehicle
  * resolves against. Returns a fresh, independently-mutable copy every call. Prefer
  * {@link #resolved} for any new call site - this is just its zero-override, zero-metadata,
  * zero-native-value case. */
 public static Tuning defaultTuning() { return copy(FALLBACK); }
 /** Ticket 53518 (MINECRAFT-505): {@code templates} is a third, separate namespace only {@code
  * extends} may reference (see {@link #effective}); {@code vehicles} is unchanged from before
  * this ticket; {@code parts} is new, keyed identically to {@code vehicles} but for a PART's own
  * identity (see {@link #resolvedPart}'s doc for the exact key shape) rather than a vehicle's. */
 // Package-private, not private (MINECRAFT-521 self-review) - lets OverridesTest construct a
 // Config directly for Overrides.apply(Supplier<Config>)'s own test seam (see its doc), without
 // needing Gson or a live FML config file to drive an invalid-reload-retains-last-known-good
 // regression through.
 record Config(Map<String,Tuning> templates, Map<String,Tuning> vehicles, Map<String,Tuning> parts) {}
 private static Map<String,Tuning> templates = Map.of();
 private static Map<String,Tuning> vehicles = Map.of();
 private static Map<String,Tuning> parts = Map.of();
 public static Tuning get(String key) { return vehicles.get(key); }
 /**
  * Review finding (ticket 53518/MINECRAFT-505, John's comment 53539): {@code enabled} must go
  * through the SAME {@code extends} chain {@link #resolved} already does, via {@link #effective},
  * not a raw {@code vehicles.get(key)} lookup - otherwise a vehicle entry that sets no fields of
  * its own beyond {@code extends: "some-disabled-template"} would resolve as opted-out via
  * {@link #resolved} but stay active via {@link #isOptedOut}, which is the one field whose
  * correctness actually gates activation (see {@code PhysicsBridge.active}'s own {@code
  * Overrides.isOptedOut(key)} call). {@code packMetadata}/{@code ivAdapted}/{@code
  * physicallyDerived} are deliberately NOT consulted here, matching this method's pre-existing
  * contract (operator config only) - only the {@code extends} resolution is new.
  */
 public static boolean isOptedOut(String key) { var t = effective(vehicles.get(key)); return t != null && Boolean.FALSE.equals(t.enabled); }
 /** The raw, unresolved (no {@code extends} applied) part override entry for {@code key}, if
  * any - mirrors {@link #get} for vehicles. See {@link #resolvedPart} for the key shape and the
  * actual precedence-resolved value callers should use instead of this raw entry. */
 public static Tuning getPart(String key) { return parts.get(key); }
 /** The raw, unresolved (no {@code extends} applied) template entry for {@code key}, if any -
  * mirrors {@link #get}/{@link #getPart} for the third {@link #templates} namespace. Ticket
  * MINECRAFT-546 (tuning-provenance diagnostic): the only way to name which template in an
  * {@code extends} chain actually supplied a given field - {@link #effective} itself returns
  * only the already-merged result, never a per-field source. */
 public static Tuning getTemplate(String key) { return templates.get(key); }
 /**
  * Review finding (John's comment 53539/self-review 53542): {@link #resolvedPart} alone cannot
  * tell a caller "this part explicitly overrides field X" apart from "no part entry exists, so
  * this is the documented flat {@link #FALLBACK}" - both return the same non-null value for a
  * field like {@code driveForce}, which has a flat fallback. A production caller that wants
  * "part override wins over the vehicle's own resolved value, otherwise fall through to the
  * vehicle's value" (the deliberate precedence {@code PhysicsBridge}'s engine-drive-force
  * composition uses - see its own doc) needs the RAW, {@code extends}-resolved-but-NOT-fallback-
  * filled entry instead, so a still-null field unambiguously means "this part says nothing about
  * this field" - this is exactly that: {@code null} if {@code key} has no part entry at all,
  * otherwise the entry with its own {@code extends} chain folded in (same as {@link #resolved}
  * does for a vehicle), but with NO pack/native/physical/fallback layer applied.
  */
 public static Tuning effectivePartOverride(String key) { return effective(parts.get(key)); }
 private static Double firstNonNull(Double... values) { for (Double v : values) if (v != null) return v; return null; }
 private static Boolean firstNonNullBoolean(Boolean... values) { for (Boolean v : values) if (v != null) return v; return null; }
 /**
  * Per-field precedence resolution (ticket comment 53181/53184): explicit operator override
  * (this vehicle's {@code Overrides.get(key)} entry, if any) {@literal >} pack DIV metadata
  * {@literal >} an IV-adapted native value {@literal >} a physically-derived value {@literal >}
  * the documented {@link #FALLBACK}. Only the operator-override and fallback levels are wired to
  * a real source today; {@code packMetadata}/{@code ivAdapted}/{@code physicallyDerived} are
  * accepted now (each vehicle's own per-field value, or {@code null} if that source has nothing
  * to say for this field) so later work can plug in the pack-metadata file and native-value
  * adapters per field, independently of each other, without another signature change here.
  * EVERY field - including {@code enabled} and {@code massKg}, which an earlier version of this
  * method left checking only the operator override - goes through the full chain; {@code
  * massKg}, {@code antiRollStiffness} and {@code enabled} simply have no flat {@link #FALLBACK} entry (massKg's own
  * fallback, the vehicle's own native mass, is vehicle-INSTANCE-dependent and lives in
  * PhysicsBridge, not a flat constant; {@code enabled} absent at every level means "use the
  * default classification-based eligibility", not forced on or off). Always returns a fully
  * non-null Tuning for every field that DOES have a fallback - callers never see a sparse one
  * for those; {@code enabled}/{@code massKg}/{@code antiRollStiffness} can still legitimately come back {@code null}.
  *
  * <p>{@code packMetadata} and {@code ivAdapted}, if supplied, are validated (comment 53184)
  * before being used - a malformed upstream source must fail loudly here, the same as a
  * malformed operator-override entry already does in {@link #load}, not be silently trusted.
  */
 public static Tuning resolved(String key, Tuning packMetadata, Tuning ivAdapted, Tuning physicallyDerived) {
  return resolveFields(effective(vehicles.get(key)), packMetadata, ivAdapted, physicallyDerived);
 }
 /**
  * The part-level counterpart to {@link #resolved} (ticket 53518/MINECRAFT-505's "vehicle AND
  * part attributes" ask), same 4-level precedence chain and {@code extends} inheritance, over
  * {@link #parts} instead of {@link #vehicles}. {@code partKey} is this part's own identity,
  * deliberately NOT scoped to any one vehicle - {@code JSONPart}'s own {@code packID}/{@code
  * systemName} already uniquely identify a part DEFINITION the same way a vehicle's packID/
  * systemName do (see {@code PhysicsBridge.tuning}'s existing {@code packID+":"+systemName} key
  * shape, mirrored here): {@code partPackID+":"+partSystemName}. A part installed on several
  * different vehicles shares one override entry, same as a vehicle definition reused across
  * multiple spawned instances already shares one {@link #vehicles} entry - this is "vehicle
  * AND part attributes" alongside, not instead of, the existing vehicle-level resolution; a
  * caller wanting both layered together resolves each key independently and composes the two
  * results itself (no implicit vehicle-then-part stacking here, since not every part attribute
  * makes sense layered under its vehicle's - e.g. a part's own {@code driveForce} for an engine
  * part is a different physical quantity than a vehicle's overall {@code driveForce}).
  */
 public static Tuning resolvedPart(String partKey, Tuning packMetadata, Tuning ivAdapted, Tuning physicallyDerived) {
  return resolveFields(effective(parts.get(partKey)), packMetadata, ivAdapted, physicallyDerived);
 }
 /** {@link #resolvedPart} with no pack-metadata/IV-adapted/physically-derived source yet
  * available - mirrors {@link #resolved(String)}. */
 public static Tuning resolvedPart(String partKey) { return resolvedPart(partKey, null, null, null); }
 /** The actual per-field precedence chain (ticket comment 53181/53184), shared verbatim by
  * {@link #resolved} and {@link #resolvedPart} - {@code override} is whichever already-{@code
  * extends}-resolved entry the caller looked up (a vehicle's or a part's), never a raw map
  * lookup itself. */
 private static Tuning resolveFields(Tuning override, Tuning packMetadata, Tuning ivAdapted, Tuning physicallyDerived) {
  if (packMetadata != null) packMetadata.validate();
  if (ivAdapted != null) ivAdapted.validate();
  if (physicallyDerived != null) physicallyDerived.validate();
  Tuning result = new Tuning();
  result.enabled = firstNonNullBoolean(override!=null?override.enabled:null, packMetadata!=null?packMetadata.enabled:null, ivAdapted!=null?ivAdapted.enabled:null, physicallyDerived!=null?physicallyDerived.enabled:null);
  result.massKg = firstNonNull(override!=null?override.massKg:null, packMetadata!=null?packMetadata.massKg:null, ivAdapted!=null?ivAdapted.massKg:null, physicallyDerived!=null?physicallyDerived.massKg:null);
  result.suspensionTravel = firstNonNull(override!=null?override.suspensionTravel:null, packMetadata!=null?packMetadata.suspensionTravel:null, ivAdapted!=null?ivAdapted.suspensionTravel:null, physicallyDerived!=null?physicallyDerived.suspensionTravel:null, FALLBACK.suspensionTravel);
  result.friction = firstNonNull(override!=null?override.friction:null, packMetadata!=null?packMetadata.friction:null, ivAdapted!=null?ivAdapted.friction:null, physicallyDerived!=null?physicallyDerived.friction:null, FALLBACK.friction);
  result.rollingResistance = firstNonNull(override!=null?override.rollingResistance:null, packMetadata!=null?packMetadata.rollingResistance:null, ivAdapted!=null?ivAdapted.rollingResistance:null, physicallyDerived!=null?physicallyDerived.rollingResistance:null, FALLBACK.rollingResistance);
  result.driveForce = firstNonNull(override!=null?override.driveForce:null, packMetadata!=null?packMetadata.driveForce:null, ivAdapted!=null?ivAdapted.driveForce:null, physicallyDerived!=null?physicallyDerived.driveForce:null, FALLBACK.driveForce);
  result.brakeForce = firstNonNull(override!=null?override.brakeForce:null, packMetadata!=null?packMetadata.brakeForce:null, ivAdapted!=null?ivAdapted.brakeForce:null, physicallyDerived!=null?physicallyDerived.brakeForce:null, FALLBACK.brakeForce);
  result.maxSteerDegrees = firstNonNull(override!=null?override.maxSteerDegrees:null, packMetadata!=null?packMetadata.maxSteerDegrees:null, ivAdapted!=null?ivAdapted.maxSteerDegrees:null, physicallyDerived!=null?physicallyDerived.maxSteerDegrees:null, FALLBACK.maxSteerDegrees);
  // MINECRAFT-544: no flat FALLBACK entry - an unconfigured marineSteerDegrees falls through to
  // THIS SAME RESULT's own just-resolved maxSteerDegrees (never a second hardcoded constant), so
  // a vehicle that never sets marineSteerDegrees gets byte-identical propeller steering to before
  // this ticket, including when maxSteerDegrees itself is pack/native/physically-derived rather
  // than the flat fallback.
  result.marineSteerDegrees = firstNonNull(override!=null?override.marineSteerDegrees:null, packMetadata!=null?packMetadata.marineSteerDegrees:null, ivAdapted!=null?ivAdapted.marineSteerDegrees:null, physicallyDerived!=null?physicallyDerived.marineSteerDegrees:null, result.maxSteerDegrees);
  result.hullFillFactor = firstNonNull(override!=null?override.hullFillFactor:null, packMetadata!=null?packMetadata.hullFillFactor:null, ivAdapted!=null?ivAdapted.hullFillFactor:null, physicallyDerived!=null?physicallyDerived.hullFillFactor:null, FALLBACK.hullFillFactor);
  result.waterDrag = firstNonNull(override!=null?override.waterDrag:null, packMetadata!=null?packMetadata.waterDrag:null, ivAdapted!=null?ivAdapted.waterDrag:null, physicallyDerived!=null?physicallyDerived.waterDrag:null, FALLBACK.waterDrag);
  result.propellerForce = firstNonNull(override!=null?override.propellerForce:null, packMetadata!=null?packMetadata.propellerForce:null, ivAdapted!=null?ivAdapted.propellerForce:null, physicallyDerived!=null?physicallyDerived.propellerForce:null, FALLBACK.propellerForce);
  result.angularWaterDrag = firstNonNull(override!=null?override.angularWaterDrag:null, packMetadata!=null?packMetadata.angularWaterDrag:null, ivAdapted!=null?ivAdapted.angularWaterDrag:null, physicallyDerived!=null?physicallyDerived.angularWaterDrag:null, FALLBACK.angularWaterDrag);
  // Self-righting (comment 53182/53188): no FALLBACK entry - stays null (meaning "assist off",
  // via selfRightingConfig's all-or-nothing check) unless some level actually sets it.
  result.selfRightStrength = firstNonNull(override!=null?override.selfRightStrength:null, packMetadata!=null?packMetadata.selfRightStrength:null, ivAdapted!=null?ivAdapted.selfRightStrength:null, physicallyDerived!=null?physicallyDerived.selfRightStrength:null);
  result.selfRightDamping = firstNonNull(override!=null?override.selfRightDamping:null, packMetadata!=null?packMetadata.selfRightDamping:null, ivAdapted!=null?ivAdapted.selfRightDamping:null, physicallyDerived!=null?physicallyDerived.selfRightDamping:null);
  result.selfRightMaxTorque = firstNonNull(override!=null?override.selfRightMaxTorque:null, packMetadata!=null?packMetadata.selfRightMaxTorque:null, ivAdapted!=null?ivAdapted.selfRightMaxTorque:null, physicallyDerived!=null?physicallyDerived.selfRightMaxTorque:null);
  result.selfRightFadeStartDegrees = firstNonNull(override!=null?override.selfRightFadeStartDegrees:null, packMetadata!=null?packMetadata.selfRightFadeStartDegrees:null, ivAdapted!=null?ivAdapted.selfRightFadeStartDegrees:null, physicallyDerived!=null?physicallyDerived.selfRightFadeStartDegrees:null);
  result.selfRightFadeEndDegrees = firstNonNull(override!=null?override.selfRightFadeEndDegrees:null, packMetadata!=null?packMetadata.selfRightFadeEndDegrees:null, ivAdapted!=null?ivAdapted.selfRightFadeEndDegrees:null, physicallyDerived!=null?physicallyDerived.selfRightFadeEndDegrees:null);
  result.upperMassFraction = firstNonNull(override!=null?override.upperMassFraction:null, packMetadata!=null?packMetadata.upperMassFraction:null, ivAdapted!=null?ivAdapted.upperMassFraction:null, physicallyDerived!=null?physicallyDerived.upperMassFraction:null, FALLBACK.upperMassFraction);
  // Tapered chassis ends: no FALLBACK - null (off) unless some level sets it.
  result.chassisEndTaperLength = firstNonNull(override!=null?override.chassisEndTaperLength:null, packMetadata!=null?packMetadata.chassisEndTaperLength:null, ivAdapted!=null?ivAdapted.chassisEndTaperLength:null, physicallyDerived!=null?physicallyDerived.chassisEndTaperLength:null);
  result.chassisEndTaperFrontRise = firstNonNull(override!=null?override.chassisEndTaperFrontRise:null, packMetadata!=null?packMetadata.chassisEndTaperFrontRise:null, ivAdapted!=null?ivAdapted.chassisEndTaperFrontRise:null, physicallyDerived!=null?physicallyDerived.chassisEndTaperFrontRise:null);
  result.chassisEndTaperRearRise = firstNonNull(override!=null?override.chassisEndTaperRearRise:null, packMetadata!=null?packMetadata.chassisEndTaperRearRise:null, ivAdapted!=null?ivAdapted.chassisEndTaperRearRise:null, physicallyDerived!=null?physicallyDerived.chassisEndTaperRearRise:null);
  result.chassisEndTaperUndersideRaise = firstNonNull(override!=null?override.chassisEndTaperUndersideRaise:null, packMetadata!=null?packMetadata.chassisEndTaperUndersideRaise:null, ivAdapted!=null?ivAdapted.chassisEndTaperUndersideRaise:null, physicallyDerived!=null?physicallyDerived.chassisEndTaperUndersideRaise:null);
  result.lateralGripMultiplier = firstNonNull(override!=null?override.lateralGripMultiplier:null, packMetadata!=null?packMetadata.lateralGripMultiplier:null, ivAdapted!=null?ivAdapted.lateralGripMultiplier:null, physicallyDerived!=null?physicallyDerived.lateralGripMultiplier:null, FALLBACK.lateralGripMultiplier);
  result.antiRollStiffness = firstNonNull(override!=null?override.antiRollStiffness:null, packMetadata!=null?packMetadata.antiRollStiffness:null, ivAdapted!=null?ivAdapted.antiRollStiffness:null, physicallyDerived!=null?physicallyDerived.antiRollStiffness:null, FALLBACK.antiRollStiffness);
  result.stallAngleDegrees = firstNonNull(override!=null?override.stallAngleDegrees:null, packMetadata!=null?packMetadata.stallAngleDegrees:null, ivAdapted!=null?ivAdapted.stallAngleDegrees:null, physicallyDerived!=null?physicallyDerived.stallAngleDegrees:null, FALLBACK.stallAngleDegrees);
  result.liftSlope = firstNonNull(override!=null?override.liftSlope:null, packMetadata!=null?packMetadata.liftSlope:null, ivAdapted!=null?ivAdapted.liftSlope:null, physicallyDerived!=null?physicallyDerived.liftSlope:null, FALLBACK.liftSlope);
  result.controlSurfaceSlope = firstNonNull(override!=null?override.controlSurfaceSlope:null, packMetadata!=null?packMetadata.controlSurfaceSlope:null, ivAdapted!=null?ivAdapted.controlSurfaceSlope:null, physicallyDerived!=null?physicallyDerived.controlSurfaceSlope:null, FALLBACK.controlSurfaceSlope);
  result.aileronAuthorityScale = firstNonNull(override!=null?override.aileronAuthorityScale:null, packMetadata!=null?packMetadata.aileronAuthorityScale:null, ivAdapted!=null?ivAdapted.aileronAuthorityScale:null, physicallyDerived!=null?physicallyDerived.aileronAuthorityScale:null, FALLBACK.aileronAuthorityScale);
  result.elevatorAuthorityScale = firstNonNull(override!=null?override.elevatorAuthorityScale:null, packMetadata!=null?packMetadata.elevatorAuthorityScale:null, ivAdapted!=null?ivAdapted.elevatorAuthorityScale:null, physicallyDerived!=null?physicallyDerived.elevatorAuthorityScale:null, FALLBACK.elevatorAuthorityScale);
  result.rudderAuthorityScale = firstNonNull(override!=null?override.rudderAuthorityScale:null, packMetadata!=null?packMetadata.rudderAuthorityScale:null, ivAdapted!=null?ivAdapted.rudderAuthorityScale:null, physicallyDerived!=null?physicallyDerived.rudderAuthorityScale:null, FALLBACK.rudderAuthorityScale);
  result.cyclicLimitDegrees = firstNonNull(override!=null?override.cyclicLimitDegrees:null, packMetadata!=null?packMetadata.cyclicLimitDegrees:null, ivAdapted!=null?ivAdapted.cyclicLimitDegrees:null, physicallyDerived!=null?physicallyDerived.cyclicLimitDegrees:null, FALLBACK.cyclicLimitDegrees);
  result.cyclicAuthorityScale = firstNonNull(override!=null?override.cyclicAuthorityScale:null, packMetadata!=null?packMetadata.cyclicAuthorityScale:null, ivAdapted!=null?ivAdapted.cyclicAuthorityScale:null, physicallyDerived!=null?physicallyDerived.cyclicAuthorityScale:null, FALLBACK.cyclicAuthorityScale);
  result.yawAuthorityScale = firstNonNull(override!=null?override.yawAuthorityScale:null, packMetadata!=null?packMetadata.yawAuthorityScale:null, ivAdapted!=null?ivAdapted.yawAuthorityScale:null, physicallyDerived!=null?physicallyDerived.yawAuthorityScale:null, FALLBACK.yawAuthorityScale);
  result.rotorAngularDampingCoefficient = firstNonNull(override!=null?override.rotorAngularDampingCoefficient:null, packMetadata!=null?packMetadata.rotorAngularDampingCoefficient:null, ivAdapted!=null?ivAdapted.rotorAngularDampingCoefficient:null, physicallyDerived!=null?physicallyDerived.rotorAngularDampingCoefficient:null, FALLBACK.rotorAngularDampingCoefficient);
  // MINECRAFT-554: no FALLBACK entry (mirrors suspensionDampingRatioCompression/Rebound above) -
  // stays null (no per-axis override configured) unless some level actually sets it, which is
  // exactly the signal PhysicsBridge.stepRotor needs to inherit this SAME result's own
  // just-resolved rotorAngularDampingCoefficient immediately above, instead of a second,
  // independently-defaulted value.
  result.rotorAngularDampingCoefficientPitch = firstNonNull(override!=null?override.rotorAngularDampingCoefficientPitch:null, packMetadata!=null?packMetadata.rotorAngularDampingCoefficientPitch:null, ivAdapted!=null?ivAdapted.rotorAngularDampingCoefficientPitch:null, physicallyDerived!=null?physicallyDerived.rotorAngularDampingCoefficientPitch:null);
  result.rotorAngularDampingCoefficientRoll = firstNonNull(override!=null?override.rotorAngularDampingCoefficientRoll:null, packMetadata!=null?packMetadata.rotorAngularDampingCoefficientRoll:null, ivAdapted!=null?ivAdapted.rotorAngularDampingCoefficientRoll:null, physicallyDerived!=null?physicallyDerived.rotorAngularDampingCoefficientRoll:null);
  result.rotorAngularDampingCoefficientYaw = firstNonNull(override!=null?override.rotorAngularDampingCoefficientYaw:null, packMetadata!=null?packMetadata.rotorAngularDampingCoefficientYaw:null, ivAdapted!=null?ivAdapted.rotorAngularDampingCoefficientYaw:null, physicallyDerived!=null?physicallyDerived.rotorAngularDampingCoefficientYaw:null);
  result.rotorAirDragCoefficient = firstNonNull(override!=null?override.rotorAirDragCoefficient:null, packMetadata!=null?packMetadata.rotorAirDragCoefficient:null, ivAdapted!=null?ivAdapted.rotorAirDragCoefficient:null, physicallyDerived!=null?physicallyDerived.rotorAirDragCoefficient:null, FALLBACK.rotorAirDragCoefficient);
  // No FALLBACK entry (mirrors selfRight*/enabled/massKg above) - stays null unless some level
  // actually sets it, which is exactly the "no bias configured" signal BrakeBiasDistribution
  // needs to reproduce the pre-ticket even split.
  result.brakeBiasFront = firstNonNull(override!=null?override.brakeBiasFront:null, packMetadata!=null?packMetadata.brakeBiasFront:null, ivAdapted!=null?ivAdapted.brakeBiasFront:null, physicallyDerived!=null?physicallyDerived.brakeBiasFront:null);
  // MINECRAFT-524: same "no FALLBACK entry" shape as brakeBiasFront immediately above, for the
  // same reason - stays null (no bias configured) unless some level actually sets it, which is
  // exactly the signal DriveBiasDistribution needs to reproduce the pre-ticket even split.
  result.driveBiasFront = firstNonNull(override!=null?override.driveBiasFront:null, packMetadata!=null?packMetadata.driveBiasFront:null, ivAdapted!=null?ivAdapted.driveBiasFront:null, physicallyDerived!=null?physicallyDerived.driveBiasFront:null);
  result.suspensionDampingRatio = firstNonNull(override!=null?override.suspensionDampingRatio:null, packMetadata!=null?packMetadata.suspensionDampingRatio:null, ivAdapted!=null?ivAdapted.suspensionDampingRatio:null, physicallyDerived!=null?physicallyDerived.suspensionDampingRatio:null, FALLBACK.suspensionDampingRatio);
  result.suspensionSpringMultiplier = firstNonNull(override!=null?override.suspensionSpringMultiplier:null, packMetadata!=null?packMetadata.suspensionSpringMultiplier:null, ivAdapted!=null?ivAdapted.suspensionSpringMultiplier:null, physicallyDerived!=null?physicallyDerived.suspensionSpringMultiplier:null, FALLBACK.suspensionSpringMultiplier);
  // MINECRAFT-539: no FALLBACK entry (mirrors toeFrontDegrees/toeRearDegrees above) - stays null
  // (no axle-specific override configured) unless some level actually sets it, which is exactly
  // the signal AxleSuspensionDistribution needs to inherit the vehicle-wide
  // suspensionDampingRatio/suspensionSpringMultiplier resolved immediately above, instead of a
  // second, independently-defaulted value.
  result.suspensionDampingRatioFront = firstNonNull(override!=null?override.suspensionDampingRatioFront:null, packMetadata!=null?packMetadata.suspensionDampingRatioFront:null, ivAdapted!=null?ivAdapted.suspensionDampingRatioFront:null, physicallyDerived!=null?physicallyDerived.suspensionDampingRatioFront:null);
  result.suspensionDampingRatioRear = firstNonNull(override!=null?override.suspensionDampingRatioRear:null, packMetadata!=null?packMetadata.suspensionDampingRatioRear:null, ivAdapted!=null?ivAdapted.suspensionDampingRatioRear:null, physicallyDerived!=null?physicallyDerived.suspensionDampingRatioRear:null);
  // MINECRAFT-551: no FALLBACK entry (mirrors suspensionDampingRatioFront/Rear immediately
  // above) - stays null (no directional override configured) unless some level actually sets it,
  // which is exactly the signal PhysicsBridge.stepGround needs to inherit the per-wheel ratio
  // AxleSuspensionDistribution.dampingRatios already resolved, instead of a second,
  // independently-defaulted value.
  result.suspensionDampingRatioCompression = firstNonNull(override!=null?override.suspensionDampingRatioCompression:null, packMetadata!=null?packMetadata.suspensionDampingRatioCompression:null, ivAdapted!=null?ivAdapted.suspensionDampingRatioCompression:null, physicallyDerived!=null?physicallyDerived.suspensionDampingRatioCompression:null);
  result.suspensionDampingRatioRebound = firstNonNull(override!=null?override.suspensionDampingRatioRebound:null, packMetadata!=null?packMetadata.suspensionDampingRatioRebound:null, ivAdapted!=null?ivAdapted.suspensionDampingRatioRebound:null, physicallyDerived!=null?physicallyDerived.suspensionDampingRatioRebound:null);
  result.suspensionSpringMultiplierFront = firstNonNull(override!=null?override.suspensionSpringMultiplierFront:null, packMetadata!=null?packMetadata.suspensionSpringMultiplierFront:null, ivAdapted!=null?ivAdapted.suspensionSpringMultiplierFront:null, physicallyDerived!=null?physicallyDerived.suspensionSpringMultiplierFront:null);
  result.suspensionSpringMultiplierRear = firstNonNull(override!=null?override.suspensionSpringMultiplierRear:null, packMetadata!=null?packMetadata.suspensionSpringMultiplierRear:null, ivAdapted!=null?ivAdapted.suspensionSpringMultiplierRear:null, physicallyDerived!=null?physicallyDerived.suspensionSpringMultiplierRear:null);
  result.longitudinalWaterDragMultiplier = firstNonNull(override!=null?override.longitudinalWaterDragMultiplier:null, packMetadata!=null?packMetadata.longitudinalWaterDragMultiplier:null, ivAdapted!=null?ivAdapted.longitudinalWaterDragMultiplier:null, physicallyDerived!=null?physicallyDerived.longitudinalWaterDragMultiplier:null, FALLBACK.longitudinalWaterDragMultiplier);
  result.lateralWaterDragMultiplier = firstNonNull(override!=null?override.lateralWaterDragMultiplier:null, packMetadata!=null?packMetadata.lateralWaterDragMultiplier:null, ivAdapted!=null?ivAdapted.lateralWaterDragMultiplier:null, physicallyDerived!=null?physicallyDerived.lateralWaterDragMultiplier:null, FALLBACK.lateralWaterDragMultiplier);
  result.verticalWaterDragMultiplier = firstNonNull(override!=null?override.verticalWaterDragMultiplier:null, packMetadata!=null?packMetadata.verticalWaterDragMultiplier:null, ivAdapted!=null?ivAdapted.verticalWaterDragMultiplier:null, physicallyDerived!=null?physicallyDerived.verticalWaterDragMultiplier:null, FALLBACK.verticalWaterDragMultiplier);
  result.parasiticDragMultiplier = firstNonNull(override!=null?override.parasiticDragMultiplier:null, packMetadata!=null?packMetadata.parasiticDragMultiplier:null, ivAdapted!=null?ivAdapted.parasiticDragMultiplier:null, physicallyDerived!=null?physicallyDerived.parasiticDragMultiplier:null, FALLBACK.parasiticDragMultiplier);
  result.oswaldEfficiency = firstNonNull(override!=null?override.oswaldEfficiency:null, packMetadata!=null?packMetadata.oswaldEfficiency:null, ivAdapted!=null?ivAdapted.oswaldEfficiency:null, physicallyDerived!=null?physicallyDerived.oswaldEfficiency:null, FALLBACK.oswaldEfficiency);
  result.fixedWingAngularDampingCoefficient = firstNonNull(override!=null?override.fixedWingAngularDampingCoefficient:null, packMetadata!=null?packMetadata.fixedWingAngularDampingCoefficient:null, ivAdapted!=null?ivAdapted.fixedWingAngularDampingCoefficient:null, physicallyDerived!=null?physicallyDerived.fixedWingAngularDampingCoefficient:null, FALLBACK.fixedWingAngularDampingCoefficient);
  // MINECRAFT-509: no FALLBACK entry (mirrors rotorAngularDampingCoefficientPitch/Roll/Yaw above)
  // - stays null (no per-axis override configured) unless some level actually sets it, which is
  // exactly the signal PhysicsBridge.stepFlight needs to inherit this SAME result's own
  // just-resolved fixedWingAngularDampingCoefficient immediately above, instead of a second,
  // independently-defaulted value.
  result.fixedWingAngularDampingCoefficientPitch = firstNonNull(override!=null?override.fixedWingAngularDampingCoefficientPitch:null, packMetadata!=null?packMetadata.fixedWingAngularDampingCoefficientPitch:null, ivAdapted!=null?ivAdapted.fixedWingAngularDampingCoefficientPitch:null, physicallyDerived!=null?physicallyDerived.fixedWingAngularDampingCoefficientPitch:null);
  result.fixedWingAngularDampingCoefficientRoll = firstNonNull(override!=null?override.fixedWingAngularDampingCoefficientRoll:null, packMetadata!=null?packMetadata.fixedWingAngularDampingCoefficientRoll:null, ivAdapted!=null?ivAdapted.fixedWingAngularDampingCoefficientRoll:null, physicallyDerived!=null?physicallyDerived.fixedWingAngularDampingCoefficientRoll:null);
  result.fixedWingAngularDampingCoefficientYaw = firstNonNull(override!=null?override.fixedWingAngularDampingCoefficientYaw:null, packMetadata!=null?packMetadata.fixedWingAngularDampingCoefficientYaw:null, ivAdapted!=null?ivAdapted.fixedWingAngularDampingCoefficientYaw:null, physicallyDerived!=null?physicallyDerived.fixedWingAngularDampingCoefficientYaw:null);
  // MINECRAFT-533: same "no FALLBACK entry" shape as brakeBiasFront/driveBiasFront above - stays
  // null (no toe configured for that axle) unless some level actually sets it, which is exactly
  // the signal AxleToeDistribution needs to reproduce the pre-ticket zero-offset behavior.
  result.toeFrontDegrees = firstNonNull(override!=null?override.toeFrontDegrees:null, packMetadata!=null?packMetadata.toeFrontDegrees:null, ivAdapted!=null?ivAdapted.toeFrontDegrees:null, physicallyDerived!=null?physicallyDerived.toeFrontDegrees:null);
  result.toeRearDegrees = firstNonNull(override!=null?override.toeRearDegrees:null, packMetadata!=null?packMetadata.toeRearDegrees:null, ivAdapted!=null?ivAdapted.toeRearDegrees:null, physicallyDerived!=null?physicallyDerived.toeRearDegrees:null);
  // MINECRAFT-507: same "no FALLBACK entry" shape as toeFrontDegrees/toeRearDegrees above - stays
  // null (no camber configured for that axle) unless some level actually sets it, which is
  // exactly the signal AxleCamberDistribution needs to reproduce the pre-ticket 1.0 (no grip
  // change) no-op.
  result.camberFrontDegrees = firstNonNull(override!=null?override.camberFrontDegrees:null, packMetadata!=null?packMetadata.camberFrontDegrees:null, ivAdapted!=null?ivAdapted.camberFrontDegrees:null, physicallyDerived!=null?physicallyDerived.camberFrontDegrees:null);
  result.camberRearDegrees = firstNonNull(override!=null?override.camberRearDegrees:null, packMetadata!=null?packMetadata.camberRearDegrees:null, ivAdapted!=null?ivAdapted.camberRearDegrees:null, physicallyDerived!=null?physicallyDerived.camberRearDegrees:null);
  // MINECRAFT-532: no FALLBACK entry (mirrors brakeBiasFront/driveBiasFront above) - stays null
  // (treated as "off", see AxleDriveForceSharing's own doc) unless some level actually sets it.
  result.axleDriveForceSharing = firstNonNullBoolean(override!=null?override.axleDriveForceSharing:null, packMetadata!=null?packMetadata.axleDriveForceSharing:null, ivAdapted!=null?ivAdapted.axleDriveForceSharing:null, physicallyDerived!=null?physicallyDerived.axleDriveForceSharing:null);
  result.ackermannSteering = firstNonNullBoolean(override!=null?override.ackermannSteering:null, packMetadata!=null?packMetadata.ackermannSteering:null, ivAdapted!=null?ivAdapted.ackermannSteering:null, physicallyDerived!=null?physicallyDerived.ackermannSteering:null);
  result.gearRatioAware = firstNonNullBoolean(override!=null?override.gearRatioAware:null, packMetadata!=null?packMetadata.gearRatioAware:null, ivAdapted!=null?ivAdapted.gearRatioAware:null, physicallyDerived!=null?physicallyDerived.gearRatioAware:null);
  // Review finding (54547): validating packMetadata/ivAdapted/physicallyDerived individually
  // above (and override, already validated at config-load time by apply()'s own loop) only
  // proves each SOURCE is internally consistent on its own - it does not prove the actual
  // EFFECTIVE combination this method just composed above is. A field-by-field precedence chain
  // can legitimately pick a damping ratio from one source and a spring multiplier (vehicle-wide
  // or axle-specific) from a DIFFERENT source, each individually valid against ITS OWN source's
  // other fields, yet unstable together once resolved onto the same wheel - exactly the
  // suspensionDampingRatioCompression/Rebound-plus-cross-source-axle-multiplier case this
  // ticket's own "resolved/inherited combinations" acceptance requirement names. Validating the
  // final composed `result` here (the same combined travel-aware stability guard, run against
  // the tuple that will actually reach PhysicsBridge.stepGround) closes that gap - never trust
  // per-source validity as a substitute for validating what precedence actually produced.
  result.validate();
  return result;
 }
 /** Builds a {@code TwoBodyChassis.Config} from a resolved Tuning's {@code upperMassFraction}
  * (ticket comment 53236/53240) - always resolves to a value (0.5 fallback), unlike
  * {@link #selfRightingConfig}'s all-or-nothing gate, since an even split is a sensible default
  * for every vehicle rather than "feature off". Validates against the vehicle's REAL total mass
  * (not just f in isolation) so a vehicle whose actual mass makes a configured fraction unsafe
  * (either half under the practical minimum) fails loudly here rather than silently producing a
  * near-massless half body downstream. */
 public static io.github.brooswitminecraft.div.experimental.TwoBodyChassis.Config twoBodyConfig(Tuning resolved, double totalMassKg) {
  var config = new io.github.brooswitminecraft.div.experimental.TwoBodyChassis.Config(resolved.upperMassFraction);
  config.validateAgainstTotalMass(totalMassKg);
  return config;
 }
 /**
  * The tapered chassis ends an operator asked for, or {@code null} when square: square unless
  * {@code chassisEndTaperLength} is set and at least one rise is above zero (an unset rise means
  * that end stays square). Throws {@link IllegalArgumentException} for a half-set entry (a rise
  * or an underside raise with no taper) so the operator learns the entry did nothing.
  */
 public static ChassisEndTaper.Config chassisEndTaperConfig(Tuning resolved) {
  Double length = resolved.chassisEndTaperLength;
  double front = resolved.chassisEndTaperFrontRise != null ? resolved.chassisEndTaperFrontRise : 0;
  double rear = resolved.chassisEndTaperRearRise != null ? resolved.chassisEndTaperRearRise : 0;
  double raise = resolved.chassisEndTaperUndersideRaise != null ? resolved.chassisEndTaperUndersideRaise : 0;
  if (length == null) {
   if (front > 0 || rear > 0) throw new IllegalArgumentException("chassisEndTaperFrontRise/RearRise need chassisEndTaperLength");
   if (raise > 0) throw new IllegalArgumentException("chassisEndTaperUndersideRaise needs a chassis end taper");
   return null;
  }
  if (front == 0 && rear == 0) {
   if (raise > 0) throw new IllegalArgumentException("chassisEndTaperUndersideRaise needs a chassis end taper");
   return null;
  }
  return new ChassisEndTaper.Config(length, front, rear, raise);
 }
 /** {@link #resolved} with no pack-metadata/IV-adapted/physically-derived source yet available -
  * exactly today's two-level chain (operator override, then the documented fallback), until
  * those three sources actually exist. */
 public static Tuning resolved(String key) { return resolved(key, null, null, null); }
 /** Test-only seam (ticket comment 53184: tests must exercise an actual explicit operator entry,
  * not only the unconfigured-key case) - {@link #load} is the only other writer, and it needs a
  * live FML config directory a plain unit test cannot provide. Package-private: only this
  * package's own tests may call it. Leaves {@link #templates}/{@link #parts} untouched - use
  * {@link #setForTest(Map,Map,Map)} to control all three at once (e.g. to test {@code extends}
  * or part resolution in isolation). */
 static void setForTest(Map<String,Tuning> v) { vehicles = v; }
 /** Full three-namespace test seam (ticket 53518/MINECRAFT-505) - see {@link #setForTest(Map)}. */
 static void setForTest(Map<String,Tuning> templatesForTest, Map<String,Tuning> vehiclesForTest, Map<String,Tuning> partsForTest) {
  templates = templatesForTest; vehicles = vehiclesForTest; parts = partsForTest;
 }
 // Deliberately NOT a static field (ticket 53518 self-review): Gson is only ever needed inside
 // load()/readAndValidate()'s own file I/O, and plain unit tests load this class without
 // com.google.gson on their classpath at all (the full Gson dependency is only present on the
 // real moddev/NeoForge runtime classpath) - a static field initializer runs eagerly the moment
 // ANY test merely references Overrides at all (even one that never touches JSON), which would
 // throw NoClassDefFoundError for every single plain-unit-test call site, not just load()'s own.
 private static Gson gson() { return new GsonBuilder().setPrettyPrinting().create(); }
 private static Path configPath() { return FMLPaths.CONFIGDIR.get().resolve("dynamic-immersive-vehicles.json"); }
 /**
  * Fully validates an already-parsed {@link Config} - every entry in {@code templates}/{@code
  * vehicles}/{@code parts} (field-range validation via {@link Tuning#validate}) AND every entry's
  * own {@code extends} chain (unknown target / cycle, via {@link #effective}, eagerly resolved
  * once per entry here so a bad chain fails at load/reload time, not on some later vehicle's
  * first tick - ticket 53518's "invalid/unknown values" requirement). Never mutates {@link
  * #templates}/{@link #vehicles}/{@link #parts} itself - {@link #load} and {@link #apply} each
  * decide separately what to do with a successful validation, and specifically how to react to a
  * failure (throw vs. keep the last-known-good maps and report it). The parse-independent half of
  * the original combined method (MINECRAFT-521 self-review) - factored out so {@link #apply} can
  * run this exact same validation against a test-supplied {@link Config} with no file I/O/Gson
  * involved at all; see {@link #readAndValidate} for what still wraps this with the actual parse.
  */
 private static Config validateConfig(Config config) {
  if (config == null || config.vehicles() == null) throw new IllegalArgumentException("missing vehicles map");
  Map<String,Tuning> templatesRead = config.templates() != null ? config.templates() : Map.of();
  Map<String,Tuning> vehiclesRead = config.vehicles();
  Map<String,Tuning> partsRead = config.parts() != null ? config.parts() : Map.of();
  templatesRead.values().forEach(Tuning::validate);
  vehiclesRead.values().forEach(Tuning::validate);
  partsRead.values().forEach(Tuning::validate);
  // Resolve every entry's extends chain now, against THIS candidate's own templatesRead (never
  // the currently-active static `templates` - the other effective(Tuning) overload) - a reload
  // must validate the new file entirely on its own terms before anything about it is trusted,
  // exactly like every other field check above. Nothing is swapped into the active statics
  // until this whole method returns successfully.
  //
  // Review finding (John's comment 53539): validating only each entry's own RAW fields (just
  // above) is not enough for a coupled check - selfRightFadeEndDegrees > selfRightFadeStartDegrees
  // is the one example today - since a child and its template can each independently pass their
  // own raw validate() while the MERGED (effective) combination is invalid (e.g. a child sets
  // only a fadeEndDegrees that is smaller than a fadeStartDegrees it inherits from its template -
  // each value is independently in-range, but the pairing isn't). So the merged result itself is
  // validated too, immediately after resolving the chain - a merge that is invalid fails loudly
  // at load/reload time, not silently downstream.
  for (var t : templatesRead.values()) effective(t, templatesRead, new HashSet<>()).validate();
  for (var t : vehiclesRead.values()) effective(t, templatesRead, new HashSet<>()).validate();
  for (var t : partsRead.values()) {
   var merged = effective(t, templatesRead, new HashSet<>());
   merged.validate();
   merged.validateSupportedForPart(); // review 53556: reject an inert (unsupported) part field loudly
  }
  return new Config(templatesRead, withoutOldQuadExample(vehiclesRead), partsRead);
 }
 private static final String OLD_QUAD_EXAMPLE = "mtsofficialpack:quad";
 /**
  * Up to experimental.10 a fresh config file came with a self-right entry for this one ATV, which
  * nobody chose and which would now switch off the help every narrow vehicle gets
  * ({@link RollStability}). It is left out while it still says exactly what was written then. With
  * anything in it changed or added it is somebody's own setting and counts like any other.
  */
 private static Map<String, Tuning> withoutOldQuadExample(Map<String, Tuning> vehicles) {
  Tuning entry = vehicles.get(OLD_QUAD_EXAMPLE);
  if (entry == null || !gson().toJson(entry).equals(gson().toJson(oldQuadExample()))) return vehicles;
  var kept = new HashMap<>(vehicles);
  kept.remove(OLD_QUAD_EXAMPLE);
  return kept;
 }
 static Tuning oldQuadExample() {
  var t = new Tuning();
  t.selfRightStrength=200.0; t.selfRightDamping=80.0; t.selfRightMaxTorque=600.0;
  t.selfRightFadeStartDegrees=10.0; t.selfRightFadeEndDegrees=50.0;
  return t;
 }
 /** Parses {@code path} then runs it through {@link #validateConfig} - the checked-exception path
  * {@link #load} uses directly (a broken fresh-install file must fail loudly at startup). */
 private static Config readAndValidate(Path path) throws IOException {
  Config config = gson().fromJson(Files.readString(path), Config.class);
  return validateConfig(config);
 }
 /**
  * Test-only seam (MINECRAFT-521 self-review: the ticket requires an actual invalid-reload-
  * retains-last-known-good regression, not only {@code Tuning.validate()} throwing in isolation) -
  * the exact same validate-then-swap-or-reject logic {@link #reload} uses, against a caller-
  * supplied {@link Config} instead of one parsed from {@link #configPath}'s file, so a plain unit
  * test can install a known-good state, "reload" an invalid one, and assert the known-good state
  * was retained - with no live FML config directory or Gson needed at all. {@code configSupplier}
  * throwing (standing in for a real parse failure, the same substitution
  * {@code GroundSurfaceOverridesTest} already uses for its own loader) is treated exactly like a
  * validation failure: last-known-good, never a partial/garbage apply.
  */
 static ReloadResult apply(java.util.function.Supplier<Config> configSupplier) {
  try {
   Config config = validateConfig(configSupplier.get());
   templates = Map.copyOf(config.templates());
   vehicles = Map.copyOf(config.vehicles());
   parts = Map.copyOf(config.parts());
   return ReloadResult.ok(vehicles.size(), parts.size());
  } catch (RuntimeException ex) {
   // No configPath() call here (self-review fix): apply() is also the test seam, called directly
   // against a caller-supplied Config/Supplier with no live FML config directory at all -
   // configPath() itself throws (FMLPaths.CONFIGDIR.get() is null outside a real FML runtime) if
   // referenced from this generic message, masking the real validation failure with an unrelated
   // NPE. ex's own message already names what actually went wrong; reload()'s caller only ever
   // needs that, not a restated path it already knows (it's the one who called reload()).
   return ReloadResult.failed("Cannot reload: " + ex.getMessage());
  }
 }
 static void load() {
  Path path = configPath();
  try {
   if (!Files.exists(path)) {
    Files.writeString(path, gson().toJson(new Config(Map.of(), Map.of("packid:vehicle", new Tuning()), Map.of())));
   }
   Config config = readAndValidate(path);
   templates = Map.copyOf(config.templates());
   vehicles = Map.copyOf(config.vehicles());
   parts = Map.copyOf(config.parts());
  } catch (IOException | RuntimeException ex) {
   throw new IllegalStateException("Cannot load " + path + ": " + ex.getMessage(), ex);
  }
 }
 /**
  * Non-throwing hot-reload (ticket 53518/MINECRAFT-505's core ask) - re-reads and fully
  * validates {@link #configPath}'s current contents via {@link #apply}, the same validation
  * {@link #load}'s own {@link #readAndValidate} runs, but on ANY failure (missing/malformed JSON, an out-of-range field, an
  * unknown {@code extends} target, a cycle) leaves {@link #templates}/{@link #vehicles}/
  * {@link #parts} completely untouched - last-known-good, per the ticket's explicit "retain
  * last-known-good on errors" requirement - and returns a {@link ReloadResult} describing the
  * failure instead of throwing, so a bad edit while the server is live cannot itself crash or
  * destabilize anything already running. Only ever SWAPS the three map references on success
  * (never mutates an existing map in place) - any {@code Tuning} object a caller is already
  * holding from a previous {@link #resolved}/{@link #resolvedPart} call is a value snapshot
  * unaffected by this swap either way; propagating a successful reload into already-active
  * vehicle instances is {@code PhysicsBridge.reloadOverrides}'s job, not this method's - this
  * method only ever changes what a FUTURE {@link #resolved}/{@link #resolvedPart} call sees.
  */
 public static ReloadResult reload() {
  // Delegates to the test-seam apply() above (MINECRAFT-521 self-review) - identical
  // validate-then-swap-or-reject behavior, just reached through the real file instead of a
  // caller-supplied Config. A checked IOException from the parse itself (e.g. the file was
  // deleted between calls) must still produce the same last-known-good failure apply() already
  // gives a RuntimeException - apply()'s Supplier<Config> contract has no checked-exception
  // channel, so it is converted to UncheckedIOException here and unwrapped into apply()'s normal
  // RuntimeException catch, not raised past this method.
  return apply(() -> {
   try {
    return gson().fromJson(Files.readString(configPath()), Config.class);
   } catch (IOException ex) {
    throw new java.io.UncheckedIOException(ex);
   }
  });
 }
 /** Outcome of a {@link #reload} call - {@code success} false means the previous
  * templates/vehicles/parts maps are UNCHANGED (last-known-good), never partially applied. */
 public record ReloadResult(boolean success, String message, int vehicleCount, int partCount) {
  static ReloadResult ok(int vehicleCount, int partCount) {
   return new ReloadResult(true, "reloaded "+vehicleCount+" vehicle override(s), "+partCount+" part override(s)", vehicleCount, partCount);
  }
  static ReloadResult failed(String message) { return new ReloadResult(false, message, -1, -1); }
 }
}
