package io.github.brooswitminecraft.div;

import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Whether Sable would keep a vehicle's physics body where the vehicle stands.
 *
 * <p>Sable takes a body away as soon as one chunk under its box is not simulated: nobody is near
 * enough, though the chunk may still be loaded and Immersive Vehicles still ticks the vehicle. A body
 * built there is gone a tick later. Without this check the vehicle got a new one every second tick, for
 * as long as nobody came near.
 */
final class BodyRange {
 /**
  * Room around the hull, in blocks. Sable looks one block around the body's box. One more keeps a
  * vehicle at the very edge, or one that rolls, from losing its body again at once.
  */
 static final double ROOM = 2;

 interface Chunks { boolean simulated(int x, int z); }

 private BodyRange() {}

 /** The chunk the vehicle's own position is in: a cheap first look, enough for nearly every vehicle that waits. */
 static boolean middle(double x, double z, Chunks chunks) { return chunks.simulated(chunk(x), chunk(z)); }

 /**
  * Whether every chunk under the hull is simulated, and those within {@link #ROOM} of it.
  *
  * @param min      the hull's lowest corner, in the vehicle's own directions
  * @param max      its highest corner
  * @param turn     how the vehicle is turned
  * @param position where the vehicle is
  */
 static boolean whole(Vector3dc min, Vector3dc max, Matrix3dc turn, Vector3dc position, Chunks chunks) {
  double hx = (max.x() - min.x()) / 2, hy = (max.y() - min.y()) / 2, hz = (max.z() - min.z()) / 2;
  Vector3d middle = turn.transform(new Vector3d(min).add(max).mul(.5)).add(position);
  double x = Math.abs(turn.m00()) * hx + Math.abs(turn.m10()) * hy + Math.abs(turn.m20()) * hz + ROOM;
  double z = Math.abs(turn.m02()) * hx + Math.abs(turn.m12()) * hy + Math.abs(turn.m22()) * hz + ROOM;
  if (!Double.isFinite(middle.x + middle.z + x + z)) return true; // not this check's to judge
  for (int i = chunk(middle.x - x); i <= chunk(middle.x + x); i++)
   for (int k = chunk(middle.z - z); k <= chunk(middle.z + z); k++)
    if (!chunks.simulated(i, k)) return false;
  return true;
 }

 private static int chunk(double at) { return Math.floorDiv((int) Math.floor(at), 16); }
}
