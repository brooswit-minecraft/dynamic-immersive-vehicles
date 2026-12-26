package io.github.brooswitminecraft.div;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;
import static org.junit.jupiter.api.Assertions.*;
/** A vehicle that stands on more than one slope at once: each wheel on its own. */
class WheelRoadTest {
 private static final double DT = .05, GRAVITY = 11;
 private static final Vector3d UP = new Vector3d(0, 1, 0), AHEAD = new Vector3d(0, 0, 1);

 // --- The ground, as a height for every place along the road.

 /** Level up to 0, then {@code rise} per block for {@code length} blocks, then level again. */
 private static DoubleUnaryOperator ramp(double rise, double length) { return z -> rise * Math.max(0, Math.min(length, z)); }
 /** The same in steps as high as {@code rise} says for blocks of one length. */
 private static DoubleUnaryOperator steps(double rise, int length) { return z -> rise * Math.max(0, Math.min(length, Math.floor(z) + 1)); }
 /** What the game reads around a wheel, by the same limits. */
 private static double slopeAt(DoubleUnaryOperator ground, double z, double heading) {
  double here = ground.applyAsDouble(z);
  double ahead = ground.applyAsDouble(z + heading * WheelRoad.REACH), behind = ground.applyAsDouble(z - heading * WheelRoad.REACH);
  return WheelRoad.slope(Math.abs(ahead - here) <= WheelRoad.STEP ? ahead : Double.NaN, Math.abs(behind - here) <= WheelRoad.STEP ? behind : Double.NaN);
 }

 // --- What each wheel measures.

 @Test void aStaircaseReadsAsTheSlopeItIsWhereverTheWheelStands() {
  for (double rise : new double[]{.1, .25, .5}) for (double z = 2.01; z < 7; z += .07) {
   assertEquals(rise, slopeAt(steps(rise, 10), z, 1), 1e-9);
   assertEquals(rise, slopeAt(ramp(rise, 10), z, 1), 1e-9);
   assertEquals(-rise, slopeAt(ramp(rise, 10), z, -1), 1e-9, "the other way round it falls");
  }
 }
 @Test void aWallADropAndAStepNoWheelClimbsAreNotRoad() {
  assertTrue(Double.isNaN(slopeAt(steps(1, 1), -.3, 1)), "a wall ahead of a parked car");
  assertTrue(Double.isNaN(slopeAt(z -> z > 0 ? -3 : 0, -.3, 1)), "a ledge");
  // Those fall back to what all the contacts say together.
  assertArrayEquals(new double[]{0, 0}, new WheelRoad().follow(2, new int[]{0, 1}, new double[]{Double.NaN, 0}, 0), 0);
  assertArrayEquals(new double[]{.3, .1}, new WheelRoad().follow(2, new int[]{0, 1}, new double[]{Double.NaN, .1}, .3), 0);
 }
 @Test void aStepThatComesIntoReachComesInOverAFewTicks() {
  var road = new WheelRoad();
  assertEquals(0, road.follow(3, new int[]{0, 2}, new double[]{0, .5}, 0)[0], 0);
  double last = 0;
  for (int tick = 0; tick < 12; tick++) {
   double now = road.follow(3, new int[]{0, 2}, new double[]{.5, .5}, 0)[0];
   assertTrue(now > last && now - last <= .5 * WheelRoad.FOLLOW + 1e-12);
   last = now;
  }
  assertEquals(.5, last, .005);
  // A wheel that comes back down lands on whatever is there now.
  road.follow(3, new int[]{2}, new double[]{.5}, 0);
  assertEquals(-.2, road.follow(3, new int[]{0, 2}, new double[]{-.2, .5}, 0)[0], 0);
  road.forget();
  assertEquals(.1, road.follow(3, new int[]{2}, new double[]{.1}, 0)[0], 0);
 }

 // --- Which way each wheel is pushed.

