package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
/**
 * MINECRAFT-507: {@link AxleCamberDistribution#gripMultipliers} is the pure-math core of the
 * configurable static per-axle camber angle - covers the ticket's own named acceptance shape:
 * unset/zero no-op equivalence, axle classification (reusing {@link BrakeBiasDistribution}'s own
 * front/rear geometry), uniform (non-mirrored) per-axle application, the ambiguous-layout
 * fallback, and bound edge values.
 */
class AxleCamberDistributionTest {
 private static final double[] Z4 = {1.5, 1.5, -1.5, -1.5}; // front axle (0,1), rear axle (2,3)
 @Test void zeroWheelsReturnsEmpty() {
  assertEquals(0, AxleCamberDistribution.gripMultipliers(new double[0], 5.0, -5.0).length);
 }
 @Test void bothFieldsUnsetIsAPureNoOpForAnyLayout() {
  double[] m = AxleCamberDistribution.gripMultipliers(Z4, null, null);
  for (double v : m) assertEquals(1.0, v, 0.0, "unset camber on both axles must be an exact 1.0 no-op");
 }
 @Test void zeroCamberOnABothConfiguredAxleIsAlsoAnExactNoOp() {
  double[] m = AxleCamberDistribution.gripMultipliers(Z4, 0.0, 0.0);
  for (double v : m) assertEquals(1.0, v, 0.0, "cos(0) must be an exact 1.0 no-op");
 }
 @Test void frontOnlyConfiguredLeavesTheRearAxleAtExactlyOne() {
  // An axle left unset within an otherwise well-defined layout simply stays at the no-op 1.0 -
  // not the same thing as the ambiguous-layout fallback below.
  double[] m = AxleCamberDistribution.gripMultipliers(Z4, 5.0, null);
  assertEquals(1.0, m[2], 0.0); assertEquals(1.0, m[3], 0.0);
  assertNotEquals(1.0, m[0]); assertNotEquals(1.0, m[1]);
 }
 @Test void rearOnlyConfiguredLeavesTheFrontAxleAtExactlyOne() {
  double[] m = AxleCamberDistribution.gripMultipliers(Z4, null, 7.0);
  assertEquals(1.0, m[0], 0.0); assertEquals(1.0, m[1], 0.0);
  assertNotEquals(1.0, m[2]); assertNotEquals(1.0, m[3]);
 }
 @Test void bothSidesOfOneAxleGetTheExactSameMultiplierUnlikeMirroredToe() {
  // Camber is NOT mirrored left/right by anchor x-sign the way toe is - both wheels of the
  // configured axle must share the identical multiplier.
  double[] m = AxleCamberDistribution.gripMultipliers(Z4, 8.0, -4.0);
  assertEquals(m[0], m[1], 0.0, "front axle wheels must share one resolved multiplier");
  assertEquals(m[2], m[3], 0.0, "rear axle wheels must share one resolved multiplier");
 }
 @Test void positiveAndNegativeCamberOfEqualMagnitudeProduceTheExactSameMultiplier() {
  // cos is even - this class deliberately takes no position on sign convention (left to the
  // operator/pack author, same as toeFrontDegrees/toeRearDegrees's own sign convention doc).
  double[] positive = AxleCamberDistribution.gripMultipliers(Z4, 6.0, null);
  double[] negative = AxleCamberDistribution.gripMultipliers(Z4, -6.0, null);
  assertEquals(positive[0], negative[0], 1e-15);
 }
 @Test void nonZeroCamberAlwaysStrictlyReducesGripBelowOne() {
  double[] m = AxleCamberDistribution.gripMultipliers(Z4, 3.0, -9.0);
  assertTrue(m[0] < 1.0 && m[0] > 0.0);
  assertTrue(m[2] < 1.0 && m[2] > 0.0);
 }
 @Test void degreesAreConvertedExactlyViaCosOfRadians() {
  double[] m = AxleCamberDistribution.gripMultipliers(new double[]{1.0, -5.0}, 10.0, null);
  assertEquals(Math.cos(Math.toRadians(10.0)), m[0], 1e-15);
  assertEquals(1.0, m[1], 0.0, "rear camber is unset for this axle");
 }
 @Test void boundEdgeValuesStayStrictlyPositiveAndFinite() {
  double[] atPositiveBound = AxleCamberDistribution.gripMultipliers(Z4, 10.0, 10.0);
  double[] atNegativeBound = AxleCamberDistribution.gripMultipliers(Z4, -10.0, -10.0);
  for (double v : atPositiveBound) { assertTrue(Double.isFinite(v)); assertTrue(v > 0.0); }
  for (double v : atNegativeBound) { assertTrue(Double.isFinite(v)); assertTrue(v > 0.0); }
  assertEquals(atPositiveBound[0], atNegativeBound[0], 1e-15);
  assertEquals(Math.cos(Math.toRadians(10.0)), atPositiveBound[0], 1e-15);
 }
 @Test void reversedLayoutStillPicksTheGeometricallyForwardAxleAsFront() {
  // Same geometric-not-steering-based classification BrakeBiasDistributionTest/
  // AxleToeDistributionTest cover - the physically-forward wheels happen to sit at negative z
  // here; the max-z wheels (indices 2,3) must still be the ones classified "front".
  double[] z = {-1.5, -1.5, 1.5, 1.5};
  double[] m = AxleCamberDistribution.gripMultipliers(z, 5.0, 0.0);
  assertEquals(1.0, m[0], 0.0); assertEquals(1.0, m[1], 0.0); // rear, camberRearDegrees=0
  assertEquals(Math.cos(Math.toRadians(5.0)), m[2], 1e-15); // front
  assertEquals(Math.cos(Math.toRadians(5.0)), m[3], 1e-15);
 }
 @Test void allWheelsAtTheSameZFallsBackToNoCamberRatherThanGuessingWhichAxleApplies() {
  double[] z = {0.3, 0.3, 0.3, 0.3}; // single axle / side-by-side-only layout - ambiguous
  double[] m = AxleCamberDistribution.gripMultipliers(z, 10.0, 10.0);
  for (double v : m) assertEquals(1.0, v, 0.0, "ambiguous (no distinguishable rear axle) layout must apply no camber at all");
 }
 @Test void aLoneWheelFallsBackToNoCamber() {
  double[] m = AxleCamberDistribution.gripMultipliers(new double[]{1.0}, 10.0, 10.0);
  assertEquals(1.0, m[0], 0.0);
 }
 @Test void multiAxleLayoutLumpsEveryNonFrontRowIntoOneRearGroupForCamberToo() {
  // Three axles (front/mid/rear) - mid+rear together form "rear", same shape as
  // BrakeBiasDistributionTest/AxleToeDistributionTest's own multi-axle case.
  double[] z = {2.0, 2.0, 0.0, 0.0, -2.0, -2.0};
  double[] m = AxleCamberDistribution.gripMultipliers(z, 4.0, -2.0);
  double expectedFront = Math.cos(Math.toRadians(4.0)), expectedRear = Math.cos(Math.toRadians(-2.0));
  assertEquals(expectedFront, m[0], 1e-12); assertEquals(expectedFront, m[1], 1e-12);
  for (int i = 2; i < 6; i++) assertEquals(expectedRear, m[i], 1e-12, "wheel " + i + " is part of the lumped rear group");
 }
 @Test void everyMultiplierIsAlwaysFiniteAndStrictlyPositiveAcrossManyRandomLayoutsAndValues() {
  java.util.Random rng = new java.util.Random(50701);
  for (int trial = 0; trial < 500; trial++) {
   int n = 1 + rng.nextInt(8);
   double[] z = new double[n];
   for (int i = 0; i < n; i++) z[i] = rng.nextDouble() * 4 - 2;
   Double front = rng.nextBoolean() ? null : rng.nextDouble() * 20 - 10;
   Double rear = rng.nextBoolean() ? null : rng.nextDouble() * 20 - 10;
   double[] m = AxleCamberDistribution.gripMultipliers(z, front, rear);
   assertEquals(n, m.length);
   for (double v : m) { assertTrue(Double.isFinite(v), "trial " + trial + ": multiplier must be finite, got " + v); assertTrue(v > 0.0, "trial " + trial + ": multiplier must be strictly positive, got " + v); }
  }
 }
}
