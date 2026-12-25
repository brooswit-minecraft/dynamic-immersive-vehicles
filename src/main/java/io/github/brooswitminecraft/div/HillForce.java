package io.github.brooswitminecraft.div;
/**
 * What a slope adds to the shared drive and brake defaults for a heavy vehicle.
 *
 * <p>The defaults ({@code 8000}/{@code 12000} N) are the same for every vehicle. That moves a truck
 * gently on the flat, but a slope pulls on a vehicle with a share of its weight: on a 1-in-4 ramp
 * 8000 N holds about 3 tonnes, so an 8 tonne truck slows down, stops halfway and rolls back, and
 * its brakes don't hold it there either. A real one shifts down.
 *
 * <p>So on a slope, and only there, a heavy vehicle may also carry its own weight up, to at most
 * {@link #MAX_CLIMB} of that weight. A vehicle light enough for the defaults (about 2 tonnes to
 * drive, 3 to brake) gets exactly the defaults. Like {@link TipSafeForce} this is for defaults
 * only: a force somebody configured is used as it is.
 */
final class HillForce {
 private HillForce() {}
 /** The most force a climb may use, as a share of the weight. Enough for a 1-in-4 ramp (.24) with
  * about as much left over as the truck has on the flat, not for a staircase of slabs (.45). */
 static final double MAX_CLIMB = .35;
 /** How far the brakes stay ahead of the slope. */
 static final double HOLD = 1.5;
 /** {@code weight} in newtons, of everything the wheels have to move; {@code rise} is the sine of
  * the slope in the direction the vehicle drives, negative downhill. */
 static double drive(double base, double weight, double rise) {
  if (!(rise > 0)) return base;
  return Math.max(base, Math.min(base + weight * rise, weight * MAX_CLIMB));
 }
 /** Either way along the slope: brakes hold a vehicle that points up as well as one that points down. */
 static double brake(double base, double weight, double rise) {
  return Math.max(base, HOLD * weight * Math.abs(rise));
 }
}
