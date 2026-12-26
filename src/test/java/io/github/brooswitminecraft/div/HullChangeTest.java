package io.github.brooswitminecraft.div;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

class HullChangeTest {
 private static final Vector3d CENTER = new Vector3d(0, .9, .1), HALF = new Vector3d(.85, .4411, 1.4125);

 private static boolean changed(double centerY, double halfY) {
  return HullChange.needsNewBody(CENTER, HALF, new Vector3d(CENTER.x, centerY, CENTER.z), new Vector3d(HALF.x, halfY, HALF.z));
 }

 @Test void aHullThatStaysTheSameKeepsItsBody() {
  assertFalse(changed(CENTER.y, HALF.y));
 }

 // The heights a quad's hull took within one recorded drive, as its suspension worked.
 @Test void aBoxThatMovesWithTheSuspensionKeepsItsBody() {
  for (double halfY : new double[]{.44109, .44229, .44108, .44260, .44371, .44248})
   assertFalse(changed(CENTER.y + halfY - HALF.y, halfY), "half height " + halfY);
 }

 // A pack's deep box for a missing wheel, bottom at -.47, gives way to a floor at -.1875.
 @Test void aWheelPutOnOrTakenOffGetsANewBody() {
  double top = 1.3;
  Vector3d without = new Vector3d(0, (top - .47) / 2, 0), with = new Vector3d(0, (top - .1875) / 2, 0);
  Vector3d halfWithout = new Vector3d(1, (top + .47) / 2, 2), halfWith = new Vector3d(1, (top + .1875) / 2, 2);
  assertTrue(HullChange.needsNewBody(without, halfWithout, with, halfWith));
  assertTrue(HullChange.needsNewBody(with, halfWith, without, halfWithout));
 }

 @Test void aHullThatOnlyShiftsGetsANewBodyToo() {
  assertTrue(changed(CENTER.y + .03, HALF.y));
 }

 // OVS's Bell 206 lying on its belly, bottom at -1.122, gets its skids: the box now ends at -1.549.
 @Test void aHelicopterThatGetsItsSkidsStartsOnTheGroundNotInIt() {
  assertEquals(.427, HullChange.lookUp(-1.122, -1.549, 1), 1e-9);
  assertEquals(.427 + HullChange.CLEARANCE, HullChange.lift(.427, 5), 1e-9);
 }

 @Test void onASlopeItLooksStraightUpToTheOldUnderside() {
  assertEquals(.4 / Math.cos(.4), HullChange.lookUp(0, -.4, Math.cos(.4)), 1e-9);
 }

 @Test void nothingIsLiftedInTheAirOrWhenTheHullGetsShallower() {
  assertEquals(0, HullChange.lift(0, 5));
  assertEquals(0, HullChange.lookUp(-.47, -.1875 - .5, 0));
  assertEquals(0, HullChange.lookUp(-.47, -.1875, 1));
  assertEquals(0, HullChange.lookUp(Double.NaN, -1, 1));
 }

 @Test void aVehicleOnItsSideOrItsRoofIsNotLifted() {
  for (double lean : new double[]{50, 90, 135, 180}) assertEquals(0, HullChange.lookUp(0, -.4, Math.cos(Math.toRadians(lean))), "" + lean);
 }

 @Test void underALowCeilingItGoesUpNoFurtherThanThereIsRoom() {
  assertEquals(.2 - HullChange.CLEARANCE, HullChange.lift(.427, .2), 1e-9);
  assertEquals(0, HullChange.lift(.427, 0));
 }

 @Test void itsSidesAreTakenALittleInAndItsHeightIsNot() {
  Vector3d half = HullChange.insideItsSides(new Vector3d(-1.2, -1.5, -8.2), new Vector3d(1.2, 2.4, 3.6));
  assertEquals(1.18, half.x, 1e-9);
  assertEquals(1.95, half.y, 1e-9);
  assertEquals(5.88, half.z, 1e-9);
  assertEquals(.01, HullChange.insideItsSides(new Vector3d(-.02), new Vector3d(.02)).x, 1e-9, "a thin one stays half as wide");
 }
}
