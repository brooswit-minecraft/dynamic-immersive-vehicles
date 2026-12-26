package io.github.brooswitminecraft.div;
import org.joml.Vector3d;
import java.util.Arrays;
/**
 * The ground right under each wheel, and the way it pushes that wheel.
 *
 * <p>One slope for the whole vehicle is right on a ramp and on the flat, and wrong in between. Where
 * a ramp starts, the front wheels climb and the rear ones still stand on level ground. Level ground
 * pushes straight up, never back, so only the load on the front wheels holds the vehicle back
 * there. The plane through all the contacts says something else: nothing at first, and just before
 * the rear wheels arrive the full slope for all of them.
 *
 * <p>So the slope is measured at each wheel, between the ground half a block ahead of it and half a
 * block behind it, along the way the vehicle points. Over that one block a staircase of slabs reads
 * as the slope it is, wherever on a step the wheel stands. It also gives back exactly the height
 * that the wheel climbs: a slope that pulls over one block pulls as much as the step costs.
 *
 * <p>Where the ground can't be read, at a wall, a drop or a step no wheel climbs, a wheel falls back
 * to the plane through all contacts.
 */
final class WheelRoad {
 /** How far ahead of a wheel and behind it the ground is read, in blocks. */
 static final double REACH = .5;
 /** The most the ground may be higher or lower there and still be road: a slab, and a bit. More is a
  * wall in front of a parked car, or a ledge. Neither may push it or pull it. */
 static final double STEP = .6;
 /** How much of the difference to the newest measurement one tick takes over. A step comes into
  * reach all at once; a car that stands right there may not start to shake. */
 static final double FOLLOW = .4;
 /** The most a wheel's ground may stand off the body, as an angle: 30 degrees, like the vehicle's. */
 static final double MOST = Math.acos(HillForce.MIN_IN_LINE);
 private double[] slopes = {};

 /** The rise per block between the ground heights {@code ahead} and {@code behind} a wheel. NaN when
  * either is. */
 static double slope(double ahead, double behind) { return (ahead - behind) / (2 * REACH); }

 /**
  * Takes in this tick's measurements.
  * @param wheels how many wheels the vehicle has
  * @param on which of them touch
  * @param measured the slope at each of those, or NaN
  * @param whole the slope of the plane through all contacts
  * @return the slope each of those stands on
  */
 double[] follow(int wheels, int[] on, double[] measured, double whole) {
  double[] next = new double[wheels], now = new double[on.length];
  Arrays.fill(next, Double.NaN);
  for (int i = 0; i < on.length; i++) {
   double to = Double.isFinite(measured[i]) ? measured[i] : whole;
   double last = on[i] < slopes.length ? slopes[on[i]] : Double.NaN;
   next[on[i]] = now[i] = Double.isNaN(last) ? to : last + (to - last) * FOLLOW;
  }
  slopes = next;
  return now;
 }
 /**
  * How much steeper a vehicle stands than the road under its hindmost end, seen the way it drives, as
  * an angle: a ramp's whole slope just before the rear wheels reach it. Zero on the flat and on an
  * even slope, and over a crest, where it stands less steep than that road.
  * @param wheelZ where each of the vehicle's wheels is along it, from its center of mass
  * @param whole the slope of the plane through all contacts
  * @param way 1 to drive forward, -1 in reverse
  */
 double astride(double[] wheelZ, double whole, double way) {
  double sum = 0;
  int wheels = 0;
  for (int i = 0; i < Math.min(wheelZ.length, slopes.length); i++)
   if (wheelZ[i] * way < 0 && !Double.isNaN(slopes[i])) { sum += slopes[i]; wheels++; }
  return wheels > 0 ? Math.max(0, Math.atan(whole * way) - Math.atan(sum / wheels * way)) : 0;
 }
 /** Off the road: the next contacts start afresh. */
 void forget() { slopes = new double[0]; }

 /**
  * The way ground that rises by {@code slope} per block along {@code forward} pushes a wheel, as a
  * unit vector. Springs push along the body's own {@code up}: a truck whose nose stands 4 degrees up
  * on a flat road would so be pushed backwards with a fourteenth of its weight, all the time. A road
  * only pushes straight out of itself. How the body leans sideways stays in it: bikes turn on that.
  */
 static Vector3d push(Vector3d up, Vector3d forward, double slope) {
  double heading = Math.hypot(forward.x, forward.z);
  if (!(heading > 1e-3) || !Double.isFinite(slope)) return new Vector3d(up);
  double fx = forward.x / heading, fz = forward.z / heading, back = -(up.x * fx + up.z * fz);
  double body = Math.atan2(back, up.y), at = Math.max(body - MOST, Math.min(body + MOST, Math.atan(slope)));
  var road = new Vector3d(fx * Math.cos(at), Math.sin(at), fz * Math.cos(at));
  return new Vector3d(up).fma(-up.dot(road), road).normalize();
 }
 /** The way a wheel that points along {@code forward} rolls on ground that pushes along {@code push}. */
 static Vector3d rolls(Vector3d forward, Vector3d push) {
  var along = new Vector3d(forward).fma(-forward.dot(push), push);
  return along.length() > 1e-3 ? along.normalize() : new Vector3d(forward);
 }
 /** What all of it pulls back, as a share of the load, like the sine of one slope: each wheel's
  * slope by what that wheel carries. */
 static double grade(double[] slopes, double[] loads) {
  double pull = 0, load = 0;
  for (int i = 0; i < slopes.length; i++) {
   pull += loads[i] * slopes[i] / Math.sqrt(1 + slopes[i] * slopes[i]);
   load += loads[i];
  }
  return load > 0 ? pull / load : 0;
 }
 /** The way all wheels together are pushed: {@code up} when none carries anything. */
 static Vector3d together(Vector3d[] push, double[] loads, Vector3d up) {
  var sum = new Vector3d();
  for (int i = 0; i < push.length; i++) sum.fma(loads[i], push[i]);
  return sum.length() > 1e-6 ? sum.normalize() : new Vector3d(up);
 }
}
