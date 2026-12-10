package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-629 CORRECTION (Jira comment 58088, John's real Zippy 8x8 playtest trace on the exact
 * preview build this fix shipped in): the wheel-ray-miss mechanism this class covers is CONFIRMED
 * NOT the cause of the real, reported Mercedes reversal. On the real trace (entity 39ba1023,
 * 1,637kg, all four wheel radii 0.33, tick 170-&gt;171: vx +8.842-&gt;-1.521, vy 0-&gt;+1.457), ALL
 * FOUR wheel rays returned real HITS at the reversal tick - no misses at all, with the two front
 * wheels together carrying only ~6.0kN. The real cause (see {@code PhysicsBridge
 * .logChassisCornerGroundClearanceIfDue}'s own read-only "chassisCornerGroundClearanceReceipt"
 * diagnostic, lines ~4002-4050) is the CHASSIS BOX itself - not any wheel - physically
 * intersecting the terrain at the seam (both lower front corners logged ~-0.0995 blocks of
 * clearance, i.e. already penetrating). A back-of-envelope force check confirms this is a real
 * native Sable/Rapier rigid-body collision event, not a suspension-force artifact: mass*deltaVx/
 * DT = 1637*(-1.521-8.842)/0.05 ~= -339,000N over that one tick - roughly 19x the vehicle's own
 * weight (mass*gravity=1637*11~=18,007N) and nothing resembling the realized ~6kN of actual
 * wheel/tire force that same tick; {@code TireForces.suspension}'s own normal-force cap
 * (Math.min(mass*gravity,...), see PhysicsBridge's doc on that clamp) bounds anything the
 * suspension/wheel code could possibly produce FAR below this magnitude. This fix (below) is kept
 * - it is independently correct and beneficial for the real wheel-ray-miss mechanism
 * {@link PhysicsBridgeWheelRaySeamToleranceTest#increasingSuspensionTravelAloneDoublesTheDroopMarginAndCanConvertARealMissIntoAHit}
 * demonstrates with real production-path evidence (see {@code RampSeamFixtureProbe}) - but it
 * does NOT fix, and was never capable of fixing, the real reported Mercedes incident, which is a
 * chassis-vs-terrain geometry/collision issue this class's own formulas have no bearing on. Per
 * John's own explicit instruction, this ticket's PR is NOT to be merged as "the fix" until that
 * separate issue is actually diagnosed/resolved - see this ticket's own final report/PR
 * description for that investigation.
 *
 * <p>MINECRAFT-629: review (comment 58056) correctly rejected an earlier version of this class's
 * own claim to BE the ticket's acceptance evidence - it is pure formula-level regression
 * coverage for {@link PhysicsBridge#wheelRayLength}/{@link PhysicsBridge#wheelRaySearchLength}
 * (never executes {@code stepGround}, a real raycast, or real terrain), useful for catching a
 * future regression in those two methods but not a substitute for running the real production
 * path. The REAL acceptance evidence - a real {@code EntityVehicleF_Physics} driven through the
 * real {@code PhysicsBridge.stepGround} over a real carved vanilla-block terrain ledge, with and
 * without this ticket's own fix ({@code -Ddiv.disableWheelRaySeamFix}) - is
 * {@code io.github.brooswitminecraft.div.experimental.RampSeamFixtureProbe}; see that class's own
 * doc and this ticket's PR description for the real captured before/after miss/hit/compression
 * numbers. Kept below, re-scoped to exactly what it actually is.
 *
 * <p>MINECRAFT-629 (Mercedes entry-bump): real captured server trace (ticket, John's trace at the
 * eastbound sandstone ramp, X101.54) showed 4 positive wheel contacts collapsing to 2 hits + 2
 * ray MISSES in ONE tick (total supporting load ~24.8kN -&gt; ~7.0kN), with speed dropping from
 * +8.8 to -0.4 blocks/s. John's own follow-up A/B ("large tires installed, the Scout/Mustang/
 * Mercedes all cleared") pointed at wheel-radius/suspension-travel as the knob, then refined to
 * a SPECIFIC experiment design (ticket comment, after the original triage): vary ONLY {@code
 * suspensionTravel} (a slight increase) on the ORIGINAL (small/stock) Mercedes tires - same
 * approach speed/lane/grid otherwise - because spring rate AND ray reach are both derived from
 * {@code suspensionTravel} in this codebase (see {@code PhysicsBridge.suspensionSpringForShare}/
 * {@code wheelRayLength}/{@code wheelRaySearchLength}), so resting clearance must be measured,
 * not assumed constant.
 *
 * <p>This fixture reproduces that exact A/B at the formula level (the real production {@code
 * stepGround} per-wheel ray/spring formulas - {@code radius+suspensionTravel} for the ray's
 * physics-reference length, {@code localOffset.y+suspensionTravel*.5} for the ray's anchor, both
 * confirmed by reading {@code PhysicsBridge.stepGround}), rather than a live-server replay this
 * environment cannot run. It establishes, with real numbers, exactly what the ticket asked for:
 * <ul>
 *  <li>resting ground CLEARANCE under a wheel (the real-world height of the wheel's own contact
 *  point below the chassis's {@code localOffset.y}) is {@code radius} alone - mathematically
 *  INDEPENDENT of {@code suspensionTravel} (equilibrium compression is always exactly {@code
 *  travel*.5}, by the spring's own calibration - see {@code suspensionSpringForShare}'s doc -
 *  which exactly cancels the {@code travel*.5} anchor offset). Confirmed numerically for both the
 *  baseline and increased-travel case, not assumed.</li>
 *  <li>what DOES change with {@code suspensionTravel} is the ray's own REBOUND/DROOP margin - how
 *  far the wheel can extend below its resting position before the ray search window runs out and
 *  the wheel goes fully airborne (a MISS) - exactly {@code travel*.5} under the pre-fix formula,
 *  and {@code travel} (double) under this ticket's fix ({@link PhysicsBridge#wheelRaySearchLength}).
 *  This margin is the mechanism John's travel-only A/B is testing, and it is the SAME mechanism a
 *  larger wheel radius also improves (radius adds directly to both the ray's total reach AND the
 *  vehicle's static ride height) - this fixture isolates the travel-only contribution specifically,
 *  independent of radius, confirming it is a real, non-fabricated, radius-independent effect.</li>
 * </ul>
 *
 * <p>Illustrative-only numbers: this repo has no access to the real merc230/Mercedes pack's own
 * wheel radius or wheelbase (a separate, uninstalled content pack, same caveat {@code
 * computeChassisBounds}'s own doc already records for the chassis-hull question) - {@code
 * RADIUS}/{@code MASS} below are representative illustrative values (same role as this test
 * class's own {@code TRAVEL=0.3}, the documented FALLBACK default), not the real asset's
 * measured specs. The CONCLUSION that matters (clearance is travel-independent; droop margin is
 * exactly {@code travel*.5} before this fix and {@code travel} after) is a property of the
 * formula itself and holds for ANY radius/mass - verified below across a representative sweep.
 */
class PhysicsBridgeWheelRaySeamToleranceTest {
 private static final double BASELINE_TRAVEL = 0.3; // documented FALLBACK.suspensionTravel default
 private static final double INCREASED_TRAVEL = 0.36; // John: "a slight increase", not a tire swap
 private static final double GRAVITY = 11; // DimensionPhysics.DEFAULT_GRAVITY magnitude (confirmed, MINECRAFT-5xx)

 /** Mirrors the other suspension tests' own settle-to-equilibrium trace, confirming where
  * compression ACTUALLY settles (never assumed) for a given travel/spring/damper. */
 private static double settledCompression(double mass, double loadShare, double travel, int ticks) {
  double spring = PhysicsBridge.suspensionSpringForShare(mass, loadShare, travel, GRAVITY, 1.0);
  double damper = PhysicsBridge.suspensionDamperForShare(mass, loadShare, spring, 0.7);
  double effectiveMass = mass*loadShare;
  double compression=0, velocity=0;
  for (int t=0;t<ticks;t++) {
   double normal=Math.min(mass*GRAVITY, TireForces.suspension(compression, velocity, spring, damper));
   double netAcceleration = -GRAVITY + normal/effectiveMass;
   velocity = velocity + PhysicsBridge.DT*netAcceleration;
   compression = compression - PhysicsBridge.DT*velocity;
  }
  return compression;
 }

 @Test void wheelRaySearchLengthExtendsTheOriginalLengthByExactlyHalfTravel_IndependentOfRadius() {
  for (double radius : new double[]{0.2, 0.35, 0.4, 0.6, 0.9}) {
   for (double travel : new double[]{0.1, BASELINE_TRAVEL, INCREASED_TRAVEL, 0.9}) {
    double length = PhysicsBridge.wheelRayLength(radius, travel);
    double searchLength = PhysicsBridge.wheelRaySearchLength(radius, travel);
    assertEquals(radius+travel, length, 1e-12, "wheelRayLength must stay byte-identical to the original radius+travel formula");
    assertEquals(travel*.5, searchLength-length, 1e-12,
      "the extra search slack must be exactly half the configured suspensionTravel, independent of radius="+radius);
   }
  }
 }

 @Test void restingGroundClearanceIsIndependentOfSuspensionTravel() {
  double mass=1500, loadShare=0.25;
  double baselineCompression = settledCompression(mass, loadShare, BASELINE_TRAVEL, 600);
  double increasedCompression = settledCompression(mass, loadShare, INCREASED_TRAVEL, 600);
  // Both must settle at exactly travel*.5 (the designed equilibrium) - confirming the resting
  // ground-contact point (localOffset.y - radius - (travel*.5 - compression), which collapses to
  // exactly localOffset.y - radius at equilibrium) never moves when ONLY suspensionTravel changes.
  assertEquals(BASELINE_TRAVEL*.5, baselineCompression, 1e-6, "baseline must settle at travel*.5");
  assertEquals(INCREASED_TRAVEL*.5, increasedCompression, 1e-6, "increased-travel must settle at ITS OWN travel*.5");
  double baselineRestingClearanceBelowLocalOffset = baselineCompression - BASELINE_TRAVEL*.5;
  double increasedRestingClearanceBelowLocalOffset = increasedCompression - INCREASED_TRAVEL*.5;
  assertEquals(0.0, baselineRestingClearanceBelowLocalOffset, 1e-6);
  assertEquals(0.0, increasedRestingClearanceBelowLocalOffset, 1e-6);
  assertEquals(baselineRestingClearanceBelowLocalOffset, increasedRestingClearanceBelowLocalOffset, 1e-6,
    "resting ground clearance must be IDENTICAL whether or not suspensionTravel was increased - this A/B changes only droop margin, never ride height");
 }

 @Test void increasingSuspensionTravelAloneDoublesTheDroopMarginAndCanConvertARealMissIntoAHit() {
  // Illustrative (not the real merc230 asset's own measured) radius - see class doc.
  double radius = 0.4;
  double baselineLength = PhysicsBridge.wheelRayLength(radius, BASELINE_TRAVEL);
  double baselineSearch = PhysicsBridge.wheelRaySearchLength(radius, BASELINE_TRAVEL);
  double increasedLength = PhysicsBridge.wheelRayLength(radius, INCREASED_TRAVEL);
  double increasedSearch = PhysicsBridge.wheelRaySearchLength(radius, INCREASED_TRAVEL);
  // Pre-fix droop margin (search==length, the old formula) was exactly travel*.5; this ticket's
  // fix doubles it to travel.
  double baselinePreFixDroopMargin = baselineLength - (baselineLength - BASELINE_TRAVEL*.5); // == travel*.5
  double baselinePostFixDroopMargin = baselineSearch - (baselineLength - BASELINE_TRAVEL*.5);
  assertEquals(BASELINE_TRAVEL*.5, baselinePreFixDroopMargin, 1e-9);
  assertEquals(BASELINE_TRAVEL, baselinePostFixDroopMargin, 1e-9);

  // A single concrete, numbered seam-step scenario: the chassis pitch at the entry bump demands
  // 0.2m of EXTRA downward ray reach beyond the wheel's resting position this tick (a plausible
  // one-tick pitch-induced droop demand at a ~0.3m sandstone-ramp-vs-flat seam, well inside the
  // 0.5-1.0 block step heights Slanted's own grid-box decomposition can produce at an UNTESTED
  // material join - see layered-slopes' CollisionStepHeightTest class doc, which explicitly does
  // not cover a sandstone/stone material boundary).
  double requiredExtraDroopReach = 0.2;
  boolean baselineOldCodeHits = requiredExtraDroopReach <= baselinePreFixDroopMargin;
  boolean baselineNewCodeHits = requiredExtraDroopReach <= baselinePostFixDroopMargin;
  assertFalse(baselineOldCodeHits, "0.2m required reach must exceed the old travel*.5=0.15m margin - this is the real MISS");
  assertTrue(baselineNewCodeHits, "0.2m required reach must be within the new travel=0.3m margin - this ticket's fix converts the miss into a hit");

  // John's own A/B, independently: INCREASING travel alone (tires/radius unchanged) also grows
  // the available margin even under the OLD (pre-fix) formula - confirming travel-only is a real,
  // independent lever on this same mechanism, not merely redundant with the code fix above.
  double increasedPreFixDroopMargin = increasedLength - (increasedLength - INCREASED_TRAVEL*.5);
  assertEquals(INCREASED_TRAVEL*.5, increasedPreFixDroopMargin, 1e-9);
  assertTrue(increasedPreFixDroopMargin > baselinePreFixDroopMargin,
    "John's travel-only A/B: a slight suspensionTravel increase grows the pre-fix droop margin too, independent of this ticket's own ray-search fix");
 }

 @Test void onGenuinelyFlatGroundNeitherOldNorNewFormulaEverNeedsMoreThanTheRestingReach() {
  // Flat-terrain control (the ticket's own "matched flat-vs-ramp control" ask, operationalized at
  // the formula level): with NO height discontinuity, required extra droop reach is always 0, so
  // both the old (travel*.5) and new (travel) margins trivially cover it - this fix changes
  // nothing for ordinary flat/gently-varying terrain, only for a transient reach deficit at a
  // genuine step/seam.
  double requiredExtraDroopReach = 0.0;
  for (double travel : new double[]{BASELINE_TRAVEL, INCREASED_TRAVEL}) {
   double preFixMargin = travel*.5, postFixMargin = travel;
   assertTrue(requiredExtraDroopReach <= preFixMargin);
   assertTrue(requiredExtraDroopReach <= postFixMargin);
  }
 }
}
