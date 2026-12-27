package io.github.brooswitminecraft.div.experimental;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
/** A braked vehicle on a slope, tick by tick as the game does it: tire forces first, then Sable's own
 * steps with gravity in each. */
class HoldOnSlopeTest {
 /** Gravity comes in many small steps: standing vehicles in the game end their ticks as with these. */
 private static final int STEPS = 34;
 private static final double DT = .05, GRAVITY = 11, MASS = 5800;
 private static final double MILD = Math.atan(.25), STEEP = Math.atan(.5);

 /** Blocks a vehicle has moved after {@code seconds}, along the slope's fall. It stands with its
  * nose {@code turned} away from straight up the slope. */
 private static double slides(double slope, double turned, boolean ahead, double brake, double friction, int steps, double seconds) {
  // The ground's own directions: up the slope, and out of it.
  Vector3d uphill = new Vector3d(0, Math.sin(slope), Math.cos(slope)), out = new Vector3d(0, Math.cos(slope), -Math.sin(slope));
  Quaterniond q = new Quaterniond().rotateX(-slope).rotateY(turned);
  Vector3d forward = q.transform(new Vector3d(0, 0, 1)), right = new Vector3d(out).cross(forward);
  assertEquals(0, forward.dot(out), 1e-9);
  Vector3d inertia = new Vector3d(9000, 10000, 3000), gravity = new Vector3d(0, -GRAVITY, 0), velocity = new Vector3d();
  double load = MASS * GRAVITY * Math.cos(slope) / 4, moved = 0;
  var contacts = new MultiContactFrictionSolver.FrictionContact[4];
  for (int i = 0; i < 4; i++) {
   // Level with the middle of the mass, so the vehicle doesn't turn: this is about the slide alone.
   Vector3d at = q.transform(new Vector3d(i % 2 == 0 ? -1 : 1, 0, i < 2 ? -2 : 2));
   contacts[i] = new MultiContactFrictionSolver.FrictionContact(at, forward, right, load, 1, 1, 1, brake > 0 ? 1 : 0, 1, 1);
  }
  for (int tick = 0; tick < seconds / DT; tick++) {
   Vector3d working = new Vector3d(velocity).fma(GRAVITY * Math.cos(slope) * DT, out);
   if (ahead) working.add(MultiContactFrictionSolver.gravityAhead(gravity, DT));
   var tires = MultiContactFrictionSolver.solveFriction(contacts, MASS, inertia, q, new Quaterniond(q).invert(), working, new Vector3d(),
     brake / 4, 0, friction, 1, DT, MultiContactFrictionSolver.FRICTION_SOLVER_ITERATIONS);
   for (var tire : tires) velocity.fma(tire.longitudinal() * DT / MASS, forward).fma(tire.lateral() * DT / MASS, right);
   velocity.fma(GRAVITY * Math.cos(slope) * DT, out);
   for (int step = 0; step < steps; step++) {
    velocity.fma(DT / steps, gravity);
    moved -= velocity.dot(uphill) * DT / steps;
   }
  }
  return moved;
 }

 @Test void withoutGravityAheadABrakedTruckCreepsDown() {
  assertTrue(slides(MILD, 0, false, 60000, 1, STEPS, 60) > 2, "what the game showed: a few centimeters a second");
 }
 @Test void aBrakedVehicleKeepsOnlyALittleOfThatCreepWhicheverWayItPoints() {
  for (double slope : new double[]{Math.atan(.1), Math.atan(.2), MILD, STEEP}) {
   for (double turned : new double[]{0, .4, Math.PI / 2, 2, Math.PI}) {
    // What is left is what a fixed number of passes doesn't settle between four wheels.
    double before = slides(slope, turned, false, 60000, 1, STEPS, 60);
    assertTrue(before > 1, "it crept");
    assertEquals(0, slides(slope, turned, true, 60000, 1, STEPS, 60), .15 * before, "slope " + slope + " turned " + turned);
   }
  }
 }
 @Test void anotherNumberOfStepsLeavesOnlyAPartOfTheCreep() {
  for (int steps : new int[]{2, 4, 8, 200}) {
   assertTrue(Math.abs(slides(MILD, 0, true, 60000, 1, steps, 60)) < .4 * slides(MILD, 0, false, 60000, 1, steps, 60), steps + " steps");
  }
 }
 @Test void aStandingVehicleEndsItsTicksAsFastDownwardAsInTheGame() {
  assertEquals(.4855, 1 - (STEPS + 1) / (2. * STEPS), .0005, "of a tick's gravity");
  assertEquals((STEPS + 1) / (2. * STEPS), MultiContactFrictionSolver.GRAVITY_SHARE, .0005);
 }
 @Test void itHoldsNoMoreThanBrakesAndGripDo() {
  double free = .5 * GRAVITY * Math.sin(MILD) * 100;
  // Not braked: it rolls away, with and without, against its rolling resistance alone.
  assertEquals(slides(MILD, 0, false, 0, 1, STEPS, 10), slides(MILD, 0, true, 0, 1, STEPS, 10), .5);
  assertTrue(slides(MILD, 0, true, 0, 1, STEPS, 10) > .8 * free);
  // Brakes half as strong as the slope's pull, or half the grip it takes: it slides.
  assertTrue(slides(MILD, 0, true, .5 * MASS * GRAVITY * Math.sin(MILD), 1, STEPS, 10) > .4 * free);
  assertTrue(slides(MILD, 0, true, 60000, .5 * Math.tan(MILD), STEPS, 10) > .4 * free);
 }
 @Test void onTheFlatItIsNothing() {
  assertEquals(0, slides(0, .7, true, 60000, 1, STEPS, 60), 1e-12);
  var ahead = MultiContactFrictionSolver.gravityAhead(new Vector3d(0, -GRAVITY, 0), DT);
  assertEquals(0, ahead.x, 0);
  assertEquals(0, ahead.z, 0);
 }
}
