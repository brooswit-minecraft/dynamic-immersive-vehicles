package io.github.brooswitminecraft.div;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class FinitePoseTest {
 private static final Vector3d FINE = new Vector3d(1, 2, 3), BROKEN = new Vector3d(1, Double.NaN, 3);

 @Test void aWholePlaceIsUsed() {
  assertTrue(FinitePose.ok(FINE, new Quaterniond(), FINE, FINE));
 }
 @Test void anyBrokenPartOfItIsNot() {
  assertFalse(FinitePose.ok(BROKEN, new Quaterniond(), FINE, FINE));
  assertFalse(FinitePose.ok(FINE, new Quaterniond(0, Double.NaN, 0, 1), FINE, FINE));
  assertFalse(FinitePose.ok(FINE, new Quaterniond(), BROKEN, FINE));
  assertFalse(FinitePose.ok(FINE, new Quaterniond(), FINE, new Vector3d(Double.POSITIVE_INFINITY, 0, 0)));
 }
 /** A body starts level from a turn that is all zeroes or not a number, like the overturned Cessna's. */
 @Test void aBodyNeverStartsFromABrokenTurnOrSpeed() {
  var level = new Quaterniond();
  assertEquals(level, FinitePose.orLevel(new Quaterniond(0, 0, 0, 0)));
  assertEquals(level, FinitePose.orLevel(new Quaterniond().setFromNormalized(
    new Matrix3d(Double.NaN, 0, 0, 0, 1, 0, 0, 0, 1))));
  assertEquals(new Vector3d(), FinitePose.orZero(new Vector3d(BROKEN)));
 }
 /** Standing on the nose, on the tail or upside down is a turn like any other. */
 @Test void everyRealTurnIsKept() {
  for (int pitch = -180; pitch <= 180; pitch += 15) for (int yaw = 0; yaw < 360; yaw += 45) {
   var turn = new Quaterniond().rotateY(Math.toRadians(yaw)).rotateX(Math.toRadians(pitch));
   assertSame(turn, FinitePose.orLevel(turn));
   var again = new Quaterniond().setFromNormalized(new Matrix3d().set(turn));
   assertTrue(FinitePose.ok(again) && Math.abs(again.dot(turn)) > 1 - 1e-9, pitch + " " + yaw);
  }
 }
}
