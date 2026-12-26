package io.github.brooswitminecraft.div;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Brings a trailer to its hitch when the two are coupled from a distance. Immersive Vehicles couples
 * a hook that is only near the hitch. A joint made straight between the two would close that gap at
 * once, with whatever force it takes, and throw truck and trailer over.
 *
 * <p>So the joint first holds the trailer by the point that is at the hitch right now, and that
 * point then moves to the hook, at a walking pace at most and with a soft start and stop. A turn
 * that the hitch holds too, on a {@code mounted} or {@code restricted} one, closes in the same time.
 * Everything here is in the trailer body's own frame, pure and without a game. */
final class HitchDraw {
 /** A smaller gap than this is what a coupled pair in motion has anyway: the joint holds the hook right away. */
 static final double NEAR = .05, NEARLY_STRAIGHT = Math.toRadians(2);
 /** Blocks and radians per second at the most, and how much of that is gained or lost per second. */
 static final double PACE = 1, TURN = .5, SOFTNESS = 2;
 private final Vector3d from, hook;
 private final Quaterniond fromTurn, hookTurn;
 /** Seconds that the whole way takes at full pace, how much of it is done, and the pace now, 0 to 1. */
 private final double way;
 private double done, pace;
 private HitchDraw(Vector3d from, Vector3dc hook, Quaterniond fromTurn, Quaterniondc hookTurn, double way) {
  this.from = from; this.hook = new Vector3d(hook); this.fromTurn = fromTurn; this.hookTurn = new Quaterniond(hookTurn); this.way = way;
 }
 /** {@code hitch} and {@code hook} are the joint's ends in the frames of the towing and the towed
  * body, whose poses follow; {@code holdsTurn} says whether the hitch holds any turn as well.
  * Returns {@code null} when the hook is at the hitch already, or a pose can't be used. */
 static HitchDraw between(Vector3dc hitch, Quaterniondc hitchTurn, Vector3dc towingAt, Quaterniondc towingTurn,
   Vector3dc hook, Quaterniondc hookTurn, Vector3dc towedAt, Quaterniondc towedTurn, boolean holdsTurn) {
  Quaterniond back = new Quaterniond(towedTurn).conjugate();
  Vector3d from = back.transform(towingTurn.transform(new Vector3d(hitch)).add(towingAt).sub(towedAt));
  Quaterniond fromTurn = holdsTurn ? new Quaterniond(back).mul(towingTurn).mul(hitchTurn).normalize() : new Quaterniond(hookTurn);
  double gap = from.distance(hook), turn = holdsTurn ? angle(fromTurn, hookTurn) : 0;
  if (!Double.isFinite(gap) || !Double.isFinite(turn) || gap <= NEAR && turn <= NEARLY_STRAIGHT) return null;
  return new HitchDraw(from, hook, fromTurn, hookTurn, Math.max(gap/PACE, turn/TURN));
 }
 private static double angle(Quaterniondc a, Quaterniondc b) { return 2*Math.acos(Math.min(1, Math.abs(a.dot(b)))); }
 /** Goes on for {@code seconds}. Returns whether the trailer's end is at the hook now. */
 boolean advance(double seconds) {
  double left = way-done;
  pace = Math.min(Math.min(1, pace+SOFTNESS*seconds), Math.sqrt(2*SOFTNESS*left));
  done += pace*seconds;
  if (way-done < .01) done = way;
  return there();
 }
 boolean there() { return done >= way; }
 /** Where the joint holds the trailer now. */
 Vector3d point() { return there() ? new Vector3d(hook) : new Vector3d(from).lerp(hook, done/way); }
 Quaterniond turn() { return there() ? new Quaterniond(hookTurn) : new Quaterniond(fromTurn).slerp(hookTurn, done/way); }
}
