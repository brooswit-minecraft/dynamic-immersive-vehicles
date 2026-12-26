package io.github.brooswitminecraft.div;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.FrictionContact;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LandingGearTest {
 private static final double EPS = 1e-9;
 /** A taildragger's own numbers: main wheels ahead of the middle, a skid far back and higher up. */
 private static final double[] TAIL_Z = {0.78, 0.78, -6.06}, TAIL_Y = {-2.82, -2.82, -1.55};

 @Test void taildraggerHullClearsTheGroundLineAtBothEnds() {
  double under = LandingGear.underside(TAIL_Z, TAIL_Y, -6.69, 2.69, -2.69, 0.56, 0.2);
  double slope = (-2.82 + 1.55) / (0.78 + 6.06);
  for (double end : new double[] {-6.69, 2.69})
   assertTrue(under >= -2.82 + slope * (end - 0.78) + 0.2 - EPS, "end " + end);
 }

 @Test void levelGearRaisesTheHullOnlyAsFarAsNeeded() {
  double[] z = {3, -1, -1}, y = {-1.5, -1.5, -1.5};
  assertEquals(-1.3, LandingGear.underside(z, y, -5, 4, -1.6, 1, 0.2), EPS);
  assertEquals(-0.9, LandingGear.underside(z, y, -5, 4, -0.9, 1, 0.2), EPS, "a hull that already clears keeps its shape");
 }

 @Test void noGearLeavesTheHullAlone() {
  assertEquals(-2, LandingGear.underside(new double[0], new double[0], -5, 4, -2, 1, 0.2), EPS);
 }

 @Test void skidsAtOnePlaceAlongTheHullCountAsLevel() {
  assertEquals(-0.8, LandingGear.underside(new double[] {0.1, 0}, new double[] {-1, -0.9}, -5, 4, -2, 1, 0.2), EPS);
 }

 @Test void theHullNeverLosesMoreThanItsShare() {
  double under = LandingGear.underside(new double[] {1, -1}, new double[] {5, 5}, -5, 4, -2, 2, 0.2);
  assertEquals(2 - LandingGear.MIN_HULL_SHARE * 4, under, EPS);
  assertEquals(-2, LandingGear.underside(new double[] {Double.NaN, 1}, new double[] {0, 0}, -5, 4, -2, 2, 0.2), 4.0);
 }

 @Test void gearCountsAsFoldedOnlyOnceItHasLeftItsPlaceByItsOwnRadius() {
  assertFalse(LandingGear.foldedAway(-1, -1, 0.8), "down");
  assertFalse(LandingGear.foldedAway(-0.8, -1, 0.8), "pushed up by the suspension");
  assertFalse(LandingGear.foldedAway(-1.5, -1, 0.8), "let down from a folded mount");
  assertTrue(LandingGear.foldedAway(0, -1, 0.8), "folded up");
 }

 @Test void noseWheelTurnsWithTheRudderAndTailWheelAgainstIt() {
  assertArrayEquals(new double[] {1, 1, 1}, LandingGear.steerSigns(new double[] {3, -1, -1}, new boolean[] {true, false, false}), EPS);
  assertArrayEquals(new double[] {1, 1, -1}, LandingGear.steerSigns(new double[] {1, 1, -6}, new boolean[] {false, false, true}), EPS);
  assertEquals(0, LandingGear.steerSigns(new double[0], new boolean[0]).length);
 }

 /** Which way a gear leg pushes in the world, for an aircraft turned by {@code q} on this ground. */
 private static Vector3d push(Quaterniond q, Vector3d groundUp) {
  double lean = LandingGear.lean(q.conjugate(new Quaterniond()).transform(new Vector3d(groundUp)));
  return new Quaterniond(q).rotateX(lean).transform(new Vector3d(0, 1, 0));
 }

 @Test void aParkedTaildraggerIsPushedStraightUpWhicheverWayItFaces() {
  for (double yaw = 0; yaw < 6.2; yaw += .7) for (double nose : new double[] {-11, 0, 11, 20}) {
   var q = new Quaterniond().rotateY(yaw).rotateX(-Math.toRadians(nose));
   var push = push(q, new Vector3d(0, 1, 0));
   assertEquals(1, push.y, 1e-9, "yaw " + yaw + ", nose " + nose);
  }
 }

 @Test void onASlopeTheGearPushesAwayFromTheSlope() {
  var up = new Vector3d(0, 1, -.2).normalize(); // rises toward +z by 1 in 5
  var push = push(new Quaterniond().rotateX(-Math.toRadians(11)), up);
  assertEquals(0, push.distance(up), 1e-9);
 }

 @Test void theGearDoesNotStraightenABankAndDoesNotReachUnderAnAircraftOnItsBack() {
  var bank = new Quaterniond().rotateZ(.4);
  assertEquals(0, push(bank, new Vector3d(0, 1, 0)).distance(bank.transform(new Vector3d(0, 1, 0))), 1e-9);
  assertTrue(push(new Quaterniond().rotateX(Math.PI * .9), new Vector3d(0, 1, 0)).y < 0);
 }

 @Test void aLongTailDoesNotPullAHelicopterOffItsSkids() {
  double[] skids = {-1, -1, 2.5, 2.5}; // the box of a real one: its middle is 1.28 behind the rear skids
  double[] ends = LandingGear.balanced(skids, -8.19, 3.63);
  assertEquals(3.63, ends[1], EPS, "the nose keeps its place");
  assertEquals(-1 + LandingGear.BALANCE_MARGIN * 3.5, (ends[0] + ends[1]) / 2, EPS);
  assertTrue(ends[0] > -8.19);
 }

 @Test void theSameHoldsForALongNose() {
  double[] tail = LandingGear.balanced(new double[] {-1, 2.5}, -8.19, 3.63), nose = LandingGear.balanced(new double[] {1, -2.5}, -3.63, 8.19);
  assertEquals(-tail[1], nose[0], EPS);
  assertEquals(-tail[0], nose[1], EPS);
 }

 @Test void anAircraftOverItsGearKeepsItsWholeHull() {
  assertArrayEquals(new double[] {-6.69, 2.69}, LandingGear.balanced(TAIL_Z, -6.69, 2.69), EPS, "taildragger");
  assertArrayEquals(new double[] {-5, 5}, LandingGear.balanced(new double[] {3, -2, -2}, -5, 5), EPS, "nose wheel");
 }

 @Test void aNoseWheelCarriesAThirdOfTheWeight() {
  // The middle of the hull is right over the main wheels, so the nose wheel would carry next to nothing.
  double[] gear = {1.2, -.1, -.1}, ends = LandingGear.balanced(gear, -2.3, 2);
  double middle = (ends[0] + ends[1]) / 2, onNose = (middle + .1) / 1.3;
  assertEquals(1.0 / 3, onNose, EPS);
  assertEquals(2, ends[1], EPS);
 }

 @Test void withoutGearToBalanceOnTheHullStaysWhole() {
  double[] whole = {-8, 3};
  assertArrayEquals(whole, LandingGear.balanced(new double[0], -8, 3), EPS);
  assertArrayEquals(whole, LandingGear.balanced(new double[] {1, 1.1}, -8, 3), EPS, "gear in one place");
  assertArrayEquals(whole, LandingGear.balanced(new double[] {Double.NaN, 1}, -8, 3), EPS);
  assertArrayEquals(whole, LandingGear.balanced(new double[] {2.9, 9}, -8, 3), EPS, "gear beyond the nose");
 }

 @Test void balancingAgainChangesNothing() {
  double[] skids = {-1, 2.5}, once = LandingGear.balanced(skids, -8.19, 3.63);
  assertArrayEquals(once, LandingGear.balanced(skids, once[0], once[1]), 1e-9);
 }
 /** The boxes of a helicopter: a cabin, a thin boom behind it that starts half way up, and a fin. */
 private static final java.util.List<double[]> HELICOPTER = java.util.List.of(
  new double[] {-1, -1.5, -2.2, 1, 1.2, 3.63}, new double[] {-.25, 0, -7.5, .25, .5, -2.2}, new double[] {-.8, -.3, -8.19, .8, 1.6, -7.2});
 private static final double[] HULL = {-1, -1.5, -8.19, 1, 1.6, 3.63};

 @Test void theTailThatIsLeftOutStaysSolidWhereTheHullIs() {
  double[] ends = LandingGear.balanced(new double[] {-1, 2.5}, HULL[2], HULL[5]);
  double[] tail = LandingGear.leftOutEnd(HELICOPTER, HULL, ends);
  assertArrayEquals(new double[] {-.8, -.3, -8.19, .8, 1.6, ends[0]}, tail, EPS, "from the main box to the very end, and no lower than the tail hangs");
 }

 @Test void theSameHoldsForANoseThatIsLeftOut() {
  var turned = HELICOPTER.stream().map(b -> new double[] {b[0], b[1], -b[5], b[3], b[4], -b[2]}).toList();
  double[] hull = {-1, -1.5, -3.63, 1, 1.6, 8.19}, ends = LandingGear.balanced(new double[] {1, -2.5}, hull[2], hull[5]);
  assertArrayEquals(new double[] {-.8, -.3, ends[1], .8, 1.6, 8.19}, LandingGear.leftOutEnd(turned, hull, ends), EPS);
 }

 @Test void nothingIsAddedToAHullThatKeepsBothEnds() {
  assertNull(LandingGear.leftOutEnd(HELICOPTER, HULL, new double[] {HULL[2], HULL[5]}));
  assertNull(LandingGear.leftOutEnd(HELICOPTER, HULL, new double[] {HULL[2] + .04, HULL[5]}), "a sliver");
  assertNull(LandingGear.leftOutEnd(java.util.List.of(), HULL, new double[] {-3, HULL[5]}), "nothing solid there");
 }

 @Test void theEndNeverReachesOutOfTheHull() {
  double[] hull = {-.5, 0, -8, .5, 1, 3.63};
  assertArrayEquals(new double[] {-.5, 0, -8, .5, 1, -3}, LandingGear.leftOutEnd(HELICOPTER, hull, new double[] {-3, 3.63}), EPS);
 }

 @Test void theEndBarelyMovesTheWeight() {
  double[] skids = {-1, 2.5}, ends = LandingGear.balanced(skids, HULL[2], HULL[5]), tail = LandingGear.leftOutEnd(HELICOPTER, HULL, ends);
  double main = (ends[0] + ends[1]) / 2, all = main + LandingGear.END_SHARE * ((tail[2] + tail[5]) / 2 - main);
  assertTrue(all > skids[0] + .29 * 3.5, "still close to a third of the way from the rear skids to the front ones, at " + all);
 }
 @Test void theEndCountsWithTheBoxItIsHeldTo() {
  Vector3d half = new Vector3d(1, 1.5, 3), at = new Vector3d(0, .5, -5), size = new Vector3d(.2, .5, 2);
  var whole = LandingGear.withEnd(1000, half, at, size);
  assertEquals(new Vector3d(0, .01, -.1), new Vector3d(Math.round(whole.middle().x * 1e9) / 1e9, Math.round(whole.middle().y * 1e9) / 1e9, Math.round(whole.middle().z * 1e9) / 1e9));
  // Around x: 980 kg of box, 20 kg of end, and both of them off the place they turn around.
  double x = 980 / 3. * (2.25 + 9) + 20 / 3. * (.25 + 4) + 980 * (.01 * .01 + .1 * .1) + 20 * (.49 * .49 + 4.9 * 4.9);
  assertEquals(x, whole.inertia().x, 1e-6);
 }

 /** How far a braked helicopter on level ground has moved after 100 ticks, when its brakes count its
  * weight and its inertia as given. What really holds it up stands around where its weight really is. */
 private static double creep(LandingGear.Whole counted, LandingGear.Whole real) {
  double mass = 1800, dt = .05, height = 1.8, speed = 0, moved = 0, front = 2.4, rear = -1.1;
  double onFront = mass * 11 * (real.middle().z - rear) / (front - rear) / 2, onRear = mass * 11 / 2 - onFront;
  var q = new Quaterniond();
  double[][] skids = {{-1, front, onFront}, {1, front, onFront}, {-1, rear, onRear}, {1, rear, onRear}};
  var contacts = java.util.Arrays.stream(skids).map(s -> new FrictionContact(new Vector3d(s[0], -height, s[1]).sub(counted.middle()),
   new Vector3d(0, 0, 1), new Vector3d(1, 0, 0), s[2], 1, 1)).toArray(FrictionContact[]::new);
  for (int tick = 0; tick < 100; tick++) {
   Vector3d velocity = new Vector3d(0, 0, speed), turning = new Vector3d();
   velocity.add(MultiContactFrictionSolver.gravityAhead(new Vector3d(0, -11, 0), dt));
   for (var c : contacts) {
    Vector3d push = new Vector3d(0, c.normal() * dt, 0);
    velocity.add(new Vector3d(push).div(mass));
    turning.add(new Vector3d(c.point()).cross(push).div(counted.inertia()));
   }
   for (var force : MultiContactFrictionSolver.solveFriction(contacts, mass, counted.inertia(), q, q,
     velocity, turning, 4000, 0, 1, 1, dt, 4)) speed += force.longitudinal() * dt / mass;
   moved += speed * dt;
  }
  return moved;
 }

 @Test void aParkedHelicopterStaysWhereItIs() {
  Vector3d half = new Vector3d(1, 1.5, 3), at = new Vector3d(0, .5, -5);
  var real = LandingGear.withEnd(1800, half, at, new Vector3d(.2, .5, 2));
  var boxAlone = new LandingGear.Whole(new Vector3d(), new Vector3d(2.25 + 9, 1 + 9, 1 + 2.25).mul(1800 / 3.));
  assertTrue(Math.abs(creep(boxAlone, real)) > .1, "without the end in the sum it creeps, by " + creep(boxAlone, real));
  assertEquals(0, creep(real, real), .005);
 }
}
