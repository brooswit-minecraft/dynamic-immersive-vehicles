package io.github.brooswitminecraft.div;

import org.joml.Vector2d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Rolls a whole chassis over a stepped slope in side view and says which of its boxes would meet it:
 * the lower half's middle, its two end boxes, and the upper half, which keeps its full length. The
 * wheels stand on the ground at every place and no spring gives, so this is geometry, not a drive.
 */
class ChassisApproachSweepTest {
 /** Half-block slabs, one block deep each, up {@code steps} of them from z = 0, then flat. */
 private static DoubleUnaryOperator slabs(int steps) { return z -> z < 0 ? 0 : .5 * Math.min(steps, Math.floor(z) + 1); }
 /** The same going down again after a flat top. */
 private static DoubleUnaryOperator down(int steps) { return z -> slabs(steps).applyAsDouble(-z); }
 private static final DoubleUnaryOperator FLAT = z -> 0;

 /** Where the axle of a wheel sits around z: the same rule that holds a wheel up in the game. */
 private static double axleHeight(DoubleUnaryOperator ground, double z, double radius) {
  double under = ground.applyAsDouble(z);
  double anchor = under + 2;
  return anchor + radius - WheelRim.stand(radius, 2, 3, (i, farthest) -> anchor - ground.applyAsDouble(z + WheelRim.REACH[i] * radius)).distance();
 }

 /** One vehicle: hull ends, the height of its underside, of each half, its axles and its tires. */
 private record Car(double rear, double front, double clearance, double half, double rearAxle, double frontAxle, double radius) {
  ChassisEndTaper.Config taper() {
   return ChassisEndTaper.derive(rear, front, clearance, half, new double[]{frontAxle, frontAxle, rearAxle, rearAxle}, new double[4],
    new double[]{radius, radius, radius, radius});
  }
  /** Every box in side view, each as its outline of (z, y) with the ground under level wheels at y = 0. */
  Map<String, Vector2d[]> boxes(ChassisEndTaper.Config taper) {
   double length = (front - rear) / 2, middle = (front + rear) / 2, center = clearance + half / 2;
   var out = new LinkedHashMap<String, Vector2d[]>();
   out.put("upper", box(middle, clearance + 1.5 * half, length, half / 2));
   if (taper == null) { out.put("lower", box(middle, center, length, half / 2)); return out; }
   var plan = ChassisEndTaper.plan(new Vector3d(1, half / 2, length), 1000, taper);
   out.put("lower", box(middle, center, plan.centralHalfExtents().z, plan.centralHalfExtents().y));
   out.put("front", side(plan.front(), middle, center));
   out.put("rear", side(plan.rear(), middle, center));
   return out;
  }
 }
 private static Vector2d[] box(double z, double y, double halfLength, double halfHeight) {
  return new Vector2d[]{new Vector2d(z - halfLength, y - halfHeight), new Vector2d(z + halfLength, y - halfHeight),
   new Vector2d(z + halfLength, y + halfHeight), new Vector2d(z - halfLength, y + halfHeight)};
 }
 private static Vector2d[] side(ChassisEndTaper.Piece piece, double z, double y) {
  var h = piece.halfExtents();
  double[][] at = {{-h.y, -h.z}, {-h.y, h.z}, {h.y, h.z}, {h.y, -h.z}};
  var out = new Vector2d[4];
  for (int i = 0; i < 4; i++) { var p = piece.toTarget(new Vector3d(0, at[i][0], at[i][1])); out[i] = new Vector2d(p.z + z, p.y + y); }
  return out;
 }

 /** How far into the ground each box gets at its worst, over a whole run; 0 = never touches. */
 private static Map<String, Double> sweep(Car car, ChassisEndTaper.Config taper, DoubleUnaryOperator ground) {
  var worst = new LinkedHashMap<String, Double>();
  for (var place : places(car, taper, ground)) place.forEach((box, deep) -> worst.merge(box, deep, Math::max));
  return worst;
 }
 /** The same for every place along the run, 2 cm apart. */
 private static List<Map<String, Double>> places(Car car, ChassisEndTaper.Config taper, DoubleUnaryOperator ground) {
  var out = new ArrayList<Map<String, Double>>();
  var boxes = car.boxes(taper);
  double wheelbase = car.frontAxle - car.rearAxle;
  for (double at = -9; at <= 12; at += .02) {
   double yRear = axleHeight(ground, at, car.radius), run = wheelbase, yFront = 0;
   for (int i = 0; i < 12; i++) { // the front axle's place along the road depends on how far the car tips
    yFront = axleHeight(ground, at + run, car.radius);
    run = Math.sqrt(Math.max(.01, wheelbase * wheelbase - (yFront - yRear) * (yFront - yRear)));
   }
   double pitch = Math.atan2(yFront - yRear, run), c = Math.cos(pitch), s = Math.sin(pitch);
   var here = new LinkedHashMap<String, Double>();
   for (var box : boxes.entrySet()) {
    var shape = new Vector2d[4];
    for (int i = 0; i < 4; i++) {
     double z = box.getValue()[i].x - car.rearAxle, y = box.getValue()[i].y - car.radius;
     shape[i] = new Vector2d(at + z * c - y * s, yRear + z * s + y * c);
    }
    here.put(box.getKey(), depth(shape, ground));
   }
   out.add(here);
  }
  return out;
 }
 /** The most any part of the ground stands above a box's underside. */
 private static double depth(Vector2d[] shape, DoubleUnaryOperator ground) {
  double deepest = 0;
  for (int i = 0; i < 4; i++) {
   Vector2d a = shape[i], b = shape[(i + 1) % 4];
   if (b.x <= a.x) continue; // the underside runs forward; the top and the far end run back
   for (int k = 0; k <= 60; k++) deepest = Math.max(deepest, ground.applyAsDouble(a.x + (b.x - a.x) * k / 60) - (a.y + (b.y - a.y) * k / 60));
  }
  return deepest;
 }
 private static final Map<String, Car> CARS = new LinkedHashMap<>();
 static {
  CARS.put("low and long", new Car(-3, 3, .28, .8, -1.8, 1.8, .35)); // the official Mustang's size
  CARS.put("low, long nose", new Car(-2.4, 3.6, .28, .8, -1.8, 1.8, .35));
  CARS.put("low, long tail", new Car(-3.6, 2.4, .28, .8, -1.8, 1.8, .35));
  CARS.put("small and low", new Car(-1.9, 1.9, .16, .55, -1.2, 1.2, .3));
  CARS.put("tall", new Car(-3.5, 3, .9, 1.2, -2, 2.2, .6));
 }
 private static final List<DoubleUnaryOperator> SLOPES = List.of(slabs(1), slabs(2), slabs(6), down(1), down(2), down(6));

