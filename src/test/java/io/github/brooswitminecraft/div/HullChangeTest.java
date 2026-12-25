package io.github.brooswitminecraft.div;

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
}
