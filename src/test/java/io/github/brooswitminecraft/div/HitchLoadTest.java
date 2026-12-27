package io.github.brooswitminecraft.div;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
/** One body of a braked, coupled pair at rest: its wheels and its hitch hold it up together. */
class HitchLoadTest {
 private static final double DT = .05, GRAVITY = 11, MASS = 3000;
 /** How much of the speed that gravity gives in a tick a body moves by. */
 private static final double SPREAD = .5145;

 /** Blocks a second a body drifts forward in the end with its brakes on. {@code hitch} is what the
  * other half really puts on it: up at a trailer's nose, down at a truck's tail. {@code early} is the
  * same as {@link #SPREAD} for the hitch: 1 when all of it comes at the tick's start. */
 private static double drift(double slope, double noseUp, double hitch, double hitchZ, double frontZ, double rearZ, boolean counted, double early, Standstill standstill) {
  Quaterniond road = new Quaterniond().rotateX(-slope), q = new Quaterniond(road).rotateX(-noseUp), inverse = new Quaterniond(q).invert();
  Vector3d forward = q.transform(new Vector3d(0, 0, 1)), right = new Vector3d(1, 0, 0);
  Vector3d out = new Vector3d(0, Math.cos(slope), -Math.sin(slope)), along = new Vector3d(0, Math.sin(slope), Math.cos(slope));
  Vector3d inertia = new Vector3d(4250, 5000, 1250), gravity = new Vector3d(0, -GRAVITY, 0);
  double weight = MASS * GRAVITY * Math.cos(slope), wheels = weight - hitch;
  // The brakes hold it from below its middle, which puts more of it on the downhill wheels.
  double leans = -1.1 * MASS * GRAVITY * Math.sin(slope);
  double front = (leans - hitch * hitchZ - wheels * rearZ) / (frontZ - rearZ), rear = wheels - front;
  assertTrue(front > 0 && rear > 0, "it stands");
  var load = new HitchLoad();
  double speed = 0, moved = 0, drifts = 0;
  for (int tick = 0; tick < 600; tick++) {
   // What the last tick ends with: gravity and the hitch have taken back more than they moved it by.
   Vector3d working = new Vector3d(along).mul(speed).fma(-(1 - SPREAD) * GRAVITY * Math.cos(slope) * DT, out), turning = new Vector3d();
   HitchLoad.push(working, turning, new Vector3d(out).mul((1 - early) * hitch * DT), road.transform(new Vector3d(0, -.4, hitchZ)), MASS, inertia, q, inverse);
   working.add(MultiContactFrictionSolver.gravityAhead(gravity, DT));
   var stands = new ArrayList<HitchLoad.Wheel>();
   var contacts = new MultiContactFrictionSolver.FrictionContact[4];
   for (int i = 0; i < 4; i++) {
    double normal = (i < 2 ? front : rear) / 2;
    Vector3d at = road.transform(new Vector3d(i % 2 == 0 ? .8 : -.8, -1.1, i < 2 ? frontZ : rearZ));
    contacts[i] = new MultiContactFrictionSolver.FrictionContact(at, forward, right, normal, 1, 1, 1, 1, 1, 1);
    stands.add(new HitchLoad.Wheel(at, normal, out));
   }
   // The very code the game runs, so that a hitch that doesn't hear of the wheels' load shows here.
   load.support(working, turning, stands, counted ? List.of(road.transform(new Vector3d(0, -.4, hitchZ))) : List.of(), out, weight, DT, MASS, inertia, q, inverse);
   if (standstill != null) working.add(standstill.drift(new Vector3d(along).mul(moved), q, out.mul(-1.1, new Vector3d()), out, true, DT).velocity());
   for (var tire : MultiContactFrictionSolver.solveFriction(contacts, MASS, inertia, q, inverse, working, turning, 30000, 0, 1, 1, DT,
     MultiContactFrictionSolver.FRICTION_SOLVER_ITERATIONS)) speed += tire.longitudinal() * forward.dot(along) * DT / MASS;
   speed -= GRAVITY * Math.sin(slope) * DT;
   // Its average over the tick.
   drifts = speed + (1 - SPREAD) * GRAVITY * Math.sin(slope) * DT;
   moved += drifts * DT;
  }
  if (standstill != null) assertEquals(0, moved, .03, "a braked vehicle ends up where it stopped");
  return drifts;
 }
 private static double truck(double slope, double noseUp, boolean counted) { return drift(slope, noseUp, -4000, -2.8, 1.7, -1.7, counted, 1, null); }
 private static double trailer(double slope, double noseUp, boolean counted) { return drift(slope, noseUp, 4000, 2.8, .4, -1.8, counted, 1, null); }

