package io.github.brooswitminecraft.div;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RollStabilityTest {
 private static final double MASS = 450, GRAVITY = 11, HEIGHT = 1.1, INERTIA = 48;
 private static final Vector3d FORWARD = new Vector3d(0, 0, 1), STILL = new Vector3d();
 private static double[] all(int n, double value) { double[] out = new double[n]; java.util.Arrays.fill(out, value); return out; }
 private static RollStability.Support bike() { return bike(.425, -.37); }
 private static RollStability.Support bike(double halfWidth, double bottom) {
  return RollStability.support(new double[]{0, 0}, all(2, -HEIGHT), new double[]{-.7, 1.4}, halfWidth, bottom);
 }
 private static RollStability.Support fourWheels(double halfTrack, double height) {
  return RollStability.support(new double[]{-halfTrack, halfTrack, -halfTrack, halfTrack}, all(4, -height), new double[]{-.7, -.7, .6, .6}, halfTrack, -height / 2);
 }
 /** Positive leans the top toward -x. */
 private static Vector3d up(double leanDegrees) { return new Quaterniond().rotateZ(Math.toRadians(leanDegrees)).transform(new Vector3d(0, 1, 0)); }
 private static double torque(RollStability.Support s, double lean, Vector3d angular, double speed, double sideMoment) {
  return RollStability.torque(s, FORWARD, up(lean), angular, speed, sideMoment, MASS, GRAVITY, INERTIA, true, MASS * GRAVITY);
 }

 @Test void aWideCarNeverGetsAnything() {
  var car = fourWheels(1.2, .9);
  assertFalse(car.narrow());
  assertEquals(0, torque(car, 8, new Vector3d(0, 1, 2), 15, 4000));
 }
 @Test void aVehicleIsLeftAloneUpToWhatItsOwnWheelsHold() {
  // As wide as it is high: 1 g sideways would lift its inner wheels, it is left .8 g of that.
  var car = fourWheels(1, 1);
  double weight = MASS * GRAVITY;
  assertTrue(car.narrow());
  assertEquals(0, torque(car, 0, new Vector3d(0, 1, 2), 10, .79 * weight));
  assertEquals(-.2 * weight, torque(car, 0, STILL, 10, weight), 1e-6);
  assertEquals(.2 * weight, torque(car, 0, STILL, 10, -weight), 1e-6);
 }
 @Test void theFurtherItLeansOutOfTheTurnTheLessItsWheelsAreLeftToHold() {
  var quad = fourWheels(.6, 1);
  double weight = MASS * GRAVITY, moment = .4 * weight;
  assertEquals(0, torque(quad, 0, STILL, 5, moment));
  assertEquals(0, torque(quad, -15, STILL, 5, moment), "leaning into the turn");
  assertTrue(torque(quad, 15, STILL, 5, moment) < 0);
  assertEquals(-torque(quad, 15, STILL, 5, moment), torque(quad, -15, STILL, 5, -moment), 1e-6);
  // Past the point where its weight stands over the outer wheels, it takes the whole moment back.
  assertEquals(-moment, torque(quad, 35, STILL, 5, moment), 1e-6);
 }
 @Test void softSpringsDoNotLeanAnAtvOverInAHardTurn() {
  // Springs and half-critical dampers that let it lean 20 degrees before its inner wheels lift, and
  // tires that hold 1 g sideways. Without the help, or with one that forgets the lean, it goes over.
  var quad = fourWheels(.6, 1);
  double weight = MASS * GRAVITY, lean = 0, rate = 0, most = 0;
  double stiffness = .6 * weight / Math.toRadians(20), damping = Math.sqrt(stiffness * INERTIA);
  for (int tick = 0; tick < 200; tick++) {
   double moment = weight * Math.cos(Math.toRadians(lean));
   double springs = Math.clamp(-stiffness * Math.toRadians(lean), -.6 * weight, .6 * weight) - damping * rate;
   double total = moment + springs + weight * Math.sin(Math.toRadians(lean))
     + RollStability.torque(quad, FORWARD, up(lean), new Vector3d(0, 1, rate), 7, moment, MASS, GRAVITY, INERTIA, true, weight);
   rate += total / INERTIA / 20;
   lean += Math.toDegrees(rate / 20);
   most = Math.max(most, lean);
  }
  assertTrue(lean > 2 && most < 20, "settles at " + lean + ", at most " + most);
 }
 @Test void aNarrowerTrackGetsMoreHelpWithoutAJump() {
  double before = 0, weight = MASS * GRAVITY;
  for (double track = 1.4; track > .02; track -= .01) {
   double help = -torque(fourWheels(track, 1), 0, STILL, 5, weight) / weight;
   assertTrue(help >= before - 1e-9 && help - before < .03, "track " + track + ": " + before + " to " + help);
   before = help;
  }
  assertEquals(1, before, .03);
 }
 @Test void aTrikesMarginIsWhereItsEdgePassesTheCenterOfMass() {
  // One wheel ahead at 1.5, two behind at -.5 and .8 to each side: a quarter of the way back.
  var trike = RollStability.support(new double[]{0, -.8, .8}, all(3, -1), new double[]{1.5, -.5, -.5}, .8, -.5);
  assertEquals(.6, trike.margin(), 1e-9);
  assertFalse(trike.inline());
  assertTrue(trike.narrow());
 }
 @Test void aCarMissingOneWheelIsNotANarrowVehicle() {
  var broken = RollStability.support(new double[]{-.9, .9, -.9}, all(3, -.9), new double[]{-.7, -.7, .6}, .9, -.4);
  assertEquals(.9, broken.margin(), .05);
 }
 @Test void wheelsThatCannotHoldTheVehicleUpGiveNothing() {
  assertSame(RollStability.Support.NONE, RollStability.support(new double[]{0}, all(1, -1), new double[]{0}, .4, -.5));
  assertSame(RollStability.Support.NONE, RollStability.support(new double[]{0, 0}, all(2, -1), new double[]{1, 2}, .4, -.5), "both ahead of the center of mass");
  assertSame(RollStability.Support.NONE, RollStability.support(new double[]{0, 0}, all(2, .1), new double[]{-1, 1}, .4, -.5), "hanging below its wheels");
 }
 @Test void helpForANarrowVehicleIsNeutral() {
  var quad = fourWheels(.375, .9);
  double held = RollStability.WHEELS_HOLD * .375 * MASS * GRAVITY;
  assertTrue(quad.narrow() && !quad.inline());
  assertEquals(0, torque(quad, 20, STILL, 5, 0), 1e-9, "leaning on a side slope: nothing to take back, nothing to straighten");
  assertEquals(-1000, torque(quad, 0, STILL, 5, held + 1000), 1e-6);
  assertTrue(torque(quad, 0, new Vector3d(0, 0, 1), 5, held + 1000) < -1000, "damps the roll");
 }
 @Test void nothingWithoutARiderOrWheelLoadOrOnceItIsFalling() {
  var s = bike();
  assertEquals(0, RollStability.torque(s, FORWARD, up(5), STILL, 5, 500, MASS, GRAVITY, INERTIA, false, 100));
  assertEquals(0, RollStability.torque(s, FORWARD, up(5), STILL, 5, 500, MASS, GRAVITY, INERTIA, true, 0));
  assertEquals(0, torque(s, 71, STILL, 5, 500));
  assertEquals(0, torque(s, -71, STILL, 5, 500));
 }
 @Test void neverMoreThanTheVehiclesOwnWeightCouldDo() {
  assertEquals(-MASS * GRAVITY * HEIGHT, torque(bike(), 0, STILL, 5, 1e9), 1e-6);
  assertEquals(0, torque(bike(), 0, STILL, 5, Double.NaN));
 }
 @Test void aBikeStaysUprightStraightOnAndBanksIntoATurn() {
  assertEquals(0, torque(bike(), 0, STILL, 5, 0), 1e-9);
  assertTrue(torque(bike(), 5, STILL, 5, 0) < 0, "back up");
  // Turning toward +x while driving to +z: the top goes to +x, a negative turn around +z.
  Vector3d right = new Vector3d(0, 1, 0);
  assertTrue(torque(bike(), 0, right, 5, 0) < 0);
  assertTrue(torque(bike(), 0, right, -5, 0) > 0, "in reverse the same turning rate curves the other way");
 }
 @Test void aBikesLeanSettlesAtTheBalanceOfGravityAndTheTurn() {
  assertEquals(-Math.toDegrees(Math.atan(4 / GRAVITY)), settledLean(bike(), .8, 5), .2);
  assertEquals(-RollStability.MAX_BANK_DEGREES, settledLean(bike(), 1, 10), .2, "no further than its limit");
  assertEquals(0, settledLean(bike(), 0, 5), .01);
 }
 @Test void aBikeWithALowWideBodyLeansOnlyAsFarAsThatClearsTheGround() {
  var low = bike(.425, -HEIGHT + .1);
  double scrape = Math.toDegrees(Math.atan(.1 / .425));
  assertEquals(-scrape * RollStability.BANK_CLEARANCE, settledLean(low, 1, 10), .2);
  assertEquals(0, settledLean(bike(.425, -HEIGHT - .1), 1, 10), .01);
 }
 /** Two seconds of game ticks of the roll alone, with the tires' and gravity's share of it. */
 private static double settledLean(RollStability.Support s, double yawRate, double speed) {
  double lean = 2, rate = 0;
  for (int tick = 0; tick < 40; tick++) {
   Vector3d up = up(lean);
   // Turning toward +x with side force m*v*w at the contact, weight straight up through it.
   double side = MASS * speed * yawRate;
   double moment = side * HEIGHT * up.y;
   double torque = RollStability.torque(s, FORWARD, up, new Vector3d(0, yawRate, rate), speed, moment, MASS, GRAVITY, INERTIA, true, 1);
   rate += (moment + torque) / INERTIA / 20;
   lean += Math.toDegrees(rate / 20);
  }
  return lean;
 }
 @Test void aSteeredWheelThatDrivesCountsTowardTheRollToo() {
  var contact = new Vector3d(.6, -1, 1.2);
  double steer = Math.toRadians(30);
  Vector3d wheelForward = new Vector3d(Math.sin(steer), 0, Math.cos(steer)), wheelRight = new Vector3d(Math.cos(steer), 0, -Math.sin(steer));
  // 1000 N along the wheel is 500 N sideways, one block below the center of mass.
  assertEquals(500, RollStability.tireMoment(FORWARD, contact, wheelForward, 1000, wheelRight, 0), 1e-9);
  assertEquals(500 + 200 * Math.cos(steer), RollStability.tireMoment(FORWARD, contact, wheelForward, 1000, wheelRight, 200), 1e-9);
  // Braking pushes it the other way, and a wheel that points straight ahead pushes it neither way.
  assertEquals(-500, RollStability.tireMoment(FORWARD, contact, wheelForward, -1000, wheelRight, 0), 1e-9);
  assertEquals(0, RollStability.tireMoment(FORWARD, contact, FORWARD, 1000, new Vector3d(1, 0, 0), 0), 1e-9);
 }
 @Test void aPoweredTurnThatOnlyItsDriveTipsIsHeld() {
  // Sideways grip alone stays within what the wheels hold; with the front wheel's drive it doesn't.
  var quad = fourWheels(.6, 1);
  double weight = MASS * GRAVITY, steer = Math.toRadians(40);
  Vector3d contact = new Vector3d(0, -1, .6), ahead = new Vector3d(Math.sin(steer), 0, Math.cos(steer)), side = new Vector3d(Math.cos(steer), 0, -Math.sin(steer));
  double lateral = .5 * weight, drive = .5 * weight;
  assertEquals(0, torque(quad, 0, STILL, 5, RollStability.tireMoment(FORWARD, contact, ahead, 0, side, lateral)));
  assertTrue(torque(quad, 0, STILL, 5, RollStability.tireMoment(FORWARD, contact, ahead, drive, side, lateral)) < 0);
 }
 @Test void itsGroupsDecideWhichOneHelpAVehicleGets() {
  var single = java.util.Set.of(PhysicsGroups.SINGLE_TRACK);
  var narrow = java.util.Set.of(PhysicsGroups.NARROW_TRACK);
  var both = java.util.Set.of(PhysicsGroups.NARROW_TRACK, PhysicsGroups.SINGLE_TRACK, "b:loud");
  var none = java.util.Set.<String>of("b:loud");
  var quad = fourWheels(.375, .9);
  var car = fourWheels(1.2, .9);
  assertEquals(single, bike().groups());
  assertEquals(narrow, quad.groups());
  assertEquals(java.util.Set.of(), car.groups());
  // Nothing added by a file: exactly what the geometry says.
  for (var vehicle : java.util.List.of(bike(), quad, car)) assertEquals(vehicle, vehicle.in(vehicle.groups()));
  // Taken out of its group: no help at all.
  for (var vehicle : java.util.List.of(bike(), quad, car)) assertFalse(vehicle.in(none).narrow());
  // Put into one: a car is helped like an ATV, where its tires would tip it; a bike with twin rear wheels banks like any other.
  assertTrue(car.in(narrow).narrow());
  assertFalse(car.in(narrow).inline());
  assertTrue(quad.in(single).inline() && quad.in(single).maxBank() > 0);
  assertEquals(quad.in(single), quad.in(both));
  assertFalse(bike().in(narrow).inline());
  assertSame(RollStability.Support.NONE, RollStability.Support.NONE.in(both));
 }
}
