package io.github.brooswitminecraft.div;

import java.util.List;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * How far a chassis box can be moved straight up or down before it meets a block. It looks at the
 * whole box and every solid piece of the blocks around it, not at a few points, so a post or a
 * slab of any width counts, however the box is turned.
 *
 * <p>Two boxes are apart as long as there is one direction, out of fifteen, along which they are.
 * Along each of those a box that moves at an even pace meets the other from one moment to another,
 * and where all fifteen spans overlap, the boxes do.
 */
final class HullSweep {
 /** One solid piece of a block, along the world's axes. */
 record Piece(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {}

 private static final double SAME = 1e-3;

 /**
  * @param center the middle of the box, in the world
  * @param half   half its size, along its own axes
  * @param turn   which way it is turned
  * @param up     1 to move up, -1 to move down
  * @param most   how far to look
  * @return the way it can go before it meets a piece: 0 when it already has one in front of it, and
  *         {@code most} when nothing is in its way. A piece it touches with its side is not.
  */
 static double free(Vector3dc center, Vector3dc half, Quaterniondc turn, int up, double most, List<Piece> pieces) {
  Directions directions = new Directions(half, turn);
  double free = most;
  for (Piece piece : pieces) {
   double until = until(center, directions, up, piece);
   // Whether another one covers it means a look at all of them, so only the nearest are asked.
   if (until < free && !hidden(piece, up, pieces)) free = until;
   if (free <= 0) return 0; // no piece can be nearer
  }
  return Math.max(0, free);
 }

 /** Whether another piece covers the whole side the box would meet, as in a wall of blocks: the box
  * can only be at such a side after it went into the wall sideways. */
 private static boolean hidden(Piece piece, int up, List<Piece> pieces) {
  for (Piece other : pieces) {
   if (other == piece) continue;
   boolean next = up > 0 ? other.maxY >= piece.minY - SAME && other.minY < piece.minY - SAME
     : other.minY <= piece.maxY + SAME && other.maxY > piece.maxY + SAME;
   if (next && other.minX <= piece.minX + SAME && other.maxX >= piece.maxX - SAME
     && other.minZ <= piece.minZ + SAME && other.maxZ >= piece.maxZ - SAME) return true;
  }
  return false;
 }

 /** The up to fifteen directions, and how far the turned box reaches along each. They are the same for
  * every piece, and a large plane on uneven ground can have tens of thousands of those. */
 private static final class Directions {
  final double[] x = new double[15], y = new double[15], z = new double[15], reach = new double[15];
  final int count;

  Directions(Vector3dc half, Quaterniondc turn) {
   Vector3d[] own = {turn.transform(new Vector3d(1, 0, 0)), turn.transform(new Vector3d(0, 1, 0)), turn.transform(new Vector3d(0, 0, 1))};
   Vector3d[] world = {new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), new Vector3d(0, 0, 1)};
   int n = 0;
   for (int i = 0; i < 15; i++) {
    Vector3d along = i < 3 ? new Vector3d(world[i]) : i < 6 ? new Vector3d(own[i - 3]) : new Vector3d(world[(i - 6) / 3]).cross(own[(i - 6) % 3]);
    if (along.lengthSquared() < 1e-9) continue; // the same direction as one of the first six
    along.normalize();
    x[n] = along.x;
    y[n] = along.y;
    z[n] = along.z;
    reach[n++] = half.x() * Math.abs(along.dot(own[0])) + half.y() * Math.abs(along.dot(own[1])) + half.z() * Math.abs(along.dot(own[2]));
   }
   count = n;
  }
 }

 private static double until(Vector3dc center, Directions along, int up, Piece piece) {
  double sizeX = (piece.maxX - piece.minX) / 2, sizeY = (piece.maxY - piece.minY) / 2, sizeZ = (piece.maxZ - piece.minZ) / 2;
  double thereX = piece.minX + sizeX - center.x(), thereY = piece.minY + sizeY - center.y(), thereZ = piece.minZ + sizeZ - center.z();
  double from = Double.NEGATIVE_INFINITY, to = Double.POSITIVE_INFINITY, shallowest = Double.POSITIVE_INFINITY, towards = 0;
  for (int i = 0; i < along.count; i++) {
   double reach = sizeX * Math.abs(along.x[i]) + sizeY * Math.abs(along.y[i]) + sizeZ * Math.abs(along.z[i]) + along.reach[i];
   double away = thereX * along.x[i] + thereY * along.y[i] + thereZ * along.z[i], pace = up * along.y[i];
   if (reach - Math.abs(away) < shallowest) {
    shallowest = reach - Math.abs(away);
    towards = Math.signum(away) * along.y[i] * up;
   }
   if (Math.abs(pace) < 1e-9) {
    if (Math.abs(away) >= reach) return Double.POSITIVE_INFINITY; // passes by
   } else {
    double one = (away - reach) / pace, other = (away + reach) / pace;
    from = Math.max(from, Math.min(one, other));
    to = Math.min(to, Math.max(one, other));
    if (from >= to) return Double.POSITIVE_INFINITY; // apart along one direction or another all the way
   }
  }
  if (to <= 0) return Double.POSITIVE_INFINITY;
  if (from >= 0) return from;
  // Already in it: in its way only when it is more in front of the box than beside or behind it.
  return towards > Math.sqrt(.5) ? 0 : Double.POSITIVE_INFINITY;
 }

 private HullSweep() {}
}
