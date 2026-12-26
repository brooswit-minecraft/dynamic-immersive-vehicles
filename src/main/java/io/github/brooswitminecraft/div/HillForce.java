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
 * <p>So on a slope, and only there, a vehicle may also carry its own weight up, with no more to
 * spare than it has on the flat ({@link #SPARE}). On a slope of up to 1 in 4 one that is light
 * enough for the defaults (about 2 tonnes to drive, 3 to brake) gets exactly the defaults. A slope
 * of 1 in 2 takes nearly half of any vehicle's weight, so there a car gets more too. Like {@link TipSafeForce} this is for defaults
 * only: a force somebody configured is used as it is.
 */
final class HillForce {
 private HillForce() {}
 /** The most force a climb of up to 1 in 4 (.24) may use, as a share of the weight: what that ramp
  * takes and {@link #SPARE}. */
 static final double MAX_CLIMB = .35;
 /** What a climb may use beyond what the slope itself takes, as a share of the weight: about as much
  * as a truck has left over on the flat. */
 static final double SPARE = .11;
 /** The most force any climb may use, as a share of the weight: a 1-in-2 slope, a staircase of slabs,
  * takes .45 of it. Immersive Vehicles climbs that by itself. Steeper ground gets no more. */
 static final double STEEPEST = .56;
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
  return Math.max(base, Math.min(base + pull, Math.min(weight * STEEPEST, Math.max(weight * MAX_CLIMB, pull + weight * SPARE))));
 }
 /** Either way along the slope: brakes hold a vehicle that points up as well as one that points down.
  * {@code pull} is what the slope takes, in newtons, from everything these brakes have to hold. */
 static double brake(double base, double pull) {
  return Math.max(base, HOLD * Math.abs(pull));
 }
 /** What is left of a slope's pull on a trailer once its own brakes, {@code brakes} newtons, have
  * taken theirs: the truck has to hold that. */
 static double unheld(double pull, double brakes) {
  return Math.copySign(Math.max(0, Math.abs(pull) - Math.max(0, brakes)), pull);
 }
 /** The same for {@code brakes} that act along the way the trailer's own wheels roll, in the world:
  * only the part of them along the truck's {@code forward} takes any of that pull. */
 static double unheld(double pull, Vector3d brakes, Vector3d forward) {
  return unheld(pull, Math.abs(brakes.dot(forward)));
 }
 /** How far the body may stand off the road, as a cosine (30 degrees), and still be driving on it. */
 static final double MIN_IN_LINE = .866;
 /** What one tick's contacts tell about the ground: how much it rises per block to the world's east
  * ({@code x}) and south ({@code z}). A bike's wheels tell that only along the bike, and then
  * {@code whole} is false and this is that part of it. */
 record Ground(double x, double z, boolean whole) {}
 /** How far a line of wheels may stand off the way the vehicle points, sideways for each block
  * along it. More, and the way a road leans sideways reads as a climb. */
 static final double IN_LINE = .05;
 /**
  * The slope of the ground under a vehicle, measured between the points where its wheels touch,
  * never from how the body sits on its springs: a truck that lifts its nose under power on a flat
  * road is still on a flat road.
  *
  * @param contacts where the wheels touch, in world directions from any one origin
  * @param forward the way the vehicle points, in the world
  * @return null when the contacts can't tell: one axle, none, or only two wheels across from each
  * other corner to corner, where a climb and a sideways lean look the same
  */
 static Ground ground(List<Vector3d> contacts, Vector3d forward) {
  double heading = Math.hypot(forward.x, forward.z);
  if (contacts.size() < 2 || !(heading > 1e-3)) return null;
  double fx = forward.x / heading, fz = forward.z / heading, n = contacts.size();
  double meanAlong = 0, meanAcross = 0, meanY = 0, low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
  for (var c : contacts) {
   double along = c.x * fx + c.z * fz;
   meanAlong += along / n; meanAcross += (c.x * fz - c.z * fx) / n; meanY += c.y / n;
   low = Math.min(low, along); high = Math.max(high, along);
  }
  if (!(high - low >= MIN_REACH)) return null;
  // The plane that fits the contacts best, so a road that leans sideways isn't taken for a climb
  // when three of four wheels touch.
  double aa = 0, ac = 0, cc = 0, ay = 0, cy = 0;
  for (var c : contacts) {
   double a = c.x * fx + c.z * fz - meanAlong, b = c.x * fz - c.z * fx - meanAcross, y = c.y - meanY;
   aa += a * a; ac += a * b; cc += b * b; ay += a * y; cy += b * y;
  }
  double det = aa * cc - ac * ac, along, across = 0;
  boolean whole = det > .05 * aa * cc && cc > .01;
  if (whole) { along = (ay * cc - cy * ac) / det; across = (cy * aa - ay * ac) / det; }
  // All on one line. Along the vehicle, as on a bike, it is the slope of that line.
  else if (Math.abs(ac) <= IN_LINE * aa) along = ay / aa;
  else return null;
  double x = along * fx + across * fz, z = along * fz - across * fx;
  return Double.isFinite(x) && Double.isFinite(z) ? new Ground(x, z, whole) : null;
 }
 /** The slope along {@code forward} of ground that rises by {@code x} and {@code z} per block, as a
  * sine: positive uphill. */
 private static double along(double x, double z, Vector3d forward) {
  double heading = Math.hypot(forward.x, forward.z);
  if (!(heading > 1e-3)) return 0;
  double slope = (x * forward.x + z * forward.z) / heading;
  return slope / Math.sqrt(1 + slope * slope);
 }
 /** {@link #ground} along the way the vehicle points: NaN when the contacts can't tell. */
 static double grade(List<Vector3d> contacts, Vector3d forward) {
  var ground = ground(contacts, forward);
  return ground == null ? Double.NaN : along(ground.x, ground.z, forward);
 }
 /** The slope one vehicle is on, over time. Kept as the slope of the ground in the world, so it
  * stays where it is while the vehicle turns on it, also with no wheel down to measure it again. */
 static final class Tracker {
  private double x, z;
  private int unknown;
  private boolean measured;
  /** Takes in this tick's contacts. The next tick's forces use the result. */
  void update(List<Vector3d> contacts, Vector3d forward) {
   var now = ground(contacts, forward);
   double toX = 0, toZ = 0;
   if (now != null) {
    unknown = 0; measured = true;
    toX = now.x; toZ = now.z;
    if (!now.whole) {
     // A line of wheels says nothing about the slope across it. What was known of that stays, and
     // fades over about as long as a slope is remembered.
     double heading = Math.hypot(forward.x, forward.z), acrossX = forward.z / heading, acrossZ = -forward.x / heading;
     double across = (x * acrossX + z * acrossZ) * (1 - 1 / (FOLLOW * REMEMBER));
     toX += across * acrossX; toZ += across * acrossZ;
    }
   } else if (++unknown <= REMEMBER) return;
   x += (toX - x) * FOLLOW;
   z += (toZ - z) * FOLLOW;
  }
  /** Straight away from that ground, in the world: up, on the flat. */
  Vector3d up() { return new Vector3d(-x, 1, -z).normalize(); }
  /** Whether the wheels have told the slope at all, lately. */
  boolean measures() { return measured && unknown <= REMEMBER; }
  /**
   * The way the ground pushes a vehicle up through its wheels, as a unit vector.
   *
   * <p>Springs push along the body's own {@code up}. A truck whose nose stands 4 degrees up on a
   * flat road would so be pushed backwards with a fourteenth of its weight, all the time, which is
   * more than it drives with. A road only pushes straight out of itself. So, along the way the
   * vehicle points, this follows the ground that the wheels measure and not the body on its
   * springs. How the body leans sideways stays in it: bikes turn on that.
   *
   * @return {@code up} itself while the wheels can't tell the slope: in the air, over a crest for
   * long, or on one axle as in a wheelie
   */
  Vector3d support(Vector3d up, Vector3d forward) {
   double heading = Math.hypot(forward.x, forward.z);
   if (!measures() || !(heading > 1e-3)) return new Vector3d(up);
   double fx = forward.x / heading, fz = forward.z / heading;
   var road = new Vector3d(fx, x * fx + z * fz, fz).normalize();
   var support = new Vector3d(up).fma(-up.dot(road), road);
   // Wheels at both ends touch, so body and road are nearly in line. Whatever isn't, isn't driving.
   return support.length() > MIN_IN_LINE ? support.normalize() : new Vector3d(up);
  }
  /** The slope for something that points or pulls along {@code forward}: the vehicle itself, or a
   * truck that turns off in front of its trailer. Zero on the flat, exactly. */
  double grade(Vector3d forward) {
   double grade = along(x, z, forward);
   return Math.abs(grade) < FLAT ? 0 : grade;
  }
 }
}
