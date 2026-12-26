package io.github.brooswitminecraft.div;

import org.joml.Vector3d;

/**
 * Decides when a vehicle's hull has changed enough to build its physics body anew.
 *
 * <p>Rebuilding is right when a part is put on or taken off, because content packs switch whole
 * collision boxes with it. It is wrong for boxes that a pack animates a little with the
 * suspension: those move a millimeter or two on every tick of an ordinary drive, and each rebuild
 * throws away the joint to a trailer and the tires' grip history. So a change has to be one a
 * driver could notice.
 */
final class HullChange {
 /** Blocks. The largest hull movement that keeps the body as it is. */
 static final double IGNORED = .02;

 static boolean needsNewBody(Vector3d center, Vector3d half, Vector3d freshCenter, Vector3d freshHalf) {
  return center.distance(freshCenter) > IGNORED || half.distance(freshHalf) > IGNORED;
 }

 /** Blocks between the ground and a chassis that was lifted out of it. */
 static final double CLEARANCE = .01;

 /**
  * How far to lift a new body whose chassis reaches lower than the old one's, so that it does not
  * start inside the ground. Fitting skids to a helicopter that lies on its belly lowers the
  * chassis by almost half a block, and taking the wheels off a car brings out a lower box in some
  * packs. A box that starts that deep in the ground is thrown out of it at 50 m/s.
  *
  * @param open the free part of the way from the old underside down to the new one, 0 to 1
  */
 static double lift(double oldUnderside, double newUnderside, double open) {
  double drop = oldUnderside - newUnderside;
  return drop > 0 && open < 1 ? (1 - Math.max(0, open)) * drop + CLEARANCE : 0;
 }

 /** Points from one side of the chassis to the other, a block apart at most, just inside its edges. */
 static double[] samples(double from, double to) {
  double inset = Math.min(.02, (to - from) / 4), start = from + inset, length = to - from - 2 * inset;
  int steps = Math.max(1, (int) Math.ceil(length));
  double[] at = new double[steps + 1];
  for (int i = 0; i <= steps; i++) at[i] = start + length * i / steps;
  return at;
 }

 private HullChange() {}
}
