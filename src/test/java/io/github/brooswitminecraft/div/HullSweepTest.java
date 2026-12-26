package io.github.brooswitminecraft.div;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.brooswitminecraft.div.HullSweep.Piece;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

class HullSweepTest {
 private static final Quaterniond LEVEL = new Quaterniond();
 /** The size of OVS's Bell 206 with its skids on, 11.8 long: bottom at 0, top at 3.93. */
 private static final Vector3d HALF = new Vector3d(1.2, 1.965, 5.9), MIDDLE = new Vector3d(0, 1.965, 0);

 private static double up(Quaterniond turn, double most, Piece... pieces) {
  return HullSweep.free(MIDDLE, HALF, turn, 1, most, List.of(pieces));
 }

 private static double down(Quaterniond turn, double most, Piece... pieces) {
  return HullSweep.free(MIDDLE, HALF, turn, -1, most, List.of(pieces));
 }

 private static Piece block(int x, int y, int z) {
  return new Piece(x, y, z, x + 1, y + 1, z + 1);
 }

 // Between the points that were looked at before, up to a block apart, there was room for all of these.
 @Test void aNarrowPostOverheadCountsWhereverItHangs() {
  for (double z = -5.7; z < 5.8; z += .1) for (double x : new double[]{-1.1, -.4, .3, .9})
   assertEquals(.17, up(LEVEL, .5, new Piece(x, 4.1, z, x + .05, 6, z + .05)), 1e-9, x + " " + z);
 }

 /** Right at the box's outer edges and corners: a hair inside counts, a hair outside doesn't. */
 @Test void aNarrowPostAtTheVeryEdgeCounts() {
  for (int side : new int[]{-1, 1}) for (double z = -5.9; z <= 5.91; z += .59) {
   for (double in : new double[]{.001, .01, .05}) {
    double x = side * (1.2 - in);
    assertEquals(.17, up(LEVEL, .5, post(x, x + side * .05, z, 4.1, 6)), 1e-9, "edge " + side + " " + in + " " + z);
    assertEquals(.2, down(LEVEL, .5, post(x, x + side * .05, z, -1, -.2)), 1e-9);
   }
   double x = side * 1.201;
   assertEquals(.5, up(LEVEL, .5, post(x, x + side * .05, z, 4.1, 6)), "beside it");
   assertEquals(.5, down(LEVEL, .5, post(x, x + side * .05, z, -1, -.2)), "beside it");
  }
 }
 private static Piece post(double x, double other, double z, double bottom, double top) {
  return new Piece(Math.min(x, other), bottom, z - .02, Math.max(x, other), top, z + .02);
 }

 /** A turned box's outermost corner meets a post that stands at just that corner. */
 @Test void aNarrowPostAtATurnedCornerCounts() {
  for (int degrees = 5; degrees < 90; degrees += 10) {
   Quaterniond turn = new Quaterniond().rotateY(Math.toRadians(degrees));
   Vector3d corner = turn.transform(new Vector3d(1.2, 0, 5.9)), in = new Vector3d(corner).mul(.999), out = new Vector3d(corner).mul(1.01);
   assertEquals(.17, up(turn, .5, new Piece(in.x - .001, 4.1, in.z - .001, in.x + .001, 6, in.z + .001)), 1e-9, degrees + " degrees");
   assertEquals(.5, up(turn, .5, new Piece(out.x - .001, 4.1, out.z - .001, out.x + .001, 6, out.z + .001)), degrees + " degrees");
  }
 }

 /** Asking only the nearest pieces whether another covers them gives what asking all of them gives. */
 @Test void amongManyPiecesTheNearestOneThatIsNotCoveredCounts() {
  Random random = new Random(11);
  for (int i = 0; i < 300; i++) {
   List<Piece> pieces = new ArrayList<>();
   for (int x = -2; x < 2; x++) for (int z = -3; z < 3; z++) for (int y = 3; y < 6; y++)
    if (random.nextInt(3) > 0) pieces.add(new Piece(x, y, z, x + 1, y + (1 + random.nextInt(4)) / 4., z + 1));
   Quaterniond turn = new Quaterniond().rotateYXZ(random.nextDouble() * 6.3, random.nextDouble() * .4 - .2, random.nextDouble() * .4 - .2);
   double free = up(turn, 1, pieces.toArray(Piece[]::new));
   java.util.Collections.shuffle(pieces, random);
   assertEquals(free, up(turn, 1, pieces.toArray(Piece[]::new)), 1e-12, "in any order");
  }
 }

 @Test void aThinSlabOverheadCounts() {
  assertEquals(.07, up(LEVEL, .5, new Piece(-1, 4, .4, 0, 4.1875, .5875)), 1e-9);
 }

