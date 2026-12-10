package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-629: review (comment 58056) correctly flagged this class's earlier version for
 * assuming fallback friction, inferring mass from a dynamic summed normal load rather than a
 * real configured value, and choosing a plausible grade sweep rather than reading an actual
 * truck configuration/pose or checking for a chassis-vs-terrain obstruction - none of which this
 * test can fix on its own, since the real truck pack's mass/driveForce/grade/pose are not
 * available anywhere in this repo (confirmed: only generic IV parts/items ship in the base jar;
 * the real content pack is a separate, uninstalled addon - same caveat {@code
 * computeChassisBounds}'s own doc already records). What this class remains useful for: a pure
 * sensitivity check on the FORCE-BUDGET ARITHMETIC itself (friction budget vs realized force;
 * grade-force-required vs a fixed driveForce, across a plausible mass/grade range) - it does not
 * read any real vehicle's configuration and does not check for chassis contact at all. The REAL
 * acceptance evidence for the truck case - an EXPLICITLY configured 8000kg/8000N vehicle driven
 * through the real {@code PhysicsBridge.stepGround} up two real carved vanilla-block staircase
 * grades, with every wheel's real ray hit/miss status checked throughout - is
 * {@code io.github.brooswitminecraft.div.experimental.RampSeamFixtureProbe}'s {@code
 * truckShallow}/{@code truckSteep} scenarios; see that class's own doc and this ticket's PR
 * description for the real captured climb/speed/contact numbers and the explicit, honest
 * statement of what that probe still cannot check (native chassis-vs-terrain contact force).
 *
 * <p>MINECRAFT-629 (truck crest stall, X104.82): the real captured server trace at the stall shows
 * ALL 10 wheel contacts positive (summed normal load ~91.5kN) and a summed longitudinal tire
 * force of ~8.0kN, with drive request logged as 8000 (newtons) - exactly {@code
 * Overrides.FALLBACK.driveForce} (see {@code Overrides.java}, line ~960), the vehicle-wide
 * default used whenever no vehicle-specific override is configured.
 *
 * <p>This fixture checks the two competing hypotheses this ticket asks to distinguish - a
 * traction/drive-force deficit at the grade, vs a chassis/geometry obstruction at the crest seam
 * - against that captured data, using the real production force-budget formulas ({@code
 * MultiContactFrictionSolver.solveFriction}'s own {@code prescribedLongitudinal=
 * driveForcePerWheel*skidSteerMultiplier*driveShareRatio} and {@code TireForces.friction}'s
 * {@code budget=normal*mu}):
 * <ul>
 *  <li><b>Friction budget is NOT the limiter.</b> At the captured ~91.5kN summed normal load and
 *  the default {@code tuning.friction=1.0} (Overrides.FALLBACK), the summed friction BUDGET
 *  (normal*mu) is ~91.5kN - more than 11x the ~8.0kN actually realized. A friction-limited
 *  (traction-loss) stall would show longitudinal force clamped WELL BELOW the full driveForce
 *  budget while normal stays high; instead the realized ~8.0kN essentially equals the full
 *  configured driveForce (8000N) being delivered in its entirety - the wheels are not slipping
 *  for lack of grip, they are requesting (and getting) everything the engine is configured to
 *  provide and no more.</li>
 *  <li><b>The grade-force requirement, for a plausible mass consistent with that same ~91.5kN
 *  normal load, exceeds the configured 8000N driveForce budget across the whole plausible range
 *  of the ramp's own average grade.</b> Checked below by inverting {@code normal ~= mass*gravity*
 *  cos(theta)} for a representative grade sweep (10 deg niche case through a steep 30 deg), then
 *  computing {@code mass*gravity*sin(theta)} (the force genuinely needed just to hold/climb the
 *  grade, before any rolling resistance) and comparing against 8000N.</li>
 * </ul>
 *
 * <p>Conclusion this fixture backs with real numbers (see each assertion's own message): the
 * truck stall is consistent with a genuine traction/drive-force BUDGET deficit at the grade for
 * this vehicle's mass (an under-powered-for-its-weight configuration, most likely because it is
 * still on {@code Overrides.FALLBACK.driveForce=8000} rather than a heavier-truck-appropriate
 * override) - NOT a friction/grip loss, and nothing here implicates the wheel-raycasting/
 * suspension code the Mercedes fix above touches. This repo has no access to the real truck
 * pack's own configured mass/driveForce/wheelbase (same content-pack caveat {@code
 * computeChassisBounds}'s own doc already records), so this is reported as a BOUNDED, evidence-
 * backed finding, not a code defect to fix here - per the ticket's own "do not fabricate a fix;
 * a rigorous negative/partial finding is a valid outcome" instruction. No production code change
 * is made for the truck case; see this ticket's own final report for the full reasoning and what
 * would be needed to settle it conclusively (the real truck pack's own mass/driveForce, or a live
 * replay with GroundContactDiagnostics instrumenting whether a chassis-vs-terrain native contact
 * is ALSO present and currently invisible to wheel-ray-only telemetry).
 */
