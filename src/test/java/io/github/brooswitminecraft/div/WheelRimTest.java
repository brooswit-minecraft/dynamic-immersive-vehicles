package io.github.brooswitminecraft.div;

import org.junit.jupiter.api.Test;
import org.joml.Vector3d;
import java.util.function.DoubleUnaryOperator;
import static org.junit.jupiter.api.Assertions.*;

class WheelRimTest {
 private static final double R = .4, AXLE = 1, HANGING = 1.2, REACH = 1.35;
 /** How far below an anchor one block up the tire stands, with the axle at z over that ground. */
 private static WheelRim.Stand at(double z, DoubleUnaryOperator ground) {
  double under = AXLE - ground.applyAsDouble(z);
  return WheelRim.stand(R, under > REACH ? Double.NaN : under, HANGING, (i, farthest) -> {
   double there = AXLE - ground.applyAsDouble(z + WheelRim.REACH[i] * R);
   return there > Math.min(REACH, farthest) ? Double.NaN : there;
  });
 }
 private static DoubleUnaryOperator step(double high) { return z -> z < 0 ? 0 : high; }

 @Test void levelGroundIsReadUnderTheAxleAsBefore() {
  var stand = at(-5, step(.5));
  assertEquals(AXLE, stand.distance());
  assertEquals(-1, stand.at());
 }
 @Test void aGentleSlopeOfThinLayersHardlyLiftsTheWheel() {
  double lift = AXLE - at(-.01, step(.125)).distance();
  assertTrue(lift > 0 && lift < .125, "lift " + lift);
 }
 @Test void theTireClimbsASlabBeforeTheAxleIsOverIt() {
  double before = 0, most = 0;
  for (double z = -.6; z < .2; z += .005) {
   double lift = AXLE - at(z, step(.5)).distance();
   assertTrue(lift >= before - 1e-9, "it only goes up on the way there, at " + z);
   most = Math.max(most, lift - before);
   before = lift;
  }
  assertEquals(.5, before, 1e-9);
  assertTrue(most < .27, "never the whole slab at once: " + most);
 }
 /** The example from the review that asked for this: .28 blocks is where the second reading, at .7
  * of the radius, reaches the step. Between two readings the wheel stands as the outer one says. */
 @Test void aWheelTwentyEightHundredthsBeforeALowStepIsAlreadyUpByWhatItsCircleSays() {
  assertEquals(.216, AXLE - at(-.279, step(.33)).distance(), 1e-3);
 }
 @Test void andLeavesItAsSlowly() {
  double before = .5;
  for (double z = -.2; z < .6; z += .005) {
   double lift = AXLE - at(z, x -> x < 0 ? .5 : 0).distance();
   assertTrue(lift <= before + 1e-9 && before - lift < .27, "at " + z);
   before = lift;
  }
  assertEquals(0, before, 1e-9);
 }
 @Test void aWallIsNoStep() {
  for (double high : new double[]{.75, 1, 2}) for (double z = -.4; z < 0; z += .01) assertEquals(AXLE, at(z, step(high)).distance(), "a wall " + high + " high");
 }
 @Test void aWheelThatHangsOverAnEdgeStillStandsOnItsRim() {
  var stand = at(.1, z -> z < 0 ? 0 : -5);
  assertNotNull(stand);
  assertTrue(WheelRim.REACH[stand.at()] < 0, "on the ground behind it");
  assertTrue(stand.distance() > AXLE && stand.distance() < AXLE + R / 2, "" + stand.distance());
 }
 @Test void overNothingThereIsNoGround() {
  assertNull(at(5, z -> z < 0 ? 0 : -5));
  assertNull(WheelRim.stand(R, Double.NaN, HANGING, (i, farthest) -> Double.NaN));
 }
 @Test void itIsTheSameForwardAndBackward() {
  for (double z = -.5; z < .5; z += .01) assertEquals(at(z, step(.5)).distance(), at(-z, x -> x <= 0 ? .5 : 0).distance(), 1e-9);
 }
 /** The case from the review: a loaded tire whose anchor is only .55 above the ground, in front of a
  * wall that reaches higher than that. The look down starts inside the wall and is there at once,
  * which would read as a step of .55 and lift the wheel by half a block. */
 @Test void aLookThatStartsInsideAWallIsNoGround() {
  double under = .55;
  assertEquals(.5247, under - WheelRim.stand(R, under, HANGING, (i, farthest) -> i == 3 ? 0 : Double.NaN).distance(), 1e-4, "what it would do");
  assertEquals(under, WheelRim.stand(R, under, HANGING, (i, farthest) -> i >= 3 ? WheelRim.reading(true, true, true, .001) : Double.NaN).distance());
  assertEquals(under, WheelRim.stand(R, under, HANGING, (i, farthest) -> i >= 3 ? WheelRim.reading(true, false, false, .2) : Double.NaN).distance(), "nor is its side");
  assertEquals(.3, WheelRim.reading(true, false, true, .3));
  assertTrue(Double.isNaN(WheelRim.reading(false, false, true, .3)));
 }
 @Test void theMaterialIsThatOfWhatHoldsTheTire() {
  String[] rim = {"ice", "ice", "ice", "stone", "stone", "stone"};
  var climbing = at(-.2, step(.5));
  assertEquals("stone", climbing.on("ice", rim), "a stone slab at the end of the ice");
  assertEquals("ice", at(-.2, step(0)).on("ice", rim), "stone level with the ice waits for the axle");
  assertEquals("ice", at(.1, z -> z < 0 ? 0 : -5).on("nothing", rim), "over an edge, on the ice behind it");
 }
 @Test void aSteeredWheelLooksWhereItRolls() {
  var anchor = new Vector3d(0, 1, 0);
  double turned = Math.toRadians(35);
  int far = WheelRim.REACH.length - 1;
  assertEquals(0, WheelRim.from(anchor, new Vector3d(0, 0, 1), R, far).distance(0, 1, .95 * R), 1e-12);
  assertEquals(0, WheelRim.from(anchor, new Vector3d(Math.sin(turned), 0, Math.cos(turned)), R, far).distance(.95 * R * Math.sin(turned), 1, .95 * R * Math.cos(turned)), 1e-12);
  assertEquals(0, WheelRim.from(anchor, new Vector3d(0, 0, 1), R, 0).distance(0, 1, -.95 * R), 1e-12, "and the same way back in reverse");
 }
 @Test void itNeverLooksFurtherThanWhatCouldHoldTheTire() {
  WheelRim.stand(R, AXLE, HANGING, (i, farthest) -> {
   assertEquals(AXLE - WheelRim.drop(R, WheelRim.REACH[i]), farthest, 1e-12);
   return AXLE;
  });
  WheelRim.stand(R, .1, HANGING, (i, farthest) -> { assertTrue(farthest > 0); return Double.NaN; });
 }
}
