package io.github.brooswitminecraft.div;
import org.joml.Vector3d;

/**
 * How far a vehicle's solid hull reaches.
 *
 * A door, a boot lid or a ramp that swings out is part of the vehicle, but it isn't what the vehicle
 * is built of. Counted where it hangs, one open door makes a pickup's hull a third wider, moves its
 * centre of mass more than half a block sideways, and gives it a solid edge out there to tip over on.
 * So a moving part counts either where it is now or where its pack drew it at rest, whichever makes
 * the hull stick out less. Which of the two is the closed one is up to the pack, so neither is taken
 * for granted.
 */
final class HullReach {
 private final Vector3d min = new Vector3d(Double.POSITIVE_INFINITY), max = new Vector3d(Double.NEGATIVE_INFINITY);

 /** Takes in a box by its middle and its full width and height. */
 HullReach add(double x, double y, double z, double width, double height) {
  min.min(new Vector3d(x-width/2, y-height/2, z-width/2));
  max.max(new Vector3d(x+width/2, y+height/2, z+width/2));
  return this;
 }

 HullReach add(HullReach other) {
  min.min(other.min);
  max.max(other.max);
  return this;
 }

 /**
  * Of a moving part's two places, the one that sticks out of this hull the least. {@code now} when
  * they stick out equally far, and when this hull has no fixed part to stick out from.
  */
 HullReach lesser(HullReach now, HullReach atRest) {
  return isEmpty() || growthBy(now) <= growthBy(atRest) ? now : atRest;
 }

 /**
  * Lengthens a trailer's hull so that it lies over its axles too, when all of them are outside it.
  *
  * Some packs give a trailer solid boxes only on its drawbar, metres ahead of its wheels. Taken for
  * the whole trailer, that hull puts nearly all the weight on the truck's hook and almost none on the
  * trailer's own wheels: the truck squats and lifts its front wheels, and the drawbar lies on the road.
  * A hull that covers even one of its axles is left as its pack drew it.
  *
  * @param axles where each wheel's axle is, along the vehicle
  * @param radii each wheel's radius
  */
 HullReach overAxles(double[] axles, double[] radii) {
  if (isEmpty() || axles.length == 0) return this;
  double rear = Double.POSITIVE_INFINITY, front = Double.NEGATIVE_INFINITY;
  for (int i = 0; i < axles.length; i++) {
   if (axles[i] >= min.z && axles[i] <= max.z) return this;
   rear = Math.min(rear, axles[i] - radii[i]);
   front = Math.max(front, axles[i] + radii[i]);
  }
  min.z = Math.min(min.z, rear);
  max.z = Math.max(max.z, front);
  return this;
 }

 boolean isEmpty() { return !(min.x <= max.x); }

 /** How much longer, wider and taller this hull gets by taking in the other one, added up. */
 private double growthBy(HullReach other) {
  return Math.max(0, min.x-other.min.x) + Math.max(0, other.max.x-max.x)
   + Math.max(0, min.y-other.min.y) + Math.max(0, other.max.y-max.y)
   + Math.max(0, min.z-other.min.z) + Math.max(0, other.max.z-max.z);
 }

 Vector3d[] bounds() { return new Vector3d[]{new Vector3d(min), new Vector3d(max)}; }
}