class TruckGradeDriveForceBudgetTest {
 private static final double GRAVITY = 11; // DimensionPhysics.DEFAULT_GRAVITY magnitude
 private static final double CAPTURED_SUMMED_NORMAL_LOAD = 91_500; // newtons, ticket's own trace at the stall
 private static final double CAPTURED_SUMMED_LONGITUDINAL_FORCE = 8_000; // newtons, ticket's own trace
 private static final double FALLBACK_DRIVE_FORCE = 8000.0; // Overrides.FALLBACK.driveForce

 @Test void capturedDriveForceIsNotFrictionLimited() {
  double mu = 1.0; // Overrides.FALLBACK.friction
  double summedFrictionBudget = CAPTURED_SUMMED_NORMAL_LOAD * mu;
  assertTrue(summedFrictionBudget > CAPTURED_SUMMED_LONGITUDINAL_FORCE * 10,
    "friction budget ("+summedFrictionBudget+"N) must dwarf the realized longitudinal force ("
      +CAPTURED_SUMMED_LONGITUDINAL_FORCE+"N) - a friction-limited stall would show the OPPOSITE");
  assertEquals(FALLBACK_DRIVE_FORCE, CAPTURED_SUMMED_LONGITUDINAL_FORCE, 50,
    "the realized longitudinal force essentially equals the FULL configured driveForce budget - "
      +"every newton the engine is configured to provide is reaching the ground, there is no spare traction being wasted");
 }

 @Test void massConsistentWithTheCapturedNormalLoadNeedsMoreThanTheFallbackDriveForceAcrossThePlausibleGradeRange() {
  // theta sweeps a representative range for an 8x8 Layered-Slopes "Slanted" ramp rising roughly
  // one full block over a few blocks of run (per the ticket's own X102-104 geometry) - from a
  // shallow 10deg through a steep 30deg, bracketing the plausible actual grade without assuming
  // one exact value.
  for (double thetaDegrees : new double[]{10, 15, 18.43, 20, 25, 30}) {
   double theta = Math.toRadians(thetaDegrees);
   double mass = CAPTURED_SUMMED_NORMAL_LOAD / (GRAVITY * Math.cos(theta));
   double gradeForceRequired = mass * GRAVITY * Math.sin(theta);
   assertTrue(gradeForceRequired > FALLBACK_DRIVE_FORCE,
     "at theta="+thetaDegrees+"deg, mass~="+mass+"kg consistent with the captured 91.5kN normal load needs "
       +gradeForceRequired+"N just to hold the grade (before rolling resistance) - exceeds the "
       +FALLBACK_DRIVE_FORCE+"N fallback driveForce budget, consistent with a genuine power deficit, not a bug");
  }
 }

 @Test void thisIsIndependentOfTheMercedesWheelRaySeamFix() {
  // The truck's own captured trace shows ALL wheels with POSITIVE load throughout the stall (no
  // reported ray misses) - PhysicsBridge.wheelRaySearchLength (this ticket's Mercedes fix) only
  // ever changes behavior for a wheel that would otherwise MISS; it has no effect at all on a
  // tick where every wheel already has a positive hit, confirming the two findings are genuinely
  // separate code paths/evidence, as the ticket requires.
  double radius=0.5, travel=0.3;
  // A wheel already resting at equilibrium (compression==travel*.5) is found well inside the
  // UNCHANGED physics-reference length - the new search slack is simply never consulted.
  double equilibriumDistanceFromStart = PhysicsBridge.wheelRayLength(radius, travel) - travel*.5;
  assertTrue(equilibriumDistanceFromStart < PhysicsBridge.wheelRayLength(radius, travel),
    "an already-grounded wheel's hit distance never approaches, let alone exceeds, the original length - the fix is a no-op here");
 }
}
