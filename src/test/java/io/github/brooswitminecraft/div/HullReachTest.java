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

 /** A car trailer with solid boxes on its drawbar only, as its pack draws it. */
 private static HullReach drawbar() { return box(0, 0, 2.8125, 1, .25).add(0, .25, 5.0625, .25, .25); }

 @Test void aTrailerWithBoxesOnItsDrawbarOnlyAlsoLiesOverItsAxles() {
  var hull = drawbar().overAxles(new double[]{-.4375, -.4375, .4375, .4375}, new double[]{.35, .35, .35, .35});
  assertEquals(-.7875, hull.bounds()[0].z, 1e-9);
  assertEquals(5.1875, hull.bounds()[1].z, 1e-9);
  assertEquals(.5, hull.bounds()[1].x, 1e-9);
  assertEquals(-.125, hull.bounds()[0].y, 1e-9);
 }

 @Test void axlesAheadOfTheHullCountToo() {
  var hull = box(0, 1, -4, 1, 1).overAxles(new double[]{0, 1}, new double[]{.5, .5});
  assertEquals(-4.5, hull.bounds()[0].z, 1e-9);
  assertEquals(1.5, hull.bounds()[1].z, 1e-9);
 }

 @Test void aTrailerWhoseHullCoversAnAxleKeepsItsHull() {
  var hull = box(0, 1, 2, 4, 1).overAxles(new double[]{-1, .5}, new double[]{.5, .5});
  assertEquals(0, hull.bounds()[0].z, 1e-9);
  assertEquals(4, hull.bounds()[1].z, 1e-9);
 }

 @Test void withoutWheelsOrBoxesNothingChanges() {
  assertEquals(2.3125, drawbar().overAxles(new double[0], new double[0]).bounds()[0].z, 1e-9);
  assertTrue(new HullReach().overAxles(new double[]{0}, new double[]{.5}).isEmpty());
 }

 private static HullReach.Box part(boolean solid, double z, double width, double bottom, double top) {
  return new HullReach.Box(box(0, (bottom+top)/2, z, width, top-bottom), solid);
 }
 private static HullReach.Box[] boxes(HullReach.Box... boxes) { return boxes; }
 private static org.joml.Vector3d[] legsUp(HullReach.Box[] boxes, double frontOfWheels) {
  var hull = new HullReach();
  for (var box : boxes) hull.add(box.reach());
  return hull.legsUp(java.util.List.of(boxes), frontOfWheels).bounds();
 }

 @Test void aTowedTankersLegDoesNotSetHowLowItHangs() {
  var tanker = boxes(part(false, -3.1, .6, .14, 2.96), part(false, 4.2, .4, -.47, -.22));
  var hull = legsUp(tanker, .8);
  assertEquals(.14, hull[0].y, 1e-9);
  assertEquals(2.96, hull[1].y, 1e-9);
  assertEquals(-3.4, hull[0].z, 1e-9);
  assertEquals(4.4, hull[1].z, 1e-9);
 }

 @Test void aLowDeckThatIsSolidAgainstTheGroundStaysLow() {
  var lowboy = boxes(part(true, 7.6, 12, -.13, .94), part(false, 8.6, 1, -.5, .5), part(false, -1.4, 6, 0, .31));
  assertEquals(-.13, legsUp(lowboy, .5)[0].y, 1e-9);
 }

 @Test void whatHangsLowBetweenTheWheelsStaysLow() {
  var camper = boxes(part(true, .4, 4.8, .69, 2.31), part(false, .4, 3.4, -.13, .31));
  assertEquals(-.13, legsUp(camper, .1)[0].y, 1e-9);
 }

 @Test void aThinDeckKeepsHalfTheHullsHeight() {
  var flatbed = boxes(part(true, 2.2, 12, .81, .94), part(false, 3.1, .3, .34, .59));
  assertEquals(.64, legsUp(flatbed, .5)[0].y, 1e-9);
 }

 @Test void aTrailerThatIsAllDrawbarKeepsItsHull() {
  assertEquals(-.13, legsUp(boxes(part(false, 3, 1, -.13, .13)), .8)[0].y, 1e-9);
  assertTrue(new HullReach().legsUp(java.util.List.of(), .8).isEmpty());
 }
}