 /** The case of the review of #85: the front wheels are on a 1-in-2 rise, the rear ones still on the flat. */
 @Test void wheelsOnTheFlatAreNotPushedBackWhileTheFrontClimbs() {
  for (double nose : new double[]{0, 6, 13, 20}) {
   Vector3d up = new Quaterniond().rotateX(-Math.toRadians(nose)).transform(new Vector3d(UP)), forward = new Vector3d(0, -up.z, up.y);
   assertEquals(0, WheelRoad.push(up, forward, 0).z, 1e-12, "level ground pushes straight up");
   assertEquals(1, WheelRoad.push(up, forward, 0).y, 1e-12);
   assertEquals(-Math.sin(Math.atan(.5)), WheelRoad.push(up, forward, .5).z, 1e-12, "and the rise pushes straight out of itself");
   var rolls = WheelRoad.rolls(forward, WheelRoad.push(up, forward, .5));
   assertEquals(.5, rolls.y / rolls.z, 1e-9, "its wheels pull along the rise");
   assertEquals(0, WheelRoad.rolls(forward, UP).y, 1e-12, "and the others along the flat");
  }
 }
 @Test void whatPullsBackIsWhatStandsOnTheRise() {
  double rise = Math.sin(Math.atan(.5));
  for (double front : new double[]{.2, .5, .7}) {
   double[] slopes = {.5, .5, 0, 0}, loads = {front / 2, front / 2, (1 - front) / 2, (1 - front) / 2};
   assertEquals(front * rise, WheelRoad.grade(slopes, loads), 1e-12);
  }
  assertEquals(rise, WheelRoad.grade(new double[]{.5, .5}, new double[]{3, 9}), 1e-12, "all of it on one slope");
  assertEquals(0, WheelRoad.grade(new double[]{.5, -.5}, new double[]{4, 4}), 1e-12, "astride a crest nothing pulls");
  assertEquals(0, WheelRoad.grade(new double[0], new double[0]));
 }
 /** Along a road that climbs, everything that pulls back adds up to the height: not a bit is lost
  * where a ramp starts or ends, and none is made up. */
 @Test void theWholeWayUpCostsExactlyTheHeight() {
  for (double front : new double[]{.25, .5, .75}) for (double heading : new double[]{1, -1})
   for (var ground : List.of(ramp(.5, 4), ramp(.1, 10), steps(.5, 4), steps(.25, 6))) {
    double step = .001, cost = 0, base = 3.2;
    for (double z = -8 + step / 2; z < 20; z += step)
     cost += (front * slopeAt(ground, z + base, 1) + (1 - front) * slopeAt(ground, z, 1)) * step;
    assertEquals(ground.applyAsDouble(20), cost, .003, "front carries " + front);
   }
 }
 @Test void aLeanSidewaysAndASideSlopeStayInThePush() {
  // A side slope of 15 degrees, with a car on it that stands level along itself, and a leaning bike.
  for (double lean : new double[]{-35, -15, 15, 35}) for (double yaw : new double[]{0, .7, -2}) {
   var q = new Quaterniond().rotateY(yaw).rotateZ(Math.toRadians(lean));
   Vector3d up = q.transform(new Vector3d(UP)), forward = q.transform(new Vector3d(AHEAD));
   assertEquals(0, up.distance(WheelRoad.push(up, forward, 0)), 1e-12);
   assertEquals(0, forward.distance(WheelRoad.rolls(forward, up)), 1e-12);
   // Climbing at the same time adds only what is along the way.
   var push = WheelRoad.push(up, forward, .3);
   assertEquals(1, push.length(), 1e-12);
   assertEquals(0, push.dot(new Vector3d(forward.x, .3, forward.z)), 1e-12, "nothing along its own road");
  }
 }
 @Test void aGroundFarOffTheBodyPushesNoFurtherThanThat() {
  double most = Math.sin(WheelRoad.MOST);
  assertEquals(-most, WheelRoad.push(UP, AHEAD, 1).z, 1e-12);
  assertEquals(most, WheelRoad.push(UP, AHEAD, -5).z, 1e-12);
  assertEquals(0, new Vector3d(UP).distance(WheelRoad.push(UP, AHEAD, Double.NaN)), 0);
  assertEquals(0, new Vector3d(UP).distance(WheelRoad.push(UP, new Vector3d(0, 1, 0), 1)), 0, "standing on its nose it has no way along");
 }
 @Test void onOneSlopeEveryWheelIsPushedAsBefore() {
  var contacts = new ArrayList<Vector3d>();
  for (double[] w : new double[][]{{.8, 1.5}, {-.8, 1.5}, {.8, -1.5}, {-.8, -1.5}}) contacts.add(new Vector3d(w[0], .25 * w[1], w[1]));
  var road = new HillForce.Tracker();
  Vector3d up = new Vector3d(0, 1, -.25).normalize(), forward = new Vector3d(0, .25, 1).normalize();
  for (int tick = 0; tick < 100; tick++) road.update(contacts, forward);
  assertTrue(road.drivesOnIt(up, forward));
  assertEquals(0, up.distance(WheelRoad.push(up, forward, .25)), 1e-12);
  assertEquals(0, forward.distance(WheelRoad.rolls(forward, up)), 1e-12);
  double whole = road.grade(forward);
  road.loaded(WheelRoad.grade(new double[]{.25, .25, .25, .25}, new double[]{1, 2, 3, 4}), forward);
  assertEquals(whole, road.grade(forward), 1e-9);
 }
 @Test void theDriveKnowsOfTheRiseAsSoonAsTheFrontWheelsAreOnIt() {
  var road = new HillForce.Tracker();
  for (int tick = 0; tick < 100; tick++) road.update(List.of(new Vector3d(0, 0, 1.6), new Vector3d(0, 0, -1.6)), AHEAD);
  assertEquals(0, road.grade(AHEAD), 0, "the plane through the contacts is still level");
  road.loaded(.22, AHEAD);
  assertEquals(.22, road.grade(AHEAD), 1e-12);
  assertEquals(-.22, road.grade(new Vector3d(0, 0, -1)), 1e-12, "backing off it, it helps");
  assertEquals(0, road.grade(new Vector3d(1, 0, 0)), 1e-12, "and across it there is none");
  road.update(List.of(), AHEAD);
  assertEquals(0, road.grade(AHEAD), 1e-12, "with no wheel down only the plane is remembered");
 }