 @Test void theUpperHalfClearsEverySlopeOfSlabsUpAndDown() {
  CARS.forEach((name, car) -> { for (var slope : SLOPES)
   assertEquals(0, sweep(car, car.taper(), slope).get("upper"), name + ": the upper half met the slope"); });
 }
 @Test void whereverTheUpperHalfTouchesTheLowerHalfIsInTheGroundAlready() {
  // So a slanted upper half could never be the first thing a car needs.
  boolean reached = false;
  for (double over : new double[]{.6, 1.2, 1.8, 2.4, 3}) for (double half : new double[]{.4, .8, 1.2}) for (double clearance : new double[]{.1, .3, .6}) {
   var car = new Car(-1.6 - over, 1.6 + over, clearance, half, -1.6, 1.6, .35);
   for (var slope : SLOPES) for (var place : places(car, car.taper(), slope)) {
    double upper = place.get("upper");
    if (upper == 0) continue;
    reached = true;
    double others = place.entrySet().stream().filter(e -> !e.getKey().equals("upper")).mapToDouble(Map.Entry::getValue).max().orElse(0);
    assertTrue(others > upper, "overhang " + over + ", half " + half + ", clearance " + clearance + ": upper " + upper + ", the rest " + others);
   }
  }
  assertTrue(reached, "some of these hulls are long enough to reach the slope with the upper half");
 }
 @Test void aNoseFarPastItsAxleStillReachesTheSlopeWithBothHalves() {
  // The limit of a slanted lower half, written down: 2.4 blocks of low hull ahead of the front axle.
  var car = new Car(-2.4, 4.2, .28, .8, -1.8, 1.8, .35);
  var worst = sweep(car, car.taper(), slabs(6));
  assertTrue(worst.get("upper") > .3, "upper " + worst.get("upper"));
  assertTrue(worst.get("front") > worst.get("upper"), "front " + worst.get("front"));
 }
 @Test void theSlantedEndsAndRaisedMiddleTakeMostOfTheContactAway() {
  CARS.forEach((name, car) -> { for (var slope : List.of(slabs(6), down(6))) {
   double plain = sweep(car, null, slope).get("lower");
   if (plain == 0) continue;
   double shaped = sweep(car, car.taper(), slope).values().stream().mapToDouble(d -> d).max().orElse(0);
   assertTrue(shaped < plain * .7, name + ": " + plain + " with a plain box, " + shaped + " shaped");
  }});
 }
 @Test void aTallVehicleNeedsNothingAndTouchesNothing() {
  var car = CARS.get("tall");
  for (var slope : SLOPES) for (double deep : sweep(car, null, slope).values()) assertEquals(0, deep);
  assertNull(car.taper());
 }
 @Test void aFullBlocksEdgeMeetsTheUprightFrontAndNotTheSlopeUnderIt() {
  CARS.forEach((name, car) -> {
   if (car.taper() == null) return;
   var nose = car.boxes(car.taper()).get("front");
   assertTrue(nose[1].y <= 1 - ChassisEndTaper.DERIVED_SPRING_GIVE + 1e-9, name + ": the slope ends at " + nose[1].y);
  });
 }
 @Test void onFlatGroundTheWheelsCarryTheCar() {
  CARS.forEach((name, car) -> sweep(car, car.taper(), FLAT).forEach((box, deep) -> assertEquals(0, deep, name + " " + box)));
 }
 @Test void bothHalvesStillMeetAWallAtTheHullsOwnEnds() {
  CARS.forEach((name, car) -> {
   if (car.taper() == null) return; // a plain box
   var boxes = car.boxes(car.taper());
   double upper = Double.NEGATIVE_INFINITY, lower = Double.NEGATIVE_INFINITY, tail = Double.POSITIVE_INFINITY;
   for (var p : boxes.get("upper")) upper = Math.max(upper, p.x);
   for (var box : List.of("lower", "front", "rear")) for (var p : boxes.get(box)) { lower = Math.max(lower, p.x); tail = Math.min(tail, p.x); }
   assertEquals(car.front, upper, 1e-9, name);
   assertEquals(car.front, lower, 1e-6, name);
   assertEquals(car.rear, tail, 1e-6, name);
  });
 }
}
