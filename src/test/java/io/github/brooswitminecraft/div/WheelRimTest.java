package io.github.brooswitminecraft.div;

import org.junit.jupiter.api.Test;
import java.util.function.DoubleUnaryOperator;
import static org.junit.jupiter.api.Assertions.*;

class WheelRimTest {
 private static final double R = .4, AXLE = 1, HANGING = 1.2, REACH = 1.35;
 /** How far below an anchor one block up the tire stands, with the axle at z over that ground. */
 private static WheelRim.Stand at(double z, DoubleUnaryOperator ground) {
  double under = AXLE - ground.applyAsDouble(z);
  return WheelRim.stand(R, under > REACH ? Double.NaN : under, HANGING, i -> {
   double there = AXLE - ground.applyAsDouble(z + WheelRim.REACH[i] * R);
   return there > REACH ? Double.NaN : there;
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
  assertNull(WheelRim.stand(R, Double.NaN, HANGING, i -> Double.NaN));
 }
 @Test void itIsTheSameForwardAndBackward() {
  for (double z = -.5; z < .5; z += .01) assertEquals(at(z, step(.5)).distance(), at(-z, x -> x <= 0 ? .5 : 0).distance(), 1e-9);
 }
}
