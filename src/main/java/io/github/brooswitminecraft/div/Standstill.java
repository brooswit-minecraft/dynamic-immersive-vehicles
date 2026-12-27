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
 * that rolls on by centimeters a second with its brakes on, or slowly turns where it stands: a truck
 * and its trailer push each other out of line. A real tire that has stopped is stuck to one spot of
 * the road. So this measures how far the vehicle has come from its spot and its heading, and lets the
 * solve take that away like speed.
 *
 * <p>It adds no force of its own: friction still can't exceed the brakes and the grip, so ice still
 * slides, and a vehicle that is pushed away hard finds a new spot.
 */
final class Standstill {
 /** Blocks a tick under which a braked vehicle counts as standing, and radians it may turn in one:
  * .2 of either a second. */
 static final double SLOW = .01;
 /** The share of the way back to its spot it takes each tick. */
 static final double RETURN = .2;
 /** Blocks, or radians, it can be away from its spot before the spot comes along: together with
  * {@link #RETURN} slower than {@link #SLOW}, so that its way back never counts as driving. */
 static final double MOST = .04;

 /** What the friction solve should add to a body's motion, in blocks and radians a second. */
 record Drift(Vector3d velocity, Vector3d angular) {}

 /** The point of the body that stood on the ground, seen from the body: it stays put while the body
  * still rocks on its springs. Null while it doesn't stand. */
 private Vector3d foot;
 private Vector3d last, lastHeading, spot, heading;

 /**
  * How fast the friction solve should think it moves away, on top of its real motion.
  * @param position the middle of its mass, as for the solve
  * @param ground the middle of the points where its wheels touch, seen from {@code position}, or null in the air
  * @param push the way the ground pushes, with length 1
  */
 Drift drift(Vector3dc position, Quaterniondc orientation, Vector3dc ground, Vector3dc push, boolean braked, double dt) {
  if (!braked || ground == null || !ground.isFinite() || !position.isFinite() || !orientation.isFinite()) {
   foot = null;
   return new Drift(new Vector3d(), new Vector3d());
  }
  Vector3d faces = orientation.transform(new Vector3d(0, 0, 1));
  if (foot != null) {
   Vector3d arm = orientation.transform(new Vector3d(foot)), now = new Vector3d(arm).add(position);
   boolean slow = along(new Vector3d(now).sub(last), push).length() <= SLOW && Math.abs(turned(lastHeading, faces, push)) <= SLOW;
   last = now;
   lastHeading = faces;
   if (slow) {
    Vector3d away = along(new Vector3d(now).sub(spot), push);
    double far = away.length(), turn = turned(heading, faces, push);
    if (far > MOST) {
     spot.fma(1 - MOST / far, away);
     away.mul(MOST / far);
    }
    if (Math.abs(turn) > MOST) {
     double kept = Math.copySign(MOST, turn);
     heading.rotateAxis(turn - kept, push.x(), push.y(), push.z());
     turn = kept;
    }
    Vector3d angular = new Vector3d(push).mul(turn * RETURN / dt);
    // It turns about the spot, not about its middle.
    return new Drift(away.mul(RETURN / dt).sub(new Vector3d(angular).cross(arm)), angular);
   }
  }
  foot = orientation.transformInverse(new Vector3d(ground));
  last = new Vector3d(position).add(ground);
  spot = new Vector3d(last);
  lastHeading = faces;
  heading = new Vector3d(faces);
  return new Drift(new Vector3d(), new Vector3d());
 }

 private static Vector3d along(Vector3d way, Vector3dc push) { return way.fma(-way.dot(push), push); }
 /** Radians around {@code push} from one heading to another. */
 private static double turned(Vector3dc from, Vector3dc to, Vector3dc push) {
  Vector3d a = along(new Vector3d(from), push), b = along(new Vector3d(to), push);
  return Math.atan2(new Vector3d(a).cross(b).dot(push), a.dot(b));
 }
}
