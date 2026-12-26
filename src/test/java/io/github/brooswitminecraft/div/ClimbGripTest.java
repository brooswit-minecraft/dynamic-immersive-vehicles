package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ClimbGripTest {
 private static double[] even(double drive, int wheels, int touching) {
  double[] part = new double[touching];
  java.util.Arrays.fill(part, drive / wheels);
  return part;
 }
 /** What the wheels really put down, going straight. */
 private static double down(double[] part, double[] grip) {
  double sum = 0;
  for (int i = 0; i < part.length; i++) sum += Math.signum(part[i]) * Math.min(Math.abs(part[i]), grip[i]);
  return sum;
 }
 @Test void aTruckWhoseTrailerLiftsItsRearWheelsClimbsOnItsFrontWheels() {
  // Measured at the foot of a ramp: two of four wheels touch, and half of 8,316 N was lost.
  double[] part = even(8316, 4, 2), grip = {4254, 4160};
  assertEquals(4158, down(part, grip), 1);
  double[] shared = ClimbGrip.share(8316, part, grip, 3700, true);
  assertEquals(.8 * (4254 + 4160), down(shared, grip), 1);
  for (int i = 0; i < 2; i++) assertTrue(shared[i] <= .8 * grip[i] + 1e-6);
 }
 @Test void aSemiWithLightFrontWheelsOnTheCrestPutsAllItsForceDown() {
  // Measured with a tanker behind it: four wheels with 600 N each, six with about 4,000.
  double[] part = even(22681, 10, 10), grip = {572, 516, 561, 3911, 4043, 3932, 4022, 3540, 3901, 506};
  assertEquals(15760, down(part, grip), 100);
  double[] shared = ClimbGrip.share(22681, part, grip, 14681, true);
  double whole = down(shared, grip);
  assertTrue(whole > 20500 && whole <= 22681 + 1e-6, "puts down " + whole);
 }
 @Test void nothingChangesOnTheFlatOrWhenEveryWheelHoldsItsPart() {
  double[] part = even(8000, 4, 2), grip = {5000, 5000};
  assertSame(part, ClimbGrip.share(8000, part, grip, 0, true));
  assertSame(part, ClimbGrip.share(8000, part, grip, -3000, true));
  double[] four = even(8000, 4, 4);
  assertSame(four, ClimbGrip.share(8000, four, new double[]{3000, 3000, 3000, 3000}, 3000, true));
  assertSame(four, ClimbGrip.share(0, four, new double[]{0, 0, 3000, 3000}, 3000, true));
 }
 @Test void aLiftedFrontEndIsNotLiftedFurther() {
  double[] part = even(2000, 2, 1), grip = {3000};
  assertSame(part, ClimbGrip.share(2000, part, grip, 700, false));
 }
 @Test void takesOverNoMoreThanTheSlopeTakes() {
  double[] part = even(8000, 4, 2), grip = {20000, 20000};
  assertEquals(4000 + 900, down(ClimbGrip.share(8000, part, grip, 900, true), grip), 1e-6);
  assertEquals(8000, down(ClimbGrip.share(8000, part, grip, 9000, true), grip), 1e-6);
 }
 @Test void theWheelWithMoreGripLeftTakesOverMore() {
  double[] part = even(8000, 4, 2), grip = {3000, 6000};
  double[] shared = ClimbGrip.share(8000, part, grip, 1000, true);
  assertTrue(shared[1] - part[1] > shared[0] - part[0]);
 }
 @Test void backwardIsTheSameTheOtherWayRound() {
  double[] forward = ClimbGrip.share(8000, even(8000, 4, 2), new double[]{4000, 5000}, 3000, true);
  double[] back = ClimbGrip.share(-8000, even(-8000, 4, 2), new double[]{4000, 5000}, 3000, true);
  for (int i = 0; i < 2; i++) assertEquals(-forward[i], back[i], 1e-9);
 }
 @Test void iceLeavesNothingToTakeOver() {
  double[] part = even(8000, 4, 4), grip = {200, 200, 200, 200};
  assertSame(part, ClimbGrip.share(8000, part, grip, 3000, true));
 }
}
