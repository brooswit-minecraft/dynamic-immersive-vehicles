package io.github.brooswitminecraft.div;
/**
 * Keeps a short, tall vehicle from leaning back over its rear wheels on its own springs.
 *
 * <p>Springs carry the weight at half their travel. So on a slope that puts nearly all of it on one
 * axle, that axle goes down to its stops and the other comes all the way out. Over a long wheelbase
 * that is a few degrees. Over a quad's it is 13, on top of a slope that already takes most of what it
 * can stand: with its front wheels on a 1-in-2 ramp the official quad stood at 37 to 39 degrees with
 * its brakes on, and it tips over by itself at 38.
 *
 * <p>This is {@link AntiRoll} from front to back, for a whole axle at a time: load moves from the axle
 * that is out to the one that is down, as much from the one as to the other. The vehicle weighs what
 * it weighed, and nothing is done to it in the air, in a wheelie or on its nose, where only one axle
 * touches the ground.
 */
final class AxleLevel {
 private AxleLevel() {}
 /**
  * How many times the springs' own levelling torque has to exceed what gravity tips a leaning body
  * with, before a vehicle counts as long enough. The quad stands at 3.4 and gets all it can have, a
  * second set of springs' worth. A car, truck or bus stands at 9 and more and gets exactly nothing.
  */
 static final double RATIO = 7;
 private static final double SAME_AXLE = 1e-3;
 /**
  * The stiffness for a vehicle's own shape, 0 to 1 of its springs' own, and 0 for anything that
  * doesn't stand on two axles with a pair of wheels on at least one: a bike leans and rears as it did.
  * @param x,z each wheel's place from the center of mass, sideways and lengthways
  * @param share,springMultiplier each wheel's part of the weight and its spring's multiplier
  * @param height the center of mass above each wheel's contact
  */
 static double stiffness(double[] x, double[] z, double[] share, double[] springMultiplier, double[] height, double suspensionTravel) {
  double[] ends = ends(z);
  if (ends == null || !paired(x, z)) return 0;
  double tipping = 0, springs = 0;
  for (int i = 0; i < z.length; i++) {
   tipping += share[i] * height[i];
   springs += share[i] * springMultiplier[i] * z[i] * z[i] / (suspensionTravel * .5);
  }
  if (!(tipping > 0 && springs > 0) || !Double.isFinite(springs) || !Double.isFinite(tipping)) return 0;
  return Math.max(0, Math.min(1, (RATIO * tipping - springs) / springs));
 }
 /**
  * The load on every hit once the axles are coupled. Same length and total as {@code normal}, never
  * below zero, and {@code normal} itself when nothing moves.
  * @param wheel which wheel each hit belongs to
  * @param compression,normal each hit's spring compression and load
  * @param rate each wheel's spring rate
  */
 static double[] level(double[] z, int[] wheel, double[] compression, double[] normal, double[] rate, double stiffness) {
  double[] ends = stiffness > 0 ? ends(z) : null;
  if (ends == null) return normal;
  double[] down = new double[2], load = new double[2];
  int[] hits = new int[2];
  for (int i = 0; i < wheel.length; i++) {
   int end = end(z[wheel[i]], ends);
   down[end] += compression[i]; load[end] += normal[i]; hits[end]++;
  }
  if (hits[0] == 0 || hits[1] == 0) return normal;
  // The springs turn the body back with `turning` for every radian; the same again, times the
  // stiffness, as a pair of forces at the two axles.
  double turning = 0, length = ends[1] - ends[0];
  for (int i = 0; i < z.length; i++) turning += rate[i] * z[i] * z[i];
  double moved = stiffness * turning * (down[1] / hits[1] - down[0] / hits[0]) / (length * length);
  if (!Double.isFinite(moved) || moved == 0) return normal;
  int to = moved > 0 ? 1 : 0, from = 1 - to;
  moved = Math.min(Math.abs(moved), load[from]);
  if (!(moved > 0)) return normal;
  double[] next = normal.clone();
  for (int i = 0; i < next.length; i++) {
   if (end(z[wheel[i]], ends) == from) next[i] = Math.max(0, normal[i] * (1 - moved / load[from]));
   else next[i] = normal[i] + moved * (load[to] > 0 ? normal[i] / load[to] : 1.0 / hits[to]);
  }
  return next;
 }
 private static int end(double z, double[] ends) { return Math.abs(z - ends[0]) <= SAME_AXLE ? 0 : 1; }
 /** Where the two axles are, rear first, or {@code null} unless there are exactly two, one on each side of the center of mass. */
 private static double[] ends(double[] z) {
  if (z.length < 2) return null;
  double rear = java.util.Arrays.stream(z).min().getAsDouble(), front = java.util.Arrays.stream(z).max().getAsDouble();
  if (!(rear < 0 && front > 0)) return null;
  for (double at : z) if (at - rear > SAME_AXLE && front - at > SAME_AXLE) return null;
  return new double[]{rear, front};
 }
 private static boolean paired(double[] x, double[] z) {
  for (int i = 0; i < z.length; i++) for (int j = 0; j < i; j++) if (Math.abs(z[i] - z[j]) <= SAME_AXLE && x[i] * x[j] < 0) return true;
  return false;
 }
}
