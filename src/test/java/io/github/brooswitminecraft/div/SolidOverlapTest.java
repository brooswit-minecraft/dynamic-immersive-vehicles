package io.github.brooswitminecraft.div;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SolidOverlapTest {
 private static final Quaterniond LEVEL = new Quaterniond();
 private static final Vector3d TRUCK = new Vector3d(1.2, 1, 4), TRAILER = new Vector3d(1.2, 1, 6);

 @Test void aTrailersNoseOverTheBedTouchesUntilTheTruckHasDrivenOut() {
  for (double yaw : new double[]{0, 1, -2.5}) {
   var turn = new Quaterniond().rotateY(yaw);
   for (double z = 8; z < 12; z += .1) {
    var trailer = turn.transform(new Vector3d(0, .5, -z)).add(100, 60, -30);
    assertEquals(z < 10 + SolidOverlap.ROOM, SolidOverlap.touching(new Vector3d(100, 60, -30), turn, TRUCK, trailer, turn, TRAILER), yaw + " " + z);
   }
  }
 }
 @Test void aTurnedOrTippedBoxReachesFurtherWithItsCorner() {
  var beside = new Vector3d(5.1, 0, 0);
  assertFalse(SolidOverlap.touching(new Vector3d(), LEVEL, TRUCK, beside, LEVEL, TRAILER));
  assertTrue(SolidOverlap.touching(new Vector3d(), LEVEL, TRUCK, beside, new Quaterniond().rotateY(1), TRAILER));
  var above = new Vector3d(0, 2.5, 0);
  assertFalse(SolidOverlap.touching(new Vector3d(), LEVEL, TRUCK, above, LEVEL, TRAILER));
  assertTrue(SolidOverlap.touching(new Vector3d(), LEVEL, TRUCK, above, new Quaterniond().rotateX(.3), TRAILER));
 }
 @Test void theOrderOfTheTwoDoesNotMatterAndNothingIsChanged() {
  var turn = new Quaterniond().rotateXYZ(.2, .7, -.1);
  var at = new Vector3d(2, 1, 7);
  assertEquals(SolidOverlap.touching(new Vector3d(), LEVEL, TRUCK, at, turn, TRAILER), SolidOverlap.touching(at, turn, TRAILER, new Vector3d(), LEVEL, TRUCK));
  assertEquals(new Vector3d(2, 1, 7), at);
  assertEquals(new Vector3d(1.2, 1, 4), TRUCK);
 }
}