 // --- A whole vehicle on it, with the code the game runs for the slopes, the pushes, the drive and the tires.

 /** Springs, tires and gravity in the game's ticks, seen from the side: it can move, rise and pitch. */
 private static final class Car {
  static final double RADIUS = .4, TRAVEL = .4;
  final DoubleUnaryOperator ground;
  final double mass, frontZ, rearZ, tall, limit;
  final HillForce.Tracker hill = new HillForce.Tracker();
  final WheelRoad road = new WheelRoad();
  final Vector3d inertia;
  /** The plane through all contacts for every wheel, as it was. */
  boolean onePlane;
  /** Drives by what each wheel carries, as far as the grip needs it (ClimbGrip does that, in a change of its own). */
  boolean byLoad = true;
  /** The tipping limit as the game has it, not half of what would tip it; and that one astride a foot. */
  boolean real, lowered = true;
  double stiff = 1;
  /** Its axles share what its springs alone don't hold level ({@link AxleLevel}). */
  boolean leveled = true;
  double y, z, nose, vy, vz, turn, gap;
  double[] normals = new double[4], tires = new double[4];

  Car(DoubleUnaryOperator ground, double mass, double front, double base, double z) {
   this.ground = ground; this.mass = mass; this.z = z;
   frontZ = base * (1 - front); rearZ = -base * front;
   tall = mass < 400 ? .84 : mass < 1000 ? .55 : .9;
   // Half of what would tip it, like TipSafeForce.
   limit = .5 * mass * GRAVITY * Math.min(frontZ, -rearZ) / tall;
   inertia = new Vector3d(mass * (base * base * 1.6 + 1) / 12, mass * (base * base * 1.6 + 3) / 12, mass * 4 / 12);
   double low = ground.applyAsDouble(z + rearZ), high = ground.applyAsDouble(z + frontZ);
   nose = Math.atan((high - low) / base);
   y = low + (high - low) * front + tall;
  }
  Vector3d turned(double along, double above) {
   return new Vector3d(0, above * Math.cos(nose) + along * Math.sin(nose), along * Math.cos(nose) - above * Math.sin(nose));
  }
  /** One tick at {@code throttle} (below zero in reverse) or on the brakes. */
  void tick(double throttle, double brakes, int iterations) {
   Vector3d up = turned(0, 1), forward = turned(1, 0);
   var q = new Quaterniond().rotateX(-nose);
   var inverse = new Quaterniond(q).invert();
   double weight = mass * GRAVITY, sign = Math.signum(throttle);
   double pull = weight * hill.grade(forward) * sign;
   double[] ends = {frontZ, frontZ, rearZ, rearZ}, below = {-tall, -tall, -tall, -tall};
   double tips = real ? TipSafeForce.limit(mass, GRAVITY, ends, below) : limit;
   double tipsAstride = real && lowered && hill.measures() ? TipSafeForce.astride(tips, mass, GRAVITY, ends, below, sign, road.astride(ends, hill.slope(forward), sign), pull) : tips;
   double drive = sign * HillForce.atThrottle(Math.min(tipsAstride, HillForce.drive(8000, weight, pull)), Math.abs(throttle), pull, weight);
   double brake = Math.min(tips, HillForce.brake(12000, weight * hill.grade(forward)));
   var on = new ArrayList<Integer>();
   var points = new ArrayList<Vector3d>();
   java.util.Arrays.fill(normals, 0); java.util.Arrays.fill(tires, 0);
   double[] down = new double[4], rate = new double[4], shares = new double[4];
   for (int i = 0; i < 4; i++) {
    double along = i < 2 ? frontZ : rearZ, share = i < 2 ? -rearZ / (frontZ - rearZ) / 2 : frontZ / (frontZ - rearZ) / 2;
    Vector3d start = turned(along, RADIUS + TRAVEL / 2 - tall);
    double reach = RADIUS + TRAVEL / 2 + TRAVEL / 2 / stiff, hit = Double.NaN;
    for (double s = 0; s <= reach; s += .002) {
     double at = y + start.y - s * up.y;
     if (at <= ground.applyAsDouble(z + start.z - s * up.z)) { hit = s; break; }
    }
    shares[i] = share; rate[i] = mass * share * GRAVITY / (TRAVEL / 2) * stiff;
    if (Double.isNaN(hit)) continue;
    down[i] = reach - hit;
    double spring = mass * share * GRAVITY / (TRAVEL / 2) * stiff, damper = 2 * Math.sqrt(spring * mass * share) * .7;
    double speed = (vy + turn * start.z) * up.y + (vz - turn * start.y) * up.z;
    normals[i] = Math.min(weight, Math.max(0, (reach - hit) * spring - speed * damper));
    if (normals[i] <= 0) continue;
    on.add(i);
    points.add(new Vector3d(i % 2 == 0 ? .8 : -.8, start.y - hit * up.y, start.z - hit * up.z));
   }
   if (leveled) {
    double[] x = {.8, -.8, .8, -.8}, along = {frontZ, frontZ, rearZ, rearZ}, high = new double[4], multiplier = new double[4];
    java.util.Arrays.fill(high, tall); java.util.Arrays.fill(multiplier, stiff);
    int[] wheel = on.stream().mapToInt(i -> i).toArray();
    double[] shared = AxleLevel.level(along, wheel, on.stream().mapToDouble(i -> down[i]).toArray(), on.stream().mapToDouble(i -> normals[i]).toArray(), rate,
     AxleLevel.stiffness(x, along, shares, multiplier, high, TRAVEL));
    for (int i = 0; i < wheel.length; i++) normals[wheel[i]] = shared[i];
   }
   hill.update(points, forward);
   int n = on.size();
   var push = new Vector3d[n];
   double[] loads = new double[n];
   for (int i = 0; i < n; i++) loads[i] = normals[on.get(i)];
   if (!hill.drivesOnIt(up, forward)) { road.forget(); java.util.Arrays.fill(push, up); }
   else {
    double[] slopes = new double[n];
    for (int i = 0; i < n; i++) slopes[i] = slopeAt(ground, z + points.get(i).z, 1);
    slopes = road.follow(4, on.stream().mapToInt(i -> i).toArray(), slopes, hill.slope(forward));
    for (int i = 0; i < n; i++) push[i] = WheelRoad.push(up, forward, onePlane ? hill.slope(forward) : slopes[i]);
    if (!onePlane) hill.loaded(WheelRoad.grade(slopes, loads), forward);
   }
   // A turn that lifts the nose is a turn the other way about x.
   Vector3d velocity = new Vector3d(0, vy, vz).add(MultiContactFrictionSolver.gravityAhead(new Vector3d(0, -GRAVITY, 0), DT)), angular = new Vector3d(-turn, 0, 0);
   var wheels = new ArrayList<HitchLoad.Wheel>();
   var contacts = new MultiContactFrictionSolver.FrictionContact[n];
   double all = java.util.Arrays.stream(loads).sum();
   for (int i = 0; i < n; i++) {
    wheels.add(new HitchLoad.Wheel(points.get(i), loads[i], push[i]));
    var rolls = WheelRoad.rolls(forward, push[i]);
    contacts[i] = new MultiContactFrictionSolver.FrictionContact(points.get(i), rolls, new Vector3d(push[i]).cross(rolls), loads[i], 1, 1, 1, brakes, byLoad ? 4 * loads[i] / all : 1, 1);
   }
   new HitchLoad().support(velocity, angular, wheels, List.of(), WheelRoad.together(push, loads, up), weight, DT, mass, inertia, q, inverse);
   var results = MultiContactFrictionSolver.solveFriction(contacts, mass, inertia, q, inverse, velocity, angular, brake / 4, drive / 4, 1, 1, DT, iterations);
   for (int i = 0; i < n; i++) {
    tires[on.get(i)] = results[i].longitudinal();
    var force = new Vector3d(push[i]).mul(loads[i]).fma(results[i].longitudinal(), contacts[i].forward());
    vy += force.y / mass * DT; vz += force.z / mass * DT;
    turn += (points.get(i).z * force.y - points.get(i).y * force.z) / inertia.x * DT;
   }
   // Gravity in the two steps that Sable makes of a tick.
   for (int step = 0; step < 2; step++) {
    vy -= GRAVITY * DT / 2; y += vy * DT / 2; z += vz * DT / 2; nose += turn * DT / 2;
   }
  }
  Car run(int ticks, double throttle, double brakes) {
   for (int i = 0; i < ticks; i++) tick(throttle, brakes, MultiContactFrictionSolver.FRICTION_SOLVER_ITERATIONS);
   return this;
  }
 }
 /** Masses and what the front wheels carry of them: a quad, a car, a loaded pickup, a truck, a heavier one. */
 private static final double[][] VEHICLES = {{450, .45, 1.3}, {1440, .55, 2.8}, {2130, .3, 3.2}, {8210, .6, 3.6}, {16000, .35, 4.2}};

