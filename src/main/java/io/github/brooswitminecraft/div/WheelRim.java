package io.github.brooswitminecraft.div;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Lets a wheel find a step with its tire instead of with the point under its axle.
 *
 * <p>One ray under the axle sees a step only once the axle is over it. Until then the wheel stands
 * as low as before, although a real tire has climbed most of the way by then. So a low car's hull,
 * which hangs lower than a slab is high, meets the slab before its own wheel lifts it: it strikes
 * the first step of every staircase, however its nose is shaped.
 *
 * <p>So the ground is also read ahead of and behind the axle, and each reading counts for what the
 * round tire makes of it: the further out, the higher the tire's bottom is there. On level ground
 * the point under the axle is always the lowest and nothing changes.
 *
 * <p>Everything is measured the way the suspension measures: from the wheel's anchor down along the
 * vehicle's own up.
 */
final class WheelRim {
 private WheelRim() {}
 /** Where the tire is read, ahead of and behind the axle, as shares of its radius. */
 static final double[] REACH = {-.95, -.7, -.35, .35, .7, .95};
 /** The most the ground out there may stand above the tire's lowest point and still be a step: a
  * slab, and a bit. More is a wall, and a wheel doesn't climb a wall it stands in front of. */
 static final double STEP = .6;

 /** How much higher than its lowest point the tire is at that share of its radius. */
 static double drop(double radius, double share) { return radius * (1 - Math.sqrt(1 - share * share)); }

 /** Where one of {@link #REACH} looks down from: out along the way the wheel itself points, so a
  * steered wheel finds the step it rolls toward. */
 static Vector3d from(Vector3dc anchor, Vector3dc rolls, double radius, int at) {
  return new Vector3d(anchor).fma(REACH[at] * radius, rolls);
 }

 /** What the tire stands on: how far below the anchor its lowest point is, and which of
  * {@link #REACH} holds it, or -1 for the ground under the axle. */
 record Stand(double distance, int at) {
  /** The one of the two that holds the tire, for the material and the face it stands on. */
  <T> T on(T underAxle, T[] rim) { return at < 0 ? underAxle : rim[at]; }
 }
 /** Reads the ground at one of {@link #REACH}. */
 interface Ground {
  /** @param farthest how far below the anchor the ground can be and still hold the tire: no need to
   *   look any further
   * @return how far below the anchor the ground is, NaN for none */
  double below(int at, double farthest);
 }

 /** One reading out on the tire. Only the top of something can hold a wheel up: a look that starts
  * inside a wall, or meets its side, says nothing about how high that wall is.
  * @return {@code distance}, or NaN when it is no ground to stand on */
 static double reading(boolean found, boolean startsInside, boolean top, double distance) {
  return found && !startsInside && top ? distance : Double.NaN;
 }

 /**
  * @param radius of the tire
  * @param under how far below the anchor the ground under the axle is, NaN when none is in reach
  * @param hanging how far below the anchor the tire's lowest point is with its spring let out
  * @param ground the ground at each of {@link #REACH}
  * @return null when neither the axle nor the tire has ground in reach
  */
 static Stand stand(double radius, double under, double hanging, Ground ground) {
  double lowest = Double.isNaN(under) ? hanging : under, best = lowest;
  int at = -1;
  for (int i = 0; i < REACH.length; i++) {
   double drop = drop(radius, REACH[i]);
   if (best <= drop) continue;
   double there = ground.below(i, best - drop);
   if (lowest - there <= STEP && there + drop < best) { best = there + drop; at = i; }
  }
  return at < 0 && Double.isNaN(under) ? null : new Stand(best, at);
 }
}
