package io.github.brooswitminecraft.div;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.FrictionContact;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.FrictionResult;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

/**
 * How much of a slope a trailer's own brakes take off its truck, from the same contacts the
 * friction solver works with: only what those tires can really hold, not what the brakes could do.
 * The search for the joined trailer itself needs a running game.
 */
class TowedBrakesTest {
 private static final double TRUCK = 6160, TRAILER = 12000, GRAVITY = 9.81, BRAKE = 12000, DT = .05;
 private static final double RAMP = Math.sin(Math.toRadians(14)), ICE = .05;
 private static final Vector3d FORWARD = new Vector3d(0, 0, 1), RIGHT = new Vector3d(1, 0, 0);

 /** Contacts and what the solver made of them, for wheels that carry {@code loads}. */
 private static Vector3d capacity(double[] loads, double surface, double pedal, Vector3d velocity, double brakeForce) {
  var contacts = new FrictionContact[loads.length];
  for (int i = 0; i < loads.length; i++)
   contacts[i] = new FrictionContact(new Vector3d(i % 2 == 0 ? 1 : -1, -1, i / 2 - loads.length / 4.0 + .5), FORWARD, RIGHT, loads[i], 1, surface, 0, pedal, 1, 1);
  var id = new Quaterniond();
  var results = MultiContactFrictionSolver.solveFriction(contacts, TRAILER, new Vector3d(4e4, 4e4, 1e4), id, id,
   new Vector3d(velocity), new Vector3d(), brakeForce / loads.length, 0, 1, 1, DT, 8);
  return MultiContactFrictionSolver.brakeCapacity(contacts, results, brakeForce / loads.length, 1, 1);
 }
 private static double[] even(double total) {
  double[] loads = new double[8];
  java.util.Arrays.fill(loads, total / 8);
  return loads;
 }

 @Test void onIceATrailerWithFullBrakesLeavesMostOfItsPullToTheTruck() {
  double pull = TRAILER * GRAVITY * RAMP, weight = TRAILER * GRAVITY, its = HillForce.brake(BRAKE, pull);
  assertTrue(its > pull, "by the brakes alone it would hold itself");
  for (double side : new double[]{1, -1}) {
   var rolling = new Vector3d(0, 0, -side);
   assertEquals(0, HillForce.unheld(side * pull, capacity(even(weight), 1, 1, rolling, its), FORWARD), 1e-9, "a dry road holds it");
   var ice = capacity(even(weight), ICE, 1, rolling, its);
   assertEquals(ICE * weight, ice.length(), 1e-6);
   double left = HillForce.unheld(side * pull, ice, FORWARD);
   assertEquals(side * (pull - ICE * weight), left, 1e-6);
   double truck = side * TRUCK * GRAVITY * RAMP;
   assertEquals(HillForce.HOLD * (Math.abs(truck) + pull - ICE * weight), HillForce.brake(BRAKE, truck + left), 1e-6);
  }
 }
 @Test void aWheelThatTouchesWithoutLoadBrakesNothing() {
  var rolling = new Vector3d(0, 0, -1);
  assertEquals(0, capacity(new double[8], 1, 1, rolling, 40000).length(), 0);
  double[] half = {20000, 20000, 20000, 20000, 0, 0, 0, 0};
  assertEquals(20000, capacity(half, 1, 1, rolling, 40000).length(), 1e-6, "four of eight brakes work");
 }
 @Test void aReleasedOrHalfPressedPedalCountsAsThat() {
  var rolling = new Vector3d(0, 0, -1);
  assertEquals(0, capacity(even(120000), 1, 0, rolling, 40000).length(), 0);
  assertEquals(20000, capacity(even(120000), 1, .5, rolling, 40000).length(), 1e-6);
 }
 @Test void aTrailerTurnedOffItsTrucksWayTakesOnlyThePartAlongIt() {
  var brakes = new Vector3d(0, 0, 9000);
  for (double degrees : new double[]{0, 30, 90, 180}) {
   var truck = new Vector3d(Math.sin(Math.toRadians(degrees)), 0, Math.cos(Math.toRadians(degrees)));
   assertEquals(10000 - 9000 * Math.abs(Math.cos(Math.toRadians(degrees))), HillForce.unheld(10000, brakes, truck), 1e-6);
  }
 }
 /** Rolling fast with the brakes full on, the solver uses all there is: that is what must count,
  * also while the tires hold the trailer sideways and whatever each wheel carries. */
 @Test void itIsExactlyWhatTheSolverGetsOutOfTheBrakesAtSpeed() {
  var random = new Random(79);
  for (int run = 0; run < 2000; run++) {
   int n = 2 + random.nextInt(9);
   var contacts = new FrictionContact[n];
   for (int i = 0; i < n; i++)
    contacts[i] = new FrictionContact(new Vector3d(random.nextDouble() * 2 - 1, -1, random.nextDouble() * 8 - 4), FORWARD, RIGHT,
     random.nextInt(4) == 0 ? 0 : random.nextDouble() * 30000, 1, .05 + random.nextDouble(), 0, random.nextInt(3) / 2.0, 1, .5 + random.nextDouble());
   var id = new Quaterniond();
   double friction = .3 + random.nextDouble(), lateral = .5 + random.nextDouble(), brake = random.nextDouble() * 8000;
   FrictionResult[] results = MultiContactFrictionSolver.solveFriction(contacts, TRAILER, new Vector3d(4e4, 4e4, 1e4), id, id,
    new Vector3d(random.nextDouble() * 4 - 2, 0, 50), new Vector3d(), brake, 0, friction, lateral, DT, 8);
   double solved = 0;
   for (var r : results) solved -= r.longitudinal();
   assertEquals(solved, MultiContactFrictionSolver.brakeCapacity(contacts, results, brake, friction, lateral).z, 1e-3 + 1e-6 * solved);
  }
 }
}