 /** Standing with the front wheels on the rise and the rear ones on the flat, .8 throttle, on 1 in 2, 1 in 5 and 1 in 10. */
 @Test void everyVehicleRestartsAtTheFootOfARampOnPartThrottle() {
  for (double rise : new double[]{.5, .2, .1}) for (double[] is : VEHICLES) {
   String what = is[0] + " kg on " + rise;
   // The front contact a third of a block up the rise.
   var car = new Car(ramp(rise, 12), is[0], is[1], is[2], .33 - is[2] * (1 - is[1])).run(60, 0, 1);
   double from = car.z;
   assertEquals(0, car.vz, .03, what + " stands on its brakes");
   double back = 0, slowest = Double.POSITIVE_INFINITY;
   for (int tick = 0; tick < 300 && car.z < from + 6; tick++) {
    car.run(1, .8, 0);
    back = Math.min(back, car.z - from);
    if (tick > 40) slowest = Math.min(slowest, car.vz);
   }
   assertTrue(car.z >= from + 6, what + " got to " + (car.z - from));
   assertTrue(back > -.12 && slowest > .2, what + " rolled back " + back + ", slowest " + slowest);
  }
 }
 /** The speed left after rolling freely, at 8 m/s, from one level to another, over the speed that the height leaves. */
 private static double rolls(double[] is, double rise, double length, boolean onePlane) {
  var up = ramp(Math.abs(rise), length);
  var car = new Car(rise > 0 ? up : z -> up.applyAsDouble(length - z), is[0], is[1], is[2], -4 - is[2]).run(40, 0, 1);
  car.onePlane = onePlane; car.vz = 8;
  for (int tick = 0; tick < 200 && car.z < length + is[2] + 2; tick++) car.run(1, 0, 0);
  return car.vz / Math.sqrt(64 - 2 * GRAVITY * rise * length);
 }
 @Test void aRampGivesNoSpeedThatTheHeightDoesNot() {
  for (double rise : new double[]{-.5, -.2, -.1, .1, .2, .5}) for (double length : new double[]{2, 5}) for (double[] is : VEHICLES) {
   double left = rolls(is, rise, length, false);
   assertTrue(left < 1.005, is[0] + " kg over " + rise + " for " + length + " blocks: " + left);
  }
  // One slope for all wheels trails behind what is under them, and a truck came up faster than the height allows.
  assertTrue(rolls(VEHICLES[3], .5, 5, true) > 1.1);
 }
 @Test void backingUpARampWorksAsWell() {
  // The mirror image: the rear wheels are on the rise, and it drives in reverse.
  for (double rise : new double[]{.5, .2, .1}) for (double[] is : VEHICLES) {
   var ground = ramp(rise, 12);
   var car = new Car(z -> ground.applyAsDouble(-z), is[0], is[1], is[2], -.33 + is[2] * is[1]).run(60, 0, 1);
   double from = car.z;
   for (int tick = 0; tick < 300 && car.z > from - 6; tick++) car.run(1, -.8, 0);
   assertTrue(car.z <= from - 6, is[0] + " kg on " + rise + " got to " + (car.z - from));
  }
 }
 @Test void brakesHoldItAstrideTheFootAndTheCrest() {
  for (double rise : new double[]{.5, .2, .1}) for (double[] is : VEHICLES)
   for (double front = 0; front < is[2] + .5; front += .31) for (double end : new double[]{0, 12}) {
    var car = new Car(ramp(rise, 12), is[0], is[1], is[2], end + front - is[2] * (1 - is[1])).run(80, 0, 1);
    double from = car.z;
    car.run(200, 0, 1);
    assertEquals(from, car.z, .02, is[0] + " kg on " + rise + ", front " + front + " past " + end);
   }
 }
 @Test void overTheCrestItKeepsItsSpeedAndItsWheelsDown() {
  for (double rise : new double[]{.25, .5}) for (double[] is : VEHICLES) {
   var car = new Car(ramp(rise, 6), is[0], is[1], is[2], 1 + is[2]).run(1, 0, 0);
   car.vz = 2; car.vy = 2 * rise;
   double most = 0;
   for (int tick = 0; tick < 400 && car.z < 14; tick++) {
    double before = car.vz;
    car.run(1, .8, 0);
    most = Math.max(most, Math.abs(car.vz - before));
   }
   String what = is[0] + " kg over " + rise;
   assertTrue(car.z >= 14, what + " got to " + car.z);
   assertTrue(most < .6, what + " jumps by " + most + " m/s in a tick");
   assertEquals(0, car.nose, .1, what);
  }
 }
 /** Four rounds, as the game makes them, get where many rounds get, also with the axles in different planes. */
 @Test void theTireSolveConvergesWithAxlesOnDifferentSlopes() {
  for (double[] is : VEHICLES) for (double brakes : new double[]{0, 1}) {
   var at = new ArrayList<Double>();
   for (int rounds : new int[]{MultiContactFrictionSolver.FRICTION_SOLVER_ITERATIONS, 200}) {
    var car = new Car(ramp(.5, 12), is[0], is[1], is[2], .33 - is[2] * (1 - is[1]));
    for (int tick = 0; tick < 100; tick++) car.tick(.8 * (1 - brakes), brakes, rounds);
    at.add(car.z);
   }
   assertEquals(at.get(1), at.get(0), .1, is[0] + " kg");
  }
 }

