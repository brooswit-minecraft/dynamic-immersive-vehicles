package io.github.brooswitminecraft.div;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class HillForceTest {
 private static final double GRAVITY = 11, DRIVE = 8000, BRAKE = 12000, RAMP = Math.sin(Math.toRadians(14)), SLABS = Math.sin(Math.toRadians(26.6));

 @Test void nothingChangesOnTheFlatOrDownhillForAnyWeight() {
  for (double mass : new double[]{450, 1500, 8210, 40000}) {
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, mass * GRAVITY * 0));
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, mass * GRAVITY * -RAMP));
   assertEquals(BRAKE, HillForce.brake(BRAKE, mass * GRAVITY * 0));
  }
 }
 @Test void anOrdinaryCarKeepsTheDefaultsOnARampToo() {
  for (double mass : new double[]{450, 1500, 2000}) {
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, mass * GRAVITY * RAMP));
   assertEquals(BRAKE, HillForce.brake(BRAKE, mass * GRAVITY * RAMP));
  }
 }
 @Test void aHeavyTruckClimbsAndHoldsAnOrdinaryRamp() {
  for (double mass : new double[]{4000, 8210, 40000}) {
   double weight = mass * GRAVITY, down = weight * RAMP;
   assertTrue(HillForce.drive(DRIVE, weight, weight * RAMP) > down, "climbs at " + mass);
   // With no more to spare than the same truck has on the flat.
   assertTrue(HillForce.drive(DRIVE, weight, weight * RAMP) - down <= DRIVE + 1e-9);
   assertTrue(HillForce.brake(BRAKE, weight * RAMP) > 1.4 * down);
   assertEquals(HillForce.brake(BRAKE, weight * RAMP), HillForce.brake(BRAKE, weight * -RAMP));
  }
 }
 /** What stock Immersive Vehicles climbs: two blocks up in four, driven with six vehicles of 1.4 to 8.3 tonnes. */
 @Test void everyVehicleClimbsAStaircaseOfSlabsWithSomeToSpare() {
  for (double mass : new double[]{450, 1440, 1747, 2130, 8210, 40000}) {
   double weight = mass * GRAVITY, down = weight * SLABS, force = HillForce.drive(DRIVE, weight, down);
   assertTrue(force >= down + Math.min(DRIVE, .1 * weight) - 1e-6, "climbs at " + mass);
   assertTrue(force <= Math.max(DRIVE, weight * HillForce.STEEPEST) + 1e-9, "no more than its share at " + mass);
  }
 }
 @Test void steeperThanThatGetsNoMore() {
  double weight = 8210 * GRAVITY;
  assertEquals(weight * HillForce.STEEPEST, HillForce.drive(DRIVE, weight, weight * .8), 1e-9);
 }
 /** A climb of up to 1 in 4 gets exactly what it got before slopes of 1 in 2 did. */
 @Test void upToOneInFourNothingIsAdded() {
  for (double mass = 450; mass < 40000; mass += 50) for (double sine = 0; sine <= .24; sine += .01) {
   double weight = mass * GRAVITY, pull = weight * sine;
   double before = pull > 0 ? Math.max(DRIVE, Math.min(DRIVE + pull, weight * HillForce.MAX_CLIMB)) : DRIVE;
   assertEquals(before, HillForce.drive(DRIVE, weight, pull), 1e-6);
  }
 }
 @Test void aSteeperSlopeNeverGetsLessForceNorAJump() {
  for (double mass : new double[]{450, 1747, 8210, 40000}) {
   double weight = mass * GRAVITY, last = DRIVE;
   for (double sine = 0; sine < 1; sine += .001) {
    double force = HillForce.drive(DRIVE, weight, weight * sine);
    assertTrue(force >= last - 1e-9 && force - last <= .001 * weight + 1e-6, mass + " at " + sine);
    last = force;
   }
  }
 }
 @Test void growsWithoutAJump() {
  for (double mass = 1000; mass < 20000; mass += 10)
   for (double rise : new double[]{.01, RAMP, SLABS}) {
    double step = HillForce.drive(DRIVE, (mass + 10) * GRAVITY, (mass + 10) * GRAVITY * rise) - HillForce.drive(DRIVE, mass * GRAVITY, mass * GRAVITY * rise);
    assertTrue(step >= 0 && step <= 10 * GRAVITY * HillForce.STEEPEST + 1e-6);
   }
 }

 // --- Part throttle.

 private static double pedal(double mass, double throttle, double sine) {
  double weight = mass * GRAVITY, pull = weight * sine;
  return HillForce.atThrottle(HillForce.drive(DRIVE, weight, pull), throttle, pull, weight);
 }
 /** As in a review of #79: .8 throttle on 1 in 2. An even share of the force would be .448 of the weight there, and the slope takes .447. */
 @Test void partThrottleStillClimbsWhatFullThrottleClimbs() {
  for (double mass : new double[]{450, 1440, 2130, 8210, 40000})
   for (double sine : new double[]{Math.sin(Math.atan(.1)), Math.sin(Math.atan(.2)), RAMP, SLABS}) {
    double weight = mass * GRAVITY;
    assertTrue(pedal(mass, .5, sine) >= weight * sine - 1e-6, "half throttle holds " + mass + " at " + sine);
    // At least two thirds of what full throttle has to spare, or what the shared default gives anyway.
    double spare = HillForce.drive(DRIVE, weight, weight * sine) - weight * sine;
    assertTrue(pedal(mass, .8, sine) - weight * sine >= Math.min(.8 * HillForce.SPARE * weight, .8 * spare) - 1e-6, ".8 throttle climbs with " + mass + " at " + sine);
   }
  double truck = 8210 * GRAVITY;
  assertTrue(.8 * HillForce.drive(DRIVE, truck, truck * SLABS) < truck * (SLABS + .002), "what an even share would leave");
 }
 @Test void theFlatAndDownhillKeepAnEvenShare() {
  for (double throttle = 0; throttle <= 1; throttle += .05) for (double mass : new double[]{450, 1500, 8210})
   for (double sine : new double[]{0, -.1, -SLABS}) assertEquals(throttle * DRIVE, pedal(mass, throttle, sine), 1e-9);
 }
 /** No throttle is no force, full throttle exactly what it was, and it never goes past that or back on the way. */
 @Test void theWholePedalStaysInsideTheFullForce() {
  for (double mass : new double[]{450, 1440, 8210, 40000}) for (double sine = 0; sine < .9; sine += .02) {
   double full = HillForce.drive(DRIVE, mass * GRAVITY, mass * GRAVITY * sine), last = 0;
   assertEquals(0, pedal(mass, 0, sine));
   assertEquals(full, pedal(mass, 1, sine));
   for (double throttle = .001; throttle < 1.0005; throttle += .001) {
    double force = pedal(mass, Math.min(1, throttle), sine);
    assertTrue(force >= throttle * full - .002 * full && force <= full + 1e-6, mass + " at " + sine + " and " + throttle);
    assertTrue(force >= last - 1e-9 && force - last <= .0033 * full + 1e-6, "no jump: " + mass + " at " + sine + " and " + throttle);
    last = force;
   }
  }
 }
 /** Where the tipping limit has cut the full force, the pedal only shares out what is left. */
 @Test void theTippingLimitStaysTheMost() {
  double weight = 1440 * GRAVITY, limit = .3 * weight;
  for (double throttle = 0; throttle <= 1; throttle += .01) assertTrue(HillForce.atThrottle(limit, throttle, weight * SLABS, weight) <= limit + 1e-9);
 }
 /** Reverse gear turns the pull round: backing uphill is a climb, backing downhill isn't. */
 @Test void backingUpAHillIsAClimbToo() {
  double weight = 8210 * GRAVITY, noseDown = -SLABS, reverse = -1;
  double pull = weight * noseDown * reverse;
  assertTrue(HillForce.atThrottle(HillForce.drive(DRIVE, weight, pull), .8, pull, weight) > pull);
  assertEquals(.8 * DRIVE, HillForce.atThrottle(HillForce.drive(DRIVE, weight, -pull), .8, -pull, weight));
 }

 // --- The slope comes from the ground under the wheels.

 private static final double[][] CAR = {{-.8, 1.5}, {.8, 1.5}, {-.8, -1.5}, {.8, -1.5}};
 /** Contacts of {@code wheels} (x, z) on a plane that rises by {@code along} and {@code across} per
  * block, for a vehicle turned by {@code yaw}. */
 private static List<Vector3d> on(double along, double across, double yaw, double[]... wheels) {
  var out = new ArrayList<Vector3d>();
  for (var w : wheels) out.add(new Vector3d(w[0], along * w[1] + across * w[0] + 3, w[1]).rotateY(yaw));
  return out;
 }
 private static Vector3d heading(double yaw) { return new Vector3d(0, 0, 1).rotateY(yaw); }

 @Test void aNosePointingUpOnAFlatRoadIsNoSlope() {
  for (double pitch : new double[]{-5, -2, -1, 1, 2, 5}) {
   var forward = new Quaterniond().rotateX(Math.toRadians(pitch)).transform(new Vector3d(0, 0, 1));
   double grade = HillForce.grade(on(0, 0, 0, CAR), forward);
   assertEquals(0, grade, 1e-12);
   var tracker = new HillForce.Tracker();
   for (int i = 0; i < 100; i++) tracker.update(on(0, 0, 0, CAR), forward);
   double weight = 8300 * GRAVITY;
   assertEquals(DRIVE, HillForce.drive(DRIVE, weight, weight * tracker.grade(forward)));
   assertEquals(BRAKE, HillForce.brake(BRAKE, weight * tracker.grade(forward)));
  }
 }
 @Test void theSlopeIsTheOneAlongTheVehicle() {
  double steep = Math.tan(Math.toRadians(14));
  for (double yaw : new double[]{0, 1, 2.5, -1.7}) {
   assertEquals(RAMP, HillForce.grade(on(steep, 0, yaw, CAR), heading(yaw)), 1e-9);
   assertEquals(-RAMP, HillForce.grade(on(-steep, 0, yaw, CAR), heading(yaw)), 1e-9);
   assertEquals(0, HillForce.grade(on(0, steep, yaw, CAR), heading(yaw)), 1e-9, "a road that leans sideways");
  }
 }
 @Test void threeWheelsOnARoadThatLeansSidewaysAreNoClimb() {
  for (int lifted = 0; lifted < 4; lifted++) {
   var contacts = on(0, .2, 0, CAR);
   contacts.remove(lifted);
   assertEquals(0, HillForce.grade(contacts, heading(0)), 1e-9);
  }
 }
 @Test void aBikeMeasuresTheLineBetweenItsWheels() {
  assertEquals(RAMP, HillForce.grade(on(Math.tan(Math.toRadians(14)), 0, 0, new double[]{0, .7}, new double[]{0, -.7}), heading(0)), 1e-9);
 }
 @Test void oneAxleOrNoneCannotTell() {
  assertTrue(Double.isNaN(HillForce.grade(List.of(), heading(0))));
  assertTrue(Double.isNaN(HillForce.grade(on(0, 0, 0, new double[]{-1, 2}), heading(0))));
  assertTrue(Double.isNaN(HillForce.grade(on(0, .3, 0, new double[]{-1, 2}, new double[]{1, 2}), heading(0))));
  assertTrue(Double.isNaN(HillForce.grade(on(0, 0, 0, CAR), new Vector3d(0, 1, 0))), "standing on its tail");
 }
 @Test void aLostContactKeepsTheSlopeForAMomentAndThenLetsGo() {
  var tracker = new HillForce.Tracker();
  var ramp = on(Math.tan(Math.toRadians(14)), 0, 0, CAR);
  for (int i = 0; i < 60; i++) tracker.update(ramp, heading(0));
  assertEquals(RAMP, tracker.grade(heading(0)), 1e-4);
  double held = tracker.grade(heading(0));
  for (int i = 0; i < HillForce.REMEMBER; i++) { tracker.update(List.of(), heading(0)); assertEquals(held, tracker.grade(heading(0))); }
  double before = held;
  for (int i = 0; i < 40; i++) { tracker.update(List.of(), heading(0)); assertTrue(tracker.grade(heading(0)) <= before); before = tracker.grade(heading(0)); }
  assertEquals(0, tracker.grade(heading(0)));
 }
 @Test void aStaircaseOfQuarterBlocksReadsAsItsSlope() {
  // One riser of .25 for each block: the axles go up one at a time.
  var tracker = new HillForce.Tracker();
  double lowest = 1, highest = 0;
  for (int i = 0; i < 400; i++) {
   double z = i * .05;
   var contacts = new ArrayList<Vector3d>();
   for (var w : CAR) contacts.add(new Vector3d(w[0], .25 * Math.floor(z + w[1]), z + w[1]));
   tracker.update(contacts, heading(0));
   if (i > 60) { lowest = Math.min(lowest, tracker.grade(heading(0))); highest = Math.max(highest, tracker.grade(heading(0))); }
  }
  assertTrue(lowest > .2 && highest < .28, lowest + " to " + highest);
 }
 @Test void aTrailerStillOnTheRampPullsAtATruckOverTheCrest() {
  double truck = 6000 * GRAVITY, trailer = 6000 * GRAVITY;
  var under = new HillForce.Tracker();
  assertFalse(under.measures());
  for (int i = 0; i < 60; i++) under.update(on(Math.tan(Math.toRadians(14)), 0, 0, CAR), heading(0));
  assertTrue(under.measures());
  assertEquals(0, under.grade(heading(Math.PI / 2)), 1e-9, "a truck pulling square across the slope");
  double pull = truck * 0 + trailer * under.grade(heading(0));
  assertEquals(trailer * RAMP, pull, 20);
  assertEquals(DRIVE + pull, HillForce.drive(DRIVE, truck + trailer, pull), 1e-9);
 }

 // --- Two wheels corner to corner, and turning on a slope.

 private static final double[][] CORNERS = {{.8, 1.5}, {-.8, -1.5}};
 private static final double STEEP = Math.tan(Math.toRadians(14));
 private static double sine(double slope) { return slope / Math.sqrt(1 + slope * slope); }

 @Test void twoWheelsCornerToCornerOnARoadThatLeansSidewaysAreNoClimb() {
  for (double yaw : new double[]{0, 1, -2.2})
   for (double across : new double[]{-.2, .2}) {
    var contacts = on(0, across, yaw, CORNERS);
    assertTrue(Double.isNaN(HillForce.grade(contacts, heading(yaw))));
    var tracker = new HillForce.Tracker();
    for (int i = 0; i < 100; i++) tracker.update(contacts, heading(yaw));
    assertFalse(tracker.measures());
    double weight = 8210 * GRAVITY;
    assertEquals(DRIVE, HillForce.drive(DRIVE, weight, weight * tracker.grade(heading(yaw))));
    assertEquals(BRAKE, HillForce.brake(BRAKE, weight * tracker.grade(heading(yaw))));
   }
 }
 @Test void aLineOfWheelsCountsOnlyAsFarAsItPointsWithTheVehicle() {
  // One side of a car, or a bike with twin wheels at the back: nothing sideways gets in.
  assertEquals(RAMP, HillForce.grade(on(STEEP, .2, 0, new double[]{.8, 1.5}, new double[]{.8, -1.5}), heading(0)), 1e-9);
  assertEquals(RAMP, HillForce.grade(on(STEEP, .2, 0, new double[]{0, .7}, new double[]{-.05, -.7}, new double[]{.05, -.7}), heading(0)), 1e-9);
  // However the line stands, a sideways lean gives at most a twentieth of itself.
  for (double off = 0; off < 1; off += .01) {
   double grade = HillForce.grade(on(0, .2, 0, new double[]{off, 1}, new double[]{-off, -1}), heading(0));
   assertTrue(Double.isNaN(grade) ? off > .04 : Math.abs(grade) <= .2 * HillForce.IN_LINE + 1e-9, off + " gives " + grade);
  }
 }
 @Test void everyHeadingOnADiagonalSlopeGetsItsOwnShare() {
  // The ground rises to one side and ahead at once; the vehicle turns all the way around on it.
  for (double[] slope : new double[][]{{.2, .2}, {STEEP, -.1}, {-.15, .25}})
   for (double yaw = 0; yaw < 2 * Math.PI; yaw += Math.PI / 36) {
    var h = heading(yaw);
    double expected = sine(slope[0] * h.x + slope[1] * h.z);
    var contacts = new ArrayList<Vector3d>();
    for (var w : CAR) {
     var at = new Vector3d(w[0], 0, w[1]).rotateY(yaw);
     contacts.add(at.set(at.x, slope[0] * at.x + slope[1] * at.z, at.z));
    }
    assertEquals(expected, HillForce.grade(contacts, h), 1e-9);
    for (int lifted = 0; lifted < 4; lifted++) {
     var three = new ArrayList<>(contacts);
     three.remove(lifted);
     assertEquals(expected, HillForce.grade(three, h), 1e-9);
    }
    var bike = List.of(new Vector3d(h.x, slope[0] * h.x + slope[1] * h.z, h.z).mul(.7), new Vector3d(h.x, slope[0] * h.x + slope[1] * h.z, h.z).mul(-.7));
    assertEquals(expected, HillForce.grade(bike, h), 1e-9);
   }
 }
 /** A tracker that has stood on a slope that rises by {@code east} and {@code south}, facing {@code yaw}. */
 private static HillForce.Tracker settled(double east, double south, double yaw) {
  var tracker = new HillForce.Tracker();
  for (int i = 0; i < 100; i++) tracker.update(ground(east, south, yaw, CAR), heading(yaw));
  return tracker;
 }
 private static List<Vector3d> ground(double east, double south, double yaw, double[]... wheels) {
  var out = new ArrayList<Vector3d>();
  for (var w : wheels) { var at = new Vector3d(w[0], 0, w[1]).rotateY(yaw); out.add(at.set(at.x, east * at.x + south * at.z, at.z)); }
  return out;
 }
 @Test void aTurnWithNoWheelDownDoesNotTurnTheSlope() {
  var tracker = settled(0, STEEP, 0);
  assertEquals(RAMP, tracker.grade(heading(0)), 1e-9);
  tracker.update(List.of(), heading(Math.PI / 2));
  // It climbs ahead of where it was, not of where it points now.
  assertEquals(RAMP, tracker.grade(heading(0)), 1e-9);
  assertEquals(0, tracker.grade(heading(Math.PI / 2)), 1e-9);
  assertEquals(-RAMP, tracker.grade(heading(Math.PI)), 1e-9);
 }
 @Test void theSlopeFollowsAHeadingWithoutAJumpThroughEveryDropout() {
  // Spinning on a diagonal slope with wheels touching only now and then.
  for (int gap : new int[]{0, 1, 3, HillForce.REMEMBER}) {
   var tracker = settled(.2, .15, 0);
   double turn = Math.toRadians(6), before = tracker.grade(heading(0));
   for (int i = 1; i <= 240; i++) {
    double yaw = i * turn;
    tracker.update(i % (gap + 1) == 0 ? ground(.2, .15, yaw, CAR) : List.of(), heading(yaw));
    double now = tracker.grade(heading(yaw)), expected = sine(.2 * heading(yaw).x + .15 * heading(yaw).z);
    assertEquals(expected, now, HillForce.FLAT + 1e-9, "gap " + gap + " tick " + i);
    assertTrue(Math.abs(now - before) <= .25 * turn + 2 * HillForce.FLAT, "no jump at tick " + i);
    before = now;
   }
  }
 }
 @Test void aBikeThatTurnsOnASlopeKeepsWhatItKnowsOfItAndForgetsTheRest() {
  // Straight up, then across: the bike's own line measures nothing of the slope beside it now.
  double[][] bike = {{0, .7}, {0, -.7}};
  var tracker = new HillForce.Tracker();
  for (int i = 0; i < 100; i++) tracker.update(ground(0, STEEP, 0, bike), heading(0));
  assertEquals(RAMP, tracker.grade(heading(0)), 1e-9);
  tracker.update(ground(0, STEEP, Math.PI / 2, bike), heading(Math.PI / 2));
  assertEquals(0, tracker.grade(heading(Math.PI / 2)), 1e-9);
  assertTrue(tracker.grade(heading(0)) > .85 * RAMP, "still there after one tick");
  for (int i = 0; i < 80; i++) tracker.update(ground(0, STEEP, Math.PI / 2, bike), heading(Math.PI / 2));
  assertEquals(0, tracker.grade(heading(0)), "not known any more, so nothing is added");
 }
 // --- Who holds a trailer on a slope.

 @Test void aTrailerThatBrakesAlongHoldsItselfAndLeavesTheTruckItsOwnBrakes() {
  double truck = 6160 * GRAVITY * RAMP, trailer = 12000 * GRAVITY * RAMP;
  for (double side : new double[]{1, -1}) {
   double its = HillForce.brake(BRAKE, side * trailer);
   assertEquals(0, HillForce.unheld(side * trailer, its), 0);
   assertEquals(HillForce.brake(BRAKE, side * truck), HillForce.brake(BRAKE, side * truck + HillForce.unheld(side * trailer, its)));
  }
 }
 @Test void aTrailerThatRollsFreeIsHeldByItsTruckUphillAndDown() {
  double truck = 6160 * GRAVITY * RAMP, trailer = 12000 * GRAVITY * RAMP;
  for (double side : new double[]{1, -1}) {
   double brakes = HillForce.brake(BRAKE, side * truck + HillForce.unheld(side * trailer, 0));
   assertEquals(HillForce.HOLD * (truck + trailer), brakes, 1e-9);
   assertTrue(HillForce.brake(BRAKE, side * truck) < truck + trailer, "its own weight alone was not enough");
   // Brakes that hold part of it leave the rest, the same way along the slope.
   assertEquals(side * (trailer - 5000), HillForce.unheld(side * trailer, 5000), 1e-9);
  }
  assertEquals(BRAKE, HillForce.brake(BRAKE, HillForce.unheld(0, 0)), "nothing on the flat");
 }
 // --- The way the ground pushes.

 private static HillForce.Tracker standsOn(double along, double across, double yaw, double[]... wheels) {
  var tracker = new HillForce.Tracker();
  for (int i = 0; i < 100; i++) tracker.update(on(along, across, yaw, wheels), heading(yaw));
  return tracker;
 }
 /** A body with its nose {@code nose} degrees up and leaned over by {@code roll} degrees. */
 private static Quaterniond body(double yaw, double nose, double roll) {
  return new Quaterniond().rotateY(yaw).rotateX(Math.toRadians(-nose)).rotateZ(Math.toRadians(roll));
 }
 private static Vector3d push(HillForce.Tracker road, Quaterniond body) {
  Vector3d up = body.transform(new Vector3d(0, 1, 0)), forward = body.transform(new Vector3d(0, 0, 1));
  return road.drivesOnIt(up, forward) ? WheelRoad.push(up, forward, road.slope(forward)) : up;
 }
 private static void assertSame(Vector3d expected, Vector3d actual) {
  assertEquals(0, expected.distance(actual), 1e-9, () -> expected + " but was " + actual);
 }

 @Test void aTruckThatStandsNoseUpOnAFlatRoadIsNotPushedBackwards() {
  // Measured: a tow truck that stands 4.4 degrees nose-up. Along its own up that is .84 m/s2
  // backwards, and with its trailer it drives with .44.
  for (double yaw : new double[]{0, 1, 2.5, -1.7})
   for (double nose : new double[]{-12, -4.4, 0, 4.4, 12})
    assertSame(new Vector3d(0, 1, 0), push(standsOn(0, 0, yaw, CAR), body(yaw, nose, 0)));
 }
 @Test void aRampPushesStraightOutOfItselfWhateverTheNoseDoes() {
  double steep = Math.tan(Math.toRadians(14));
  for (double yaw : new double[]{0, 1, -1.7})
   for (double nose : new double[]{10, 14, 18})
    assertSame(body(yaw, 14, 0).transform(new Vector3d(0, 1, 0)), push(standsOn(steep, 0, yaw, CAR), body(yaw, nose, 0)));
 }
 @Test void aBodyInLineWithItsRoadIsPushedExactlyAsBefore() {
  double steep = Math.tan(Math.toRadians(14));
  var body = body(.7, 14, 0);
  assertSame(body.transform(new Vector3d(0, 1, 0)), push(standsOn(steep, 0, .7, CAR), body));
  assertSame(new Vector3d(0, 1, 0), push(standsOn(0, 0, .7, CAR), body(.7, 0, 0)));
 }
 @Test void aLeanSidewaysStaysInThePush() {
  double[][] bike = {{0, .8}, {0, -.8}};
  for (double roll : new double[]{-35, -10, 10, 35}) {
   var level = body(.4, 0, roll);
   assertSame(level.transform(new Vector3d(0, 1, 0)), push(standsOn(0, 0, .4, bike), level));
   var push = push(standsOn(0, 0, .4, bike), body(.4, 5, roll));
   assertEquals(0, push.dot(heading(.4)), 1e-9, "nothing along the road");
   assertEquals(1, push.length(), 1e-12);
   assertEquals(Math.sin(Math.toRadians(roll)), push.dot(new Vector3d(-1, 0, 0).rotateY(.4)), 2e-3);
  }
 }
 @Test void inTheAirAndInAWheelieItStaysTheBodysOwn() {
  var body = body(.4, 25, 3);
  var up = body.transform(new Vector3d(0, 1, 0));
  assertSame(up, push(new HillForce.Tracker(), body));
  var tracker = standsOn(0, 0, .4, CAR);
  for (int i = 0; i <= HillForce.REMEMBER; i++) tracker.update(on(0, 0, .4, new double[]{-.8, -1.5}, new double[]{.8, -1.5}), heading(.4));
  assertSame(up, push(tracker, body));
 }
 @Test void aBodyFarOutOfLineWithItsRoadIsNotDriving() {
  var body = body(0, 40, 0);
  assertSame(body.transform(new Vector3d(0, 1, 0)), push(standsOn(0, 0, 0, CAR), body));
 }
 @Test void theGroundToTheSideTurnsWithTheVehicle() {
  // A hill that rises along x. A car along z has it at its side; one along x has it ahead.
  var tracker = new HillForce.Tracker();
  Vector3d alongZ = new Vector3d(0, 0, 1), alongX = new Vector3d(1, 0, 0);
  assertEquals(0, tracker.across(alongZ));
  var contacts = java.util.List.of(new Vector3d(-1, -.25, -2), new Vector3d(1, .25, -2), new Vector3d(-1, -.25, 2), new Vector3d(1, .25, 2));
  for (int i = 0; i < 60; i++) tracker.update(contacts, alongZ);
  assertEquals(.25, tracker.across(alongZ), 1e-4);
  assertEquals(-.25, tracker.across(new Vector3d(0, 0, -1)), 1e-4);
  assertEquals(0, tracker.across(alongX), 1e-9);
  assertEquals(0, tracker.across(new Vector3d(0, 1, 0)));
 }
}