 @Test void withoutTheHitchBothHalvesRollForwardOnTheirBrakes() {
  assertTrue(truck(0, 0, false) > .1, "what the game showed: a tenth of a block a second and more");
  assertTrue(trailer(0, 0, false) > .1);
 }
 @Test void withItTheyStandOnTheFlatAndOnASlope() {
  for (double slope : new double[]{0, .1, .25, -.1, -.25}) {
   assertEquals(0, truck(slope, 0, true), .01, "truck on " + slope);
   assertEquals(0, trailer(slope, 0, true), .01, "trailer on " + slope);
  }
 }
 /** In the game a heavy pair's hitch acted all at the start of a tick, a light pair's as late as
  * gravity. The sum can only go by one of them. */
 @Test void theyStandHoweverLateInATickTheHitchActs() {
  assertTrue(Math.abs(drift(0, 0, -4000, -2.8, 1.7, -1.7, true, .5, null)) > .03, "by itself the sum is off");
  for (double early : new double[]{.3, .5, .75, 1}) for (double slope : new double[]{0, .25, -.25}) for (double nose : new double[]{0, .09}) {
   assertEquals(0, drift(slope, nose, -4000, -2.8, 1.7, -1.7, true, early, new Standstill()), 1e-4, "truck, " + early + " on " + slope);
   assertEquals(0, drift(slope, nose, 4000, 2.8, .4, -1.8, true, early, new Standstill()), 1e-4, "trailer, " + early + " on " + slope);
  }
 }
 @Test void aTruckThatStandsNoseUpHoldsToo() {
  assertTrue(truck(0, Math.toRadians(4.7), false) > .05);
  assertEquals(0, truck(0, Math.toRadians(4.7), true), .02);
 }
 @Test void itFindsTheLoadAndLetsGoOfIt() {
  var load = new HitchLoad();
  for (int tick = 0; tick < 60; tick++) load.follow(30000, 34000, true);
  assertEquals(-4000, load.follow(30000, 34000, true), 20, "a truck carries more than itself");
  assertEquals(-4000, load.follow(30000, 0, true), 20, "nothing is measured in the air");
  assertEquals(-4000, load.follow(30000, Double.NaN, true), 20);
  assertEquals(0, load.follow(30000, 34000, false), 0, "uncoupled");
  assertEquals(-400, load.follow(30000, 34000, true), 1e-9, "a bump moves it by a tenth");
 }
 /** The Burro and its trailer, as driven: 8150 and 10000 kg, 31000 N on the hitch. */
 private static double pairPull(double truckGrade, double trailerGrade) {
  return 8150 * GRAVITY * truckGrade + HitchLoad.pull(10000 * GRAVITY, 31000, trailerGrade) + 31000 * truckGrade;
 }
 @Test void aTruckCarriesTheHitchUpTheRampWhileItsTrailerIsStillOnTheFlat() {
  double wheels = (8150 * GRAVITY + 31000) * .26;
  assertEquals(wheels, pairPull(.26, 0), 1e-6);
  double left = 8150 * GRAVITY * .26, weight = 18150 * GRAVITY;
  assertTrue(HillForce.drive(8000, weight, left) < wheels, "left out, full throttle doesn't hold it");
  assertTrue(HillForce.drive(8000, weight, pairPull(.26, 0)) >= wheels + 8000 - 1e-6, "counted, it pulls as on the flat");
 }
 @Test void onOneSlopeItMakesNoDifferenceWhoCarriesIt() {
  assertEquals(18150 * GRAVITY * .2, pairPull(.2, .2), 1e-6);
  assertTrue(pairPull(0, .2) < 10000 * GRAVITY * .2, "over the crest the truck has that part up already");
 }
}
