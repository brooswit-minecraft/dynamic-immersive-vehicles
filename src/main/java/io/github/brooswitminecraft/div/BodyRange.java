package io.github.brooswitminecraft.div;

import com.google.common.collect.MapMaker;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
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

 /** How many vehicles of a train are looked at, so that two that name each other can't hold the game up. */
 private static final int LONGEST_TRAIN = 16;

 interface Chunks { boolean simulated(int x, int z); }

 private BodyRange() {}

 /** The chunk the vehicle's own position is in: a cheap first look, enough for nearly every vehicle that waits. */
 static boolean middle(double x, double z, Chunks chunks) { return chunks.simulated(chunk(x), chunk(z)); }

 /**
  * Whether Sable would keep a body with this box.
  *
  * @param box the lowest and highest corner of the box the body would get. Only asked for where the
  *            vehicle's own chunk is simulated.
  */
 static boolean keeps(Supplier<? extends Vector3dc[]> box, Matrix3dc turn, Vector3dc position, Chunks chunks) {
  if (!middle(position.x(), position.z(), chunks)) return false;
  Vector3dc[] bounds;
  try { bounds = box.get(); } catch (RuntimeException broken) { return true; } // the body's own constructor judges that
  return whole(bounds[0], bounds[1], turn, position, chunks);
 }

 /**
  * Whether a vehicle has to wait for a player: it stands where it can't have a body, or a vehicle ahead
  * of it in the same train does. One behind a waiting one can't keep a body of its own: nothing would hold it.
  *
  * @param towing the vehicle that tows this one, or null
  * @param stands whether a vehicle has a body now, or would keep one
  */
 static <V> boolean waits(V vehicle, UnaryOperator<V> towing, Predicate<V> stands) {
  V at = vehicle;
  for (int i = 0; at != null && i < LONGEST_TRAIN; i++, at = towing.apply(at)) if (!stands.test(at)) return true;
  return false;
 }

 /** The vehicle at the front of the train this one is in. The vehicle itself if nothing tows it, or if the train has no front. */
 static <V> V front(V vehicle, UnaryOperator<V> towing) {
  V at = vehicle;
  for (int i = 0; i < LONGEST_TRAIN; i++) {
   V ahead = towing.apply(at);
   if (ahead == null) return at;
   at = ahead;
  }
  return vehicle;
 }

 /** The towed vehicles that stand still because the front of their train does. */
 static final class Standing<V> {
  private final Map<V, Long> last = new MapMaker().weakKeys().makeMap();

  /**
   * Whether this vehicle stands still in this tick. It may be asked more than once a tick.
   *
   * <p>It also stands still for the one tick in which the front can have a body again but hasn't been
   * asked yet, since vehicles tick in no particular order. The two then get their bodies where they stood.
   *
   * @param frontWaits   the front of the train has no body and can't have one where it stands
   * @param frontHasBody the front of the train has its body
   */
  boolean stays(V vehicle, boolean frontWaits, boolean frontHasBody, long tick) {
   if (frontWaits) { last.put(vehicle, tick); return true; }
   Long at = last.get(vehicle);
   if (at == null) return false;
   if (!frontHasBody && tick - at >= 0 && tick - at <= 1) return true;
   last.remove(vehicle);
   return false;
  }
 }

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
