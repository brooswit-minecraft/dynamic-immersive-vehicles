package io.github.brooswitminecraft.div;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.jsondefs.JSONAnimationDefinition;
import minecrafttransportsimulator.jsondefs.JSONCollisionBox;
import minecrafttransportsimulator.jsondefs.JSONCollisionGroup;
import minecrafttransportsimulator.jsondefs.JSONVehicle;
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

 private static final Vector3d[] VISIBLE = {new Vector3d(-1, 0, -1), new Vector3d(1, 1, 1)};

 private static boolean keeps(Vector3d[] box, double x) {
  return BodyRange.keeps(() -> box, new Matrix3d(), new Vector3d(x, 64, 8), WEST);
 }

 /** Tayne's case: a hidden group reaches 8 blocks out. A ground body leaves it out, a floating one doesn't. */
 @Test void eachKindOfBodyIsJudgedByTheBoxItGets() {
  assertTrue(keeps(VISIBLE, 10), "a ground body ends at 11, and 13 is still simulated");
  assertFalse(keeps(BuoyantBody.hullBounds(boatWithAHiddenGroup()), 10), "a floating one ends at 18, in the next chunk");
  assertTrue(keeps(BuoyantBody.hullBounds(boatWithAHiddenGroup()), 5.9), "and here at 13.9");
 }

 @Test void aFloatingHullCountsEveryGroupThePackNames() {
  var box = BuoyantBody.hullBounds(boatWithAHiddenGroup());
  assertEquals(new Vector3d(-1, 0, -1), box[0]);
  assertEquals(new Vector3d(8, 1, 1), box[1]);
 }

 private static JSONVehicle boatWithAHiddenGroup() {
  var boat = new JSONVehicle();
  boat.collisionGroups = new ArrayList<>(List.of(group(0, null), group(7, "cover_open")));
  return boat;
 }

 private static JSONCollisionGroup group(double x, String shownBy) {
  var box = new JSONCollisionBox();
  box.pos = new Point3D(x, .5, 0);
  box.width = 2;
  box.height = 1;
  var group = new JSONCollisionGroup();
  group.collisions = new ArrayList<>(List.of(box));
  if (shownBy != null) {
   var shown = new JSONAnimationDefinition();
   shown.animationType = JSONAnimationDefinition.AnimationComponentType.VISIBILITY;
   shown.variable = shownBy;
   group.animations = new ArrayList<>(List.of(shown));
  }
  return group;
 }

 @Test void theBoxIsOnlyAskedForWhereTheVehiclesOwnChunkIsSimulated() {
  assertFalse(BodyRange.keeps(() -> fail("not needed"), new Matrix3d(), new Vector3d(17, 64, 8), WEST));
 }

 @Test void aBoxThatCantBeWorkedOutIsLeftToTheBodysOwnCheck() {
  assertTrue(BodyRange.keeps(() -> { throw new IllegalStateException("every group is hidden"); }, new Matrix3d(), new Vector3d(4, 64, 8), WEST));
 }

 /** The last player leaves, a body goes with the ground under it, and the player comes back. */
 @Test void aVehicleGetsNoNewBodyUntilSomebodyIsBack() {
  boolean[] near = {true};
  int built = 0;
  boolean body = false;
  for (int tick = 0; tick < 300; tick++) {
   near[0] = tick < 100 || tick >= 200;
   if (!near[0]) body = false; // Sable takes it
   boolean had = body;
   if (!BodyRange.waits("plane", v -> null, v -> had || near[0]) && !body) { body = true; built++; }
   assertEquals(near[0], body, "tick " + tick);
  }
  assertEquals(2, built, "one at the start and one for the return");
 }

 @Test void aPairWaitsTogether() {
  Map<String, String> towedBy = Map.of("trailer", "truck", "last", "trailer");
  assertTrue(BodyRange.waits("trailer", towedBy::get, v -> !v.equals("truck")), "it has its own body, but nothing holds it");
  assertTrue(BodyRange.waits("last", towedBy::get, v -> !v.equals("truck")), "nor the one behind it");
  assertFalse(BodyRange.waits("truck", towedBy::get, v -> !v.equals("trailer")), "a truck doesn't wait for its trailer");
  assertTrue(BodyRange.waits("trailer", towedBy::get, v -> !v.equals("trailer")));
  assertFalse(BodyRange.waits("last", towedBy::get, v -> true));
 }

 @Test void twoThatNameEachOtherDontHoldTheGameUp() {
  assertFalse(BodyRange.waits("a", v -> v.equals("a") ? "b" : "a", v -> true));
 }

 @Test void theFrontOfATrainIsTheOneNothingTows() {
  Map<String, String> towedBy = Map.of("trailer", "truck", "last", "trailer");
  assertEquals("truck", BodyRange.front("last", towedBy::get));
  assertEquals("truck", BodyRange.front("trailer", towedBy::get));
  assertEquals("truck", BodyRange.front("truck", towedBy::get));
  assertEquals("a", BodyRange.front("a", v -> v.equals("a") ? "b" : "a"), "two that name each other have no front");
 }

 /** The trailer is asked first in every tick, the harder order. It must never follow its hitch natively in between. */
 @Test void aTrailerStandsStillUntilItsTruckHasABodyAgain() {
  var standing = new BodyRange.Standing<String>();
  boolean truckHasBody = false;
  for (long tick = 100; tick < 130; tick++) {
   boolean near = tick >= 120;
   for (int ask = 0; ask < 3; ask++)
    assertEquals(tick <= 120, standing.stays("trailer", !truckHasBody && !near, truckHasBody, tick), "tick " + tick + ", ask " + ask);
   truckHasBody = near;
  }
 }

 @Test void aTrailerDoesntStandForLongBehindATruckThatGetsNoBody() {
  var standing = new BodyRange.Standing<String>();
  assertTrue(standing.stays("trailer", true, false, 10));
  assertTrue(standing.stays("trailer", false, false, 11));
  assertFalse(standing.stays("trailer", false, false, 12), "it follows its hitch as before");
  assertFalse(standing.stays("trailer", false, false, 13));
  assertFalse(standing.stays("other", false, false, 11), "nor does one that never stood behind a waiting truck");
 }
}
