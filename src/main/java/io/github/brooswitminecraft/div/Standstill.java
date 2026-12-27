package io.github.brooswitminecraft.div;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * The place where a braked vehicle came to a stop, so that it stays there.
 *
 * <p>The friction solve only takes speed away. It foresees what a tick's gravity and a hitch will do
 * to a body, but not to the last bit: how much of a hitch's load comes in early in a tick and how much
 * late differs from pair to pair. What it gets wrong comes back every tick, and adds up to a vehicle
 * that rolls on by centimeters a second with its brakes on. A real tire that has stopped is stuck to
 * one spot of the road. So this measures how far the vehicle has come from its spot, and lets the
 * solve take that away like speed.
 *
 * <p>It adds no force of its own: friction still can't exceed the brakes and the grip, so ice still
 * slides, and a vehicle that is pushed away hard finds a new spot.
 */
final class Standstill {
 /** Blocks a tick under which a braked vehicle counts as standing: .2 blocks a second. */
 static final double SLOW = .01;
 /** The share of the way back to its spot it takes each tick. */
 static final double RETURN = .2;
 /** Blocks it can be away from its spot before the spot comes along: together with {@link #RETURN}
  * slower than {@link #SLOW}, so that its way back never counts as driving. */
 static final double MOST = .04;

 /** The point of the body that stood on the ground, seen from the body: it stays put while the body
  * still rocks on its springs. Null while it doesn't stand. */
 private Vector3d foot;
 private Vector3d last, spot;

 /**
  * How fast the friction solve should think it moves away, on top of its real speed, in blocks a second.
  * @param ground the middle of the points where its wheels touch, seen from {@code position}, or null in the air
  */
 Vector3d drift(Vector3dc position, Quaterniondc orientation, Vector3dc ground, Vector3dc up, boolean braked, double dt) {
  if (!braked || ground == null || !ground.isFinite() || !position.isFinite()) {
   foot = null;
   return new Vector3d();
  }
  if (foot != null) {
   Vector3d now = orientation.transform(new Vector3d(foot)).add(position);
   boolean slow = along(new Vector3d(now).sub(last), up).length() <= SLOW;
   last = now;
   if (slow) {
    Vector3d away = along(new Vector3d(now).sub(spot), up);
    double far = away.length();
    if (far > MOST) {
     spot.fma(1 - MOST / far, away);
     away.mul(MOST / far);
    }
    return away.mul(RETURN / dt);
   }
  }
  foot = orientation.transformInverse(new Vector3d(ground));
  last = new Vector3d(position).add(ground);
  spot = new Vector3d(last);
  return new Vector3d();
 }

 private static Vector3d along(Vector3d way, Vector3dc up) { return way.fma(-way.dot(up) / up.lengthSquared(), up); }
}
