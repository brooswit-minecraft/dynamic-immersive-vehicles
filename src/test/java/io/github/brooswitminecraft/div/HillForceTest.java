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
   assertEquals(BRAKE, HillForce.brake(BRAKE, mass * GRAVITY, 0));
  }
 }
 @Test void anOrdinaryCarKeepsTheDefaultsOnARampToo() {
  for (double mass : new double[]{450, 1500, 2000}) {
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, mass * GRAVITY * RAMP));
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, mass * GRAVITY * SLABS));
   assertEquals(BRAKE, HillForce.brake(BRAKE, mass * GRAVITY, RAMP));
  }
 }
 @Test void aHeavyTruckClimbsAndHoldsAnOrdinaryRamp() {
  for (double mass : new double[]{4000, 8210, 40000}) {
   double weight = mass * GRAVITY, down = weight * RAMP;
   assertTrue(HillForce.drive(DRIVE, weight, weight * RAMP) > down, "climbs at " + mass);
   // With no more to spare than the same truck has on the flat.
   assertTrue(HillForce.drive(DRIVE, weight, weight * RAMP) - down <= DRIVE + 1e-9);
   assertTrue(HillForce.brake(BRAKE, weight, RAMP) > 1.4 * down);
   assertEquals(HillForce.brake(BRAKE, weight, RAMP), HillForce.brake(BRAKE, weight, -RAMP));
  }
 }
 @Test void aHeavyTruckDoesNotClimbAStaircaseOfSlabs() {
  double weight = 8210 * GRAVITY;
  assertTrue(HillForce.drive(DRIVE, weight, weight * SLABS) < weight * SLABS);
 }
 @Test void growsWithoutAJump() {
  for (double mass = 1000; mass < 20000; mass += 10)
   for (double rise : new double[]{.01, RAMP, SLABS}) {
    double step = HillForce.drive(DRIVE, (mass + 10) * GRAVITY, (mass + 10) * GRAVITY * rise) - HillForce.drive(DRIVE, mass * GRAVITY, mass * GRAVITY * rise);
    assertTrue(step >= 0 && step <= 10 * GRAVITY * HillForce.MAX_CLIMB + 1e-6);
   }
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
   assertEquals(DRIVE, HillForce.drive(DRIVE, weight, weight * tracker.grade()));
   assertEquals(BRAKE, HillForce.brake(BRAKE, weight, tracker.grade()));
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
  assertEquals(RAMP, tracker.grade(), 1e-4);
  double held = tracker.grade();
  for (int i = 0; i < HillForce.REMEMBER; i++) { tracker.update(List.of(), heading(0)); assertEquals(held, tracker.grade()); }
  double before = held;
  for (int i = 0; i < 40; i++) { tracker.update(List.of(), heading(0)); assertTrue(tracker.grade() <= before); before = tracker.grade(); }
  assertEquals(0, tracker.grade());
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
   if (i > 60) { lowest = Math.min(lowest, tracker.grade()); highest = Math.max(highest, tracker.grade()); }
  }
  assertTrue(lowest > .2 && highest < .28, lowest + " to " + highest);
 }
 @Test void aTrailerStillOnTheRampPullsAtATruckOverTheCrest() {
  double truck = 6000 * GRAVITY, trailer = 6000 * GRAVITY;
  var under = new HillForce.Tracker();
  assertFalse(under.measures());
  for (int i = 0; i < 60; i++) under.update(on(Math.tan(Math.toRadians(14)), 0, 0, CAR), heading(0));
  assertTrue(under.measures());
  assertEquals(0, under.gradeAlong(heading(Math.PI / 2)), 1e-9, "a truck pulling square across the slope");
  double pull = truck * 0 + trailer * under.gradeAlong(heading(0));
  assertEquals(trailer * RAMP, pull, 20);
  assertEquals(DRIVE + pull, HillForce.drive(DRIVE, truck + trailer, pull), 1e-9);
 }
}
