package io.github.brooswitminecraft.div;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The figures of the first test are a pickup's, as a powered drive logged them. */
class HullReachTest {
 private static HullReach box(double x, double y, double z, double width, double height) {
  return new HullReach().add(x, y, z, width, height);
 }
 private static final HullReach PICKUP = new HullReach().add(0, 1.17, 0, 2.75, 1.78).add(0, 1.17, 3, 2.75, 1.78);
 private static final HullReach DOOR_SHUT = box(-1.1, 1.2, 1.5, .5, 1), DOOR_OPEN = box(-2.3, 1.2, 2, .5, 1);

 private static void assertReach(double minX, double maxX, HullReach hull) {
  assertEquals(minX, hull.bounds()[0].x, 1e-9);
  assertEquals(maxX, hull.bounds()[1].x, 1e-9);
 }

 @Test void anOpenDoorDoesNotMakeTheHullWiderOrMoveItsMiddle() {
  assertReach(-1.375, 1.375, new HullReach().add(PICKUP).add(PICKUP.lesser(DOOR_OPEN, DOOR_SHUT)));
 }

 @Test void thatHoldsForAPackThatDrewItsDoorOpen() {
  assertReach(-1.375, 1.375, new HullReach().add(PICKUP).add(PICKUP.lesser(DOOR_SHUT, DOOR_OPEN)));
 }

 @Test void aPartThatSticksOutInBothPlacesStillCounts() {
  var bumperIn = box(0, .8, 4.6, 1, .5);
  var bumperOut = box(0, .8, 5, 1, .5);
  var hull = new HullReach().add(PICKUP).add(PICKUP.lesser(bumperOut, bumperIn));
  assertEquals(5.1, hull.bounds()[1].z, 1e-9);
 }

 @Test void withoutAnyFixedPartThePlaceRightNowCounts() {
  assertSame(DOOR_OPEN, new HullReach().lesser(DOOR_OPEN, DOOR_SHUT));
 }

 @Test void aPartThatSticksOutEquallyFarEitherWayCountsWhereItIs() {
  var left = box(-1.5, 1, 1, .5, 1);
  var right = box(1.5, 1, 1, .5, 1);
  assertSame(left, PICKUP.lesser(left, right));
 }

 @Test void aVehicleWithNoBoxesHasNoReach() {
  assertTrue(new HullReach().isEmpty());
  assertEquals(new Vector3d(Double.POSITIVE_INFINITY), new HullReach().bounds()[0]);
 }
}