 @Test void nothingOverheadLeavesItAllTheWayItAskedFor() {
  assertEquals(.5, up(LEVEL, .5));
  assertEquals(.5, up(LEVEL, .5, block(0, 5, 0)));
  assertEquals(.5, up(LEVEL, .5, block(0, -1, 0)), "the ground is behind it");
  assertEquals(.5, down(LEVEL, .5, block(0, 5, 0)));
 }

 @Test void aNarrowPostBelowIsGround() {
  assertEquals(.2, down(LEVEL, .5, new Piece(.4, -1, 2.4, .5, -.2, 2.5)), 1e-9);
 }

 @Test void aWallBesideItIsInNobodysWay() {
  List<Piece> wall = new ArrayList<>();
  for (int y = -2; y < 7; y++) for (int z = -3; z < 3; z++) wall.add(new Piece(1.2, y, z, 2.2, y + 1, z + 1));
  assertEquals(.5, HullSweep.free(MIDDLE, HALF, LEVEL, 1, .5, wall));
  assertEquals(.5, HullSweep.free(MIDDLE, HALF, LEVEL, -1, .5, wall));
 }

 // A rolled vehicle leans a little into the wall; the blocks further along it are neither floor nor ceiling.
 @Test void aWallItLeansIntoIsInNobodysWay() {
  Quaterniond rolled = new Quaterniond().rotateZ(Math.toRadians(12));
  double side = 1.2 * Math.cos(Math.toRadians(12)) + 1.965 * Math.sin(Math.toRadians(12)) - .06;
  List<Piece> wall = new ArrayList<>();
  for (int y = -2; y < 7; y++) for (int z = -3; z < 3; z++) wall.add(new Piece(side, y, z, side + 1, y + 1, z + 1));
  wall.replaceAll(piece -> new Piece(-piece.maxX(), piece.minY(), piece.minZ(), -piece.minX(), piece.maxY(), piece.maxZ()));
  assertEquals(.5, HullSweep.free(MIDDLE, HALF, rolled, 1, .5, wall));
  assertEquals(.5, HullSweep.free(MIDDLE, HALF, rolled, -1, .5, wall));
 }

 @Test void whatItIsAlreadyInCountsInFrontOfItOnly() {
  Piece ceiling = new Piece(-3, 3.9, -3, 3, 5, 3), floor = new Piece(-9, -1, -9, 9, .1, 9);
  assertEquals(0, up(LEVEL, .5, ceiling));
  assertEquals(.5, down(LEVEL, .5, ceiling));
  assertEquals(0, down(LEVEL, .5, floor));
  assertEquals(.5, up(LEVEL, .5, floor));
 }

 @Test void aTurnedBoxMeetsABlockWithItsCorner() {
  Quaterniond nose = new Quaterniond().rotateX(Math.toRadians(20));
  double lowest = 1.965 - 1.965 * Math.cos(Math.toRadians(20)) - 5.9 * Math.sin(Math.toRadians(20));
  assertEquals(.25, down(nose, .5, new Piece(-20, -9, -20, 20, lowest - .25, 20)), 1e-9);
 }

 /** However it is turned, no point of the box is in a piece anywhere on the way it is given. */
 @Test void onItsWholeWayNoPartOfItIsInAnything() {
  Random random = new Random(7);
  int met = 0;
  for (int i = 0; i < 4000; i++) {
   Quaterniond turn = new Quaterniond().rotateYXZ(random.nextDouble() * 6.3, random.nextDouble() - .5, random.nextDouble() - .5);
   Vector3d half = new Vector3d(.3 + random.nextDouble(), .3 + random.nextDouble(), .5 + 2 * random.nextDouble());
   double x = 4 * random.nextDouble() - 2, y = half.length() + random.nextDouble() * .5, z = 4 * random.nextDouble() - 2, wide = .05 + random.nextDouble();
   Piece piece = new Piece(x, y, z, x + wide, y + .5, z + wide);
   double free = HullSweep.free(new Vector3d(), half, turn, 1, 3, List.of(piece));
   if (free < 3) met++;
   for (int step = 0; step <= 20; step++) assertTrue(!inside(half, turn, free * step / 20 - 1e-6, piece), "try " + i + " at step " + step);
  }
  assertTrue(met > 500, "met " + met);
 }

 private static boolean inside(Vector3d half, Quaterniond turn, double up, Piece piece) {
  Vector3d at = new Vector3d();
  for (int a = -6; a <= 6; a++) for (int b = -6; b <= 6; b++) for (int c = -6; c <= 6; c++) {
   turn.transform(at.set(half.x * a / 6, half.y * b / 6, half.z * c / 6)).add(0, up, 0);
   if (at.x > piece.minX() && at.x < piece.maxX() && at.y > piece.minY() && at.y < piece.maxY() && at.z > piece.minZ() && at.z < piece.maxZ()) return true;
  }
  return false;
 }
}
