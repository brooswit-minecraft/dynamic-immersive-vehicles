package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-629: focused regression coverage for the wheel-ray reach fix ({@link
 * PhysicsBridge#wheelRayLength} / {@link PhysicsBridge#wheelRaySearchLength}), the load a hit
 * in the new search slack produces through {@link TireForces#suspension}, and whether that hit
 * counts as grounded ({@link PhysicsBridge#wheelHitCountsAsGrounded}).
 *
 * <p>Formula-level only: these tests never run {@code stepGround}, a raycast or real terrain, so
 * they guard the two pure methods and the force path's sign/clamp behavior, not the in-game
 * outcome. Scope note: John's real Zippy 8x8 playtest on an earlier build of this fix showed the
 * reported Mercedes speed reversal itself was a chassis-box collision with all four wheel rays
 * already hitting, so this fix is about wheel-ray misses at seams, not that reversal.
 */
class PhysicsBridgeWheelRaySeamToleranceTest {
 private static final double BASELINE_TRAVEL = 0.3; // documented FALLBACK.suspensionTravel default
 private static final double INCREASED_TRAVEL = 0.36; // John's travel-only A/B: "a slight increase"
 private static final double GRAVITY = 11; // DimensionPhysics.DEFAULT_GRAVITY magnitude
 private static final double MASS = 1637; // John's logged Mercedes mass
 private static final double RADIUS = 0.33; // John's logged Mercedes wheel radius

 /** Settles one quarter-car to equilibrium with the real spring/damper calibration. */
 private static double settledCompression(double mass, double loadShare, double travel, int ticks) {
  double spring = PhysicsBridge.suspensionSpringForShare(mass, loadShare, travel, GRAVITY, 1.0);
  double damper = PhysicsBridge.suspensionDamperForShare(mass, loadShare, spring, 0.7);
  double effectiveMass = mass*loadShare;
  double compression=0, velocity=0;
  for (int t=0;t<ticks;t++) {
   double normal=Math.min(mass*GRAVITY, TireForces.suspension(compression, velocity, spring, damper));
   velocity = velocity + PhysicsBridge.DT*(-GRAVITY + normal/effectiveMass);
   compression = compression - PhysicsBridge.DT*velocity;
  }
  return compression;
 }

 @Test void referenceLengthIsUnchangedAndSearchAddsExactlyHalfTravel() {
  for (double radius : new double[]{0.2, RADIUS, 0.4, 0.6, 0.9}) {
   for (double travel : new double[]{0.1, BASELINE_TRAVEL, INCREASED_TRAVEL, 0.9}) {
    double length = PhysicsBridge.wheelRayLength(radius, travel);
    double searchLength = PhysicsBridge.wheelRaySearchLength(radius, travel);
    assertEquals(radius+travel, length, 1e-12, "wheelRayLength must stay the original radius+travel formula");
    assertEquals(travel*.5, searchLength-length, 1e-12, "search slack must be half the configured travel, radius="+radius);
   }
  }
 }

 @Test void restingCompressionIsHalfTravelSoDroopMarginDoublesFromHalfTravelToTravel() {
  for (double travel : new double[]{BASELINE_TRAVEL, INCREASED_TRAVEL}) {
   double rest = settledCompression(MASS, 0.25, travel, 600);
   assertEquals(travel*.5, rest, 1e-6, "must settle at the designed travel*.5 equilibrium");
   double restHitDistance = PhysicsBridge.wheelRayLength(RADIUS, travel) - rest;
   double oldDroopMargin = PhysicsBridge.wheelRayLength(RADIUS, travel) - restHitDistance;
   double newDroopMargin = PhysicsBridge.wheelRaySearchLength(RADIUS, travel) - restHitDistance;
   assertEquals(travel*.5, oldDroopMargin, 1e-6, "old single-length ray: only half the travel of droop before a miss");
   assertEquals(travel, newDroopMargin, 1e-6, "with search slack: the full travel of droop before a miss");
  }
 }

 @Test void hitInsideTheOldReachKeepsItsOriginalCompression() {
  double travel=BASELINE_TRAVEL;
  double length = PhysicsBridge.wheelRayLength(RADIUS, travel);
  // stepGround still computes compression as length-hitDistance against the unchanged reference,
  // so every hit at or inside the old reach sees exactly the compression (and load) it did before.
  for (double hitDistance : new double[]{length, length-0.05, length-travel*.5, length-travel}) {
   double compression = length - hitDistance;
   assertEquals(RADIUS+travel-hitDistance, compression, 1e-12);
   assertTrue(compression >= 0);
  }
 }

 @Test void hitOnlyInTheNewSlackCarriesNoLoadUnlessClosingFast() {
  double travel=BASELINE_TRAVEL;
  double spring = PhysicsBridge.suspensionSpringForShare(MASS, 0.25, travel, GRAVITY, 1.0);
  double damper = PhysicsBridge.suspensionDamperForShare(MASS, 0.25, spring, 0.7);
  double length = PhysicsBridge.wheelRayLength(RADIUS, travel);
  double searchLength = PhysicsBridge.wheelRaySearchLength(RADIUS, travel);
  for (double hitDistance = length+0.01; hitDistance <= searchLength; hitDistance += 0.02) {
   double compression = length - hitDistance;
   assertTrue(compression < 0 && compression >= -travel*.5, "slack hits have compression in [-travel/2, 0)");
   assertEquals(0.0, TireForces.suspension(compression, 0, spring, damper), 0.0, "at rest: no load, never tensile");
   assertEquals(0.0, TireForces.suspension(compression, 0.5, spring, damper), 0.0, "rebounding: no load, never tensile");
  }
  // Closing on the ground faster than break-even, the compression-side damper outweighs the
  // negative spring term and the slack hit carries some load. Pinned so a change here is deliberate.
  double deepest = length - searchLength;
  double breakEvenNormalSpeed = deepest*spring/damper; // negative: anchor moving toward the ground
  assertEquals(0.0, TireForces.suspension(deepest, breakEvenNormalSpeed*0.5, spring, damper), 0.0);
  assertTrue(TireForces.suspension(deepest, breakEvenNormalSpeed*2, spring, damper) > 0);
 }

 @Test void unloadedExtraReachHitIsNotGroundedButEveryOldReachHitStillIs() {
  double travel=BASELINE_TRAVEL;
  double spring = PhysicsBridge.suspensionSpringForShare(MASS, 0.25, travel, GRAVITY, 1.0);
  double damper = PhysicsBridge.suspensionDamperForShare(MASS, 0.25, spring, 0.7);
  double length = PhysicsBridge.wheelRayLength(RADIUS, travel);
  double searchLength = PhysicsBridge.wheelRaySearchLength(RADIUS, travel);
  // Same chain stepGround runs: hit distance -> compression -> capped load -> grounded decision.
  java.util.function.BiFunction<Double,Double,Boolean> grounded = (hitDistance, normalSpeed) -> {
   double compression = length - hitDistance;
   double normal = Math.min(MASS*GRAVITY, TireForces.suspension(compression, normalSpeed, spring, damper));
   return PhysicsBridge.wheelHitCountsAsGrounded(compression, normal);
  };
  for (double hitDistance = length+0.01; hitDistance <= searchLength; hitDistance += 0.02) {
   assertFalse(grounded.apply(hitDistance, 0.0), "zero-load extra-reach hit at rest must behave like the old miss");
   assertFalse(grounded.apply(hitDistance, 0.5), "zero-load extra-reach hit while rebounding must behave like the old miss");
  }
  double deepest = length - searchLength;
  double breakEvenNormalSpeed = deepest*spring/damper;
  assertFalse(grounded.apply(searchLength, breakEvenNormalSpeed*0.5), "closing slower than break-even: still unloaded");
  assertTrue(grounded.apply(searchLength, breakEvenNormalSpeed*2), "closing faster than break-even: carries load, so grounded");
  // Old reach is untouched: grounded even when the clamp gives zero load (fast rebound at full droop).
  for (double hitDistance : new double[]{length, length-0.05, length-travel*.5, length-travel}) {
   assertTrue(grounded.apply(hitDistance, 0.0));
   assertTrue(grounded.apply(hitDistance, 50.0), "old-reach hit stays grounded even with zero load");
  }
  assertEquals(0.0, Math.min(MASS*GRAVITY, TireForces.suspension(0, 50.0, spring, damper)), 0.0);
 }
}
