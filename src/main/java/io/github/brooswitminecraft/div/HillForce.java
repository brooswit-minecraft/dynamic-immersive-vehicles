package io.github.brooswitminecraft.div;
import org.joml.Vector3d;
import java.util.List;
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
 /** Slopes less steep than this (a tenth of a degree) are flat: only rounding measures them. */
 static final double FLAT = .002;
 /** Contacts have to reach at least this far apart along the vehicle to say anything about a slope. */
 static final double MIN_REACH = .5;
 /** How much of the difference to the newest measurement one tick takes over. A staircase of blocks
  * lifts one axle at a time; over about half a second that is a slope. */
 static final double FOLLOW = .2;
 /** Ticks a slope is remembered while too few wheels touch to measure it, as over a crest. */
 static final int REMEMBER = 10;

 /** The extra force that {@code pull} asks for: newtons the slope takes, against the way the vehicle
  * drives, from everything its wheels have to move; {@code weight} is all of that, in newtons. */
 static double drive(double base, double weight, double pull) {
  if (!(pull > 0)) return base;
  return Math.max(base, Math.min(base + pull, weight * MAX_CLIMB));
 }
 /** Either way along the slope: brakes hold a vehicle that points up as well as one that points down. */
 static double brake(double base, double weight, double grade) {
  return Math.max(base, HOLD * weight * Math.abs(grade));
 }
 /**
  * The slope of the ground under a vehicle along the way it points, as a sine: positive uphill.
  * Measured between the points where its wheels touch the ground, never from how the body sits on
  * its springs: a truck that lifts its nose under power on a flat road is still on a flat road.
  *
  * @param contacts where the wheels touch, in world directions from any one origin
  * @param forward the way the vehicle points, in the world
  * @return NaN when the contacts can't tell, such as one axle or none
  */
 static double grade(List<Vector3d> contacts, Vector3d forward) {
  double heading = Math.hypot(forward.x, forward.z);
  if (contacts.size() < 2 || !(heading > 1e-3)) return Double.NaN;
  double fx = forward.x / heading, fz = forward.z / heading, n = contacts.size();
  double meanAlong = 0, meanAcross = 0, meanY = 0, low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
  for (var c : contacts) {
   double along = c.x * fx + c.z * fz;
   meanAlong += along / n; meanAcross += (c.x * fz - c.z * fx) / n; meanY += c.y / n;
   low = Math.min(low, along); high = Math.max(high, along);
  }
  if (!(high - low >= MIN_REACH)) return Double.NaN;
  // The plane that fits the contacts best, so a road that leans sideways isn't taken for a climb
  // when three of four wheels touch.
  double aa = 0, ac = 0, cc = 0, ay = 0, cy = 0;
  for (var c : contacts) {
   double a = c.x * fx + c.z * fz - meanAlong, b = c.x * fz - c.z * fx - meanAcross, y = c.y - meanY;
   aa += a * a; ac += a * b; cc += b * b; ay += a * y; cy += b * y;
  }
  double det = aa * cc - ac * ac;
  // All on one line, as on a bike: the slope of that line.
  double slope = det > .05 * aa * cc && cc > .01 ? (ay * cc - cy * ac) / det : ay / aa;
  return Double.isFinite(slope) ? slope / Math.sqrt(1 + slope * slope) : Double.NaN;
 }
 /** The slope one vehicle is on, over time. */
 static final class Tracker {
  private double grade;
  private int unknown;
  private boolean measured;
  private final Vector3d heading = new Vector3d(0, 0, 1);
  /** Takes in this tick's contacts. The next tick's forces use the result. */
  void update(List<Vector3d> contacts, Vector3d forward) {
   heading.set(forward);
   double now = HillForce.grade(contacts, forward);
   if (Double.isFinite(now)) { unknown = 0; measured = true; }
   else if (++unknown <= REMEMBER) return;
   else now = 0;
   grade += (now - grade) * FOLLOW;
  }
  /** The slope as something that pulls along {@code forward} meets it, such as a truck that turns
   * off in front of its trailer. */
  double gradeAlong(Vector3d forward) { return grade() * heading.dot(forward); }
  /** Whether the wheels have told the slope at all, lately. */
  boolean measures() { return measured && unknown <= REMEMBER; }
  /** Zero on the flat, exactly. */
  double grade() { return Math.abs(grade) < FLAT ? 0 : grade; }
 }
}
