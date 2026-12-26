package io.github.brooswitminecraft.div;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver;
import org.joml.Quaterniond;
import org.joml.Vector3d;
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
  double[] shared = ClimbGrip.share(8316, part, grip, 3700, 1);
  assertEquals(.8 * (4254 + 4160), down(shared, grip), 1);
  for (int i = 0; i < 2; i++) assertTrue(shared[i] <= .8 * grip[i] + 1e-6);
 }
 @Test void aSemiWithLightFrontWheelsOnTheCrestPutsAllItsForceDown() {
  // Measured with a tanker behind it: four wheels with 600 N each, six with about 4,000.
  double[] part = even(22681, 10, 10), grip = {572, 516, 561, 3911, 4043, 3932, 4022, 3540, 3901, 506};
  assertEquals(15760, down(part, grip), 100);
  double[] shared = ClimbGrip.share(22681, part, grip, 14681, 1);
  double whole = down(shared, grip);
  assertTrue(whole > 20500 && whole <= 22681 + 1e-6, "puts down " + whole);
 }
 @Test void nothingChangesOnTheFlatOrWhenEveryWheelHoldsItsPart() {
  double[] part = even(8000, 4, 2), grip = {5000, 5000};
  assertSame(part, ClimbGrip.share(8000, part, grip, 0, 1));
  assertSame(part, ClimbGrip.share(8000, part, grip, -3000, 1));
  double[] four = even(8000, 4, 4);
  assertSame(four, ClimbGrip.share(8000, four, new double[]{3000, 3000, 3000, 3000}, 3000, 1));
  assertSame(four, ClimbGrip.share(0, four, new double[]{0, 0, 3000, 3000}, 3000, 1));
 }
 @Test void aLiftedFrontEndIsNotLiftedFurther() {
  double[] part = even(2000, 2, 1), grip = {3000};
  assertSame(part, ClimbGrip.share(2000, part, grip, 700, 0));
 }
 @Test void takesOverNoMoreThanTheSlopeTakes() {
  double[] part = even(8000, 4, 2), grip = {20000, 20000};
  assertEquals(4000 + 900, down(ClimbGrip.share(8000, part, grip, 900, 1), grip), 1e-6);
  assertEquals(8000, down(ClimbGrip.share(8000, part, grip, 9000, 1), grip), 1e-6);
 }
 @Test void theWheelWithMoreGripLeftTakesOverMore() {
  double[] part = even(8000, 4, 2), grip = {3000, 6000};
  double[] shared = ClimbGrip.share(8000, part, grip, 1000, 1);
  assertTrue(shared[1] - part[1] > shared[0] - part[0]);
 }
 @Test void backwardIsTheSameTheOtherWayRound() {
  double[] forward = ClimbGrip.share(8000, even(8000, 4, 2), new double[]{4000, 5000}, 3000, 1);
  double[] back = ClimbGrip.share(-8000, even(-8000, 4, 2), new double[]{4000, 5000}, 3000, 1);
  for (int i = 0; i < 2; i++) assertEquals(-forward[i], back[i], 1e-9);
 }
 @Test void iceLeavesNothingToTakeOver() {
  double[] part = even(8000, 4, 4), grip = {200, 200, 200, 200};
  assertSame(part, ClimbGrip.share(8000, part, grip, 3000, 1));
 }
 @Test void aLeadingWheelThatTouchesWithNothingOnItHoldsNothingDown() {
  double[] ahead = {1.7, 1.7, -1.4, -1.4}, part = even(8316, 4, 4), grip = {0, 0, 9000, 9000};
  // Both front rays reach the ground, but the rear wheels carry it all.
  assertEquals(0, ClimbGrip.lead(ahead, new double[]{0, 0, 9000, 9000}, 8316));
  assertSame(part, ClimbGrip.share(8316, part, grip, 3700, ClimbGrip.lead(ahead, new double[]{0, 0, 9000, 9000}, 8316)));
  // Not for a trace of load either, nor for a wrong number.
  assertEquals(0, ClimbGrip.lead(ahead, new double[]{80, 80, 9000, 9000}, 8316));
  assertEquals(0, ClimbGrip.lead(ahead, new double[]{Double.NaN, 0, 9000, 9000}, 8316));
  assertEquals(0, ClimbGrip.lead(new double[0], new double[0], 8316));
  // The same rear wheels with a front end that stands: they take over what it can't put down.
  double[] standing = {600, 600, 8400, 8400};
  assertEquals(1, ClimbGrip.lead(ahead, standing, 8316));
  double[] shared = ClimbGrip.share(8316, part, standing, 3700, 1);
  assertEquals(8316, down(shared, standing), 1);
 }
 @Test void backwardTheRearEndLeads() {
  double[] ahead = {1.7, 1.7, -1.4, -1.4};
  double[] onTheFront = {9000, 9000, 0, 0}, onTheRear = {0, 0, 9000, 9000};
  assertEquals(0, ClimbGrip.lead(ahead, onTheFront, -8000));
  assertEquals(1, ClimbGrip.lead(ahead, onTheRear, -8000));
  assertEquals(1, ClimbGrip.lead(ahead, onTheFront, 8000));
 }
 @Test void theHelpComesInEvenlyAsTheFrontEndSettles() {
  double[] ahead = {1.7, -1.4}, part = even(8000, 2, 2);
  double before = -1;
  for (double front = 0; front <= .05; front += .001) {
   double[] load = {front * 18000, (1 - front) * 18000};
   double now = down(ClimbGrip.share(8000, part, load, 3000, ClimbGrip.lead(ahead, load, 8000)), load);
   if (before >= 0) assertTrue(now >= before && now - before < 250, front + ": " + before + " to " + now);
   before = now;
  }
 }
 /** Four wheels in the solver that really turns forces into motion, sliding to the right in a left-hand curve. */
 private static MultiContactFrictionSolver.FrictionResult[] curve(double[] part, double[] load, double[] surface, double even, double brake, double slide) {
  double[][] at = {{-.8, 1.7}, {.8, 1.7}, {-.8, -1.4}, {.8, -1.4}};
  var contacts = new MultiContactFrictionSolver.FrictionContact[4];
  for (int i = 0; i < 4; i++) contacts[i] = new MultiContactFrictionSolver.FrictionContact(new Vector3d(at[i][0], -.6, at[i][1]),
    new Vector3d(0, 0, 1), new Vector3d(1, 0, 0), load[i], 1, surface[i], 1, brake > 0 ? 1 : 0, part[i] / even);
  return MultiContactFrictionSolver.solveFriction(contacts, 2000, new Vector3d(4000, 4500, 1200), new Quaterniond(), new Quaterniond(),
    new Vector3d(slide, 0, 5), new Vector3d(), brake, even, 1, 1, .05, MultiContactFrictionSolver.FRICTION_SOLVER_ITERATIONS);
 }
 private static double[] sums(MultiContactFrictionSolver.FrictionResult[] results) {
  double along = 0, sideways = 0;
  for (var result : results) { along += result.longitudinal(); sideways += Math.abs(result.lateral()); }
  return new double[] {along, sideways};
 }
 @Test void aCurveUphillWithOneSideOnIceKeepsItsHoldSideways() {
  double[] ahead = {1.7, 1.7, -1.4, -1.4}, load = {5000, 5000, 6000, 6000}, surface = {.1, 1, .1, 1}, grip = new double[4];
  for (int i = 0; i < 4; i++) grip[i] = load[i] * surface[i];
  double drive = 8000, even = drive / 4;
  double[] part = even(drive, 4, 4), shared = ClimbGrip.share(drive, part, grip, 5000, ClimbGrip.lead(ahead, load, drive));
  for (double slide : new double[]{.3, .6, 1.5}) { // from a gentle curve to one the tires can't hold
   var before = curve(part, load, surface, even, 0, slide);
   var after = curve(shared, load, surface, even, 0, slide);
   double[] was = sums(before), now = sums(after);
   assertTrue(now[0] > 1.5 * was[0], slide + ": pulls " + was[0] + " to " + now[0]);
   assertTrue(now[1] > .94 * was[1], slide + ": holds sideways " + was[1] + " to " + now[1]);
   for (int i = 0; i < 4; i++) assertTrue(Math.hypot(after[i].longitudinal(), after[i].lateral()) <= grip[i] + 1e-6, "one grip for both");
  }
  // On the flat, with the same ice, the same curve is what it was.
  assertSame(part, ClimbGrip.share(drive, part, grip, 0, 1));
 }
 @Test void aWheelThatBrakesIsNotDrivenByWhatIsTakenOver() {
  double[] ahead = {1.7, 1.7, -1.4, -1.4}, load = {5000, 5000, 6000, 6000}, surface = {.1, 1, .1, 1}, grip = new double[4];
  for (int i = 0; i < 4; i++) grip[i] = load[i] * surface[i];
  double[] part = even(8000, 4, 4), shared = ClimbGrip.share(8000, part, grip, 5000, ClimbGrip.lead(ahead, load, 8000));
  assertNotSame(part, shared);
  var before = curve(part, load, surface, 2000, 3000, .6);
  var after = curve(shared, load, surface, 2000, 3000, .6);
  for (int i = 0; i < 4; i++) {
   assertEquals(before[i].longitudinal(), after[i].longitudinal(), 1e-9);
   assertEquals(before[i].lateral(), after[i].lateral(), 1e-9);
  }
 }
 @Test void ownForceAboveTheLimitIsLeftAlone() {
  // A wheel already asked for more than .8 of its grip: that is the engine's own doing, on the flat too.
  double[] part = even(16000, 4, 4), grip = {4100, 4100, 500, 500};
  double[] shared = ClimbGrip.share(16000, part, grip, 3000, 1);
  for (int i = 0; i < 4; i++) assertEquals(part[i], shared[i], 1e-9);
 }
}