 /** The official quad's own figures, as the game showed them: light, short and tall. */
 private static final double[] QUAD = {350, .48, 1.31};
 /** The steepest it stood while it drove nine blocks from the foot of a ramp, in degrees; 90 when it didn't get there. */
 /** The steepest its nose stood, in degrees, and 90 when it didn't get 9 blocks up in 15 seconds. */
 private static double rears(double rise, double throttle, double stiff, boolean lowered, boolean leveled) {
  var ground = ramp(rise, 12);
  double way = Math.signum(throttle);
  var car = new Car(z -> ground.applyAsDouble(z * way), QUAD[0], QUAD[1], QUAD[2], way > 0 ? .8 - QUAD[2] * (1 - QUAD[1]) : -.8 + QUAD[2] * QUAD[1]);
  car.real = true; car.lowered = lowered; car.leveled = leveled; car.stiff = stiff;
  car.run(60, 0, 1);
  double from = car.z, most = 0;
  for (int tick = 0; tick < 300 && (car.z - from) * way < 9; tick++) {
   car.run(1, throttle, 0);
   most = Math.max(most, Math.abs(Math.toDegrees(car.nose)));
  }
  return (car.z - from) * way >= 9 ? most : 90;
 }
 /** With springs as soft as the game's (1) and stiffer ones. */
 @Test void aShortTallQuadStartsAstrideTheFootWithoutRearingUp() {
  for (double stiff : new double[]{1, 1.5, 2, 3}) {
   for (double rise : new double[]{.5, .2, .1}) for (double throttle : new double[]{.5, .8, 1, -.5, -.8, -1}) {
    double most = rears(rise, throttle, stiff, true, true);
    assertTrue(most < 40, rise + " at " + throttle + " and " + stiff + ": " + most);
   }
   assertTrue(rears(.5, 1, stiff, false, true) > 70, "the limit for level ground lets it rear up at " + stiff);
  }
  for (double throttle : new double[]{.5, .8, 1}) assertEquals(90, rears(.5, throttle, 1, true, false), "its springs alone let it lean back too far at " + throttle);
 }
 @Test void ordinaryVehiclesKeepTheirPushAtTheFoot() {
  for (double[] is : VEHICLES) if (is[0] > 1000) for (double rise : new double[]{.5, .2, .1}) {
   var at = new ArrayList<Double>();
   for (boolean lowered : new boolean[]{false, true}) {
    var car = new Car(ramp(rise, 12), is[0], is[1], is[2], .33 - is[2] * (1 - is[1]));
    car.real = true; car.lowered = lowered;
    at.add(car.run(60, 0, 1).run(60, 1, 0).z);
   }
   assertEquals(at.get(0), at.get(1), 0, is[0] + " kg on " + rise);
  }
 }
 private static double astride(double front, double rear, double whole, double way) {
  var road = new WheelRoad();
  road.follow(5, new int[]{0, 1, 2, 3}, new double[]{front, front, rear, rear}, whole);
  // The fifth wheel hangs in the air.
  return road.astride(new double[]{1, 1, -1, -1, -1}, whole, way);
 }
 @Test void onlyAFootOfARampTiltsItBackOverTheWheelsThatPush() {
  assertEquals(Math.atan(.4), astride(.5, 0, .4, 1), 1e-9);
  assertEquals(Math.atan(.4) - Math.atan(.1), astride(.5, .1, .4, 1), 1e-9);
  // Backing up a ramp that starts behind it, the front wheels are the hindmost.
  assertEquals(Math.atan(.4), astride(0, -.5, -.4, -1), 1e-9);
  // Backing down off that foot, the front wheels still push along a steeper road than it stands on.
  assertEquals(Math.atan(.5) - Math.atan(.4), astride(.5, 0, .4, -1), 1e-9);
  // Nothing on the flat, on an even slope either way, or over a crest.
  for (double way : new double[]{1, -1}) {
   assertEquals(0, astride(0, 0, 0, way));
   for (double even : new double[]{-.5, -.1, .1, .5}) assertEquals(0, astride(even, even, even, way), 1e-12);
   assertEquals(0, astride(0, .5, .2, way));
  }
  assertEquals(0, new WheelRoad().astride(new double[]{1, -1}, .4, 1));
 }
}
