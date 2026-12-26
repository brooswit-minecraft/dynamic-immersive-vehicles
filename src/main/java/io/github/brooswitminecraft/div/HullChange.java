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

 private HullChange() {}
}
