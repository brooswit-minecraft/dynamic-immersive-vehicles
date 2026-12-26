package io.github.brooswitminecraft.div;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

class BodyRangeTest {
 /** Only chunks up to this x are simulated: blocks below 16. */
 private static final BodyRange.Chunks WEST = (x, z) -> x <= 0;
 private static final Vector3d MIN = new Vector3d(-1, 0, -6), MAX = new Vector3d(1, 2, 4);

 private static boolean whole(double x, double yaw) {
  return BodyRange.whole(MIN, MAX, new Matrix3d().rotationY(Math.toRadians(yaw)), new Vector3d(x, 64, 8), WEST);
 }

 @Test void aVehicleFarInsideHasItsBody() {
  assertTrue(whole(4, 0));
  assertTrue(BodyRange.middle(4, 8, WEST));
 }

 @Test void theWholeHullCountsAndNotOnlyItsMiddle() {
  assertTrue(whole(12.9, 0), "one block of hull and two of room reach 15.9");
  assertFalse(whole(13.1, 0), "and here 16.1, in a chunk that isn't simulated");
  assertTrue(BodyRange.middle(13.1, 8, WEST), "though its own chunk is");
 }

 @Test void aTurnedHullReachesAsFarAsItIsLong() {
  // turned by 90 degrees, its front points to +x (4 long) and by -90 its back does (6 long)
  assertTrue(whole(9.9, 90));
  assertFalse(whole(10.1, 90));
  assertTrue(whole(7.9, -90));
  assertFalse(whole(8.1, -90));
 }

 @Test void chunksBelowZeroAreFoundToo() {
  BodyRange.Chunks east = (x, z) -> x >= -1;
  assertTrue(BodyRange.middle(-16, 0, east));
  assertFalse(BodyRange.middle(-16.1, 0, east));
  assertTrue(BodyRange.whole(MIN, MAX, new Matrix3d(), new Vector3d(-12.9, 64, 8), east));
  assertFalse(BodyRange.whole(MIN, MAX, new Matrix3d(), new Vector3d(-13.1, 64, 8), east));
 }

 @Test void aHullWithoutASizeIsLeftToTheBodysOwnCheck() {
  assertTrue(BodyRange.whole(new Vector3d(Double.POSITIVE_INFINITY), new Vector3d(Double.NEGATIVE_INFINITY),
    new Matrix3d(), new Vector3d(), (x, z) -> false));
 }
}
