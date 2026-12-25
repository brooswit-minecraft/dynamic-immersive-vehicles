package io.github.brooswitminecraft.div;
import org.joml.Vector3d;
/**
 * What a rider does with their weight on a vehicle too narrow to stay up by itself: a bike banks
 * into its turn, and an ATV or trike resists being tipped out of one. Worked out from where the
 * vehicle's own wheels stand and how high its center of mass is, never from which vehicle it is.
 *
 * <p>The tires push a turning vehicle sideways at the ground, below its center of mass, so every
 * turn also tries to roll it outward. Its wheels stand against that with
 * {@code margin / height} (the sideways distance from the center of mass to the edge of the area
 * between the wheels, over the height of the center of mass): the sideways acceleration, in g,
 * that lifts the inner wheels. A car's tires slide long before that. A bike has no margin at all.
 *
 * <ul>
 * <li>{@link #STABLE} and wider, every ordinary car: {@link #help} is exactly 0, nothing is added.
 * <li>Narrower, on more than one track: that share of the tires' own tipping moment is taken back,
 * and the roll is damped. Neutral: with no side force there is no torque, so it never lifts a
 * vehicle, straightens it on a side slope or tips it the other way.
 * <li>All wheels on one line: the whole moment is taken back, and the bike is steered to the lean
 * at which gravity and the turn balance.
 * </ul>
 *
 * <p>Roll only, around the vehicle's own length: wheelies and pitch are left alone. Nothing at all
 * without a rider or without a wheel carrying weight, and past {@link #FADE_START_DEGREES} it lets
 * go, so a vehicle that is falling over does fall.
 */
final class RollStability {
 private RollStability() {}
 /** {@code margin / height} from which a vehicle needs no help. */
 static final double STABLE = .75;
 /** {@code margin / height} at and under which it gets all of it. */
 static final double NARROW = .35;
 /** The steepest lean a bike is steered to, and how much of the lean at which its own body would
  * touch the ground it may use. The smaller of the two counts. */
 static final double MAX_BANK_DEGREES = 35, BANK_CLEARANCE = .8;
 static final double FADE_START_DEGREES = 50, FADE_END_DEGREES = 70;
 /** How fast a bike goes to its lean, and how hard a narrow vehicle's roll is damped (rad/s). */
 static final double BANK_RATE = 5, ROLL_DAMPING_RATE = 4;
 /** How the wheels hold the vehicle up sideways. {@code help} is 0 (none) to 1, {@code maxBank}
  * the steepest lean (radians) a one-line vehicle is steered to. */
 record Support(double margin, double height, boolean inline, double help, double maxBank) {
  static final Support NONE = new Support(0, 0, false, 0, 0);
 }
 /**
  * {@code x}/{@code z} are the wheels' places and {@code contactY} the height of their contact
  * points, all relative to the center of mass (so {@code contactY} is negative). The margin is the
  * wider side's: a car that has lost a wheel is a broken car, not a narrow vehicle.
  * {@code bodyHalfWidth} and {@code bodyBottomY} are the solid body's.
  */
 static Support support(double[] x, double[] contactY, double[] z, double bodyHalfWidth, double bodyBottomY) {
  int n = x.length;
  if (n < 2) return Support.NONE;
  double height = 0, left = 0, right = 0;
  boolean between = false;
  for (int i = 0; i < n; i++) {
   height -= contactY[i] / n;
   for (int j = 0; j < n; j++) {
    // Every line between a wheel ahead of the center of mass and one behind it: where it passes
    // the center of mass sideways. The outermost ones are the edges of the area they enclose.
    if (!(z[i] >= 0 && z[j] < 0)) continue;
    double beside = x[i] + (x[j] - x[i]) * z[i] / (z[i] - z[j]);
    left = Math.min(left, beside);
    right = Math.max(right, beside);
    between = true;
   }
  }
  if (!between || !(height > 0)) return Support.NONE;
  if (WheelLoadDistribution.onOneLine(x, z)) {
   double scrape = Math.atan2(Math.max(0, bodyBottomY + height), bodyHalfWidth);
   return new Support(0, height, true, 1, Math.min(Math.toRadians(MAX_BANK_DEGREES), BANK_CLEARANCE * scrape));
  }
  double margin = Math.max(right, -left);
  double help = Math.clamp((STABLE - margin / height) / (STABLE - NARROW), 0, 1);
  return new Support(margin, height, false, help, 0);
 }
 /**
  * The torque around {@code forward}, in N*m.
  *
  * @param forward the vehicle's unit forward axis, {@code up} its unit up axis, both in world space
  * @param sideMoment the moment around {@code forward} of this tick's sideways tire forces
  * @param rollInertia the vehicle's moment of inertia around {@code forward}
  * @param forwardSpeed its speed along {@code forward}, negative in reverse
  */
 static double torque(Support support, Vector3d forward, Vector3d up, Vector3d angularVelocity, double forwardSpeed,
     double sideMoment, double mass, double gravity, double rollInertia, boolean occupied, double wheelLoad) {
  if (support.help() <= 0 || !occupied || !(wheelLoad > 0)) return 0;
  double lean = angleAround(forward, up, new Vector3d(0, 1, 0));
  double fade = 1 - Math.clamp((Math.toDegrees(Math.abs(lean)) - FADE_START_DEGREES) / (FADE_END_DEGREES - FADE_START_DEGREES), 0, 1);
  if (!(fade > 0)) return 0;
  double rollRate = angularVelocity.dot(forward);
  double steadying;
  if (support.inline()) {
   // Toward the turn's center, whichever way it drives: turning rate x velocity.
   Vector3d turn = new Vector3d(0, angularVelocity.y, 0).cross(new Vector3d(forward).mul(forwardSpeed));
   double most = gravity * Math.tan(support.maxBank());
   if (turn.length() > most) turn.normalize(most);
   double error = angleAround(forward, up, turn.add(0, gravity, 0));
   steadying = rollInertia * BANK_RATE * (BANK_RATE * error - 2 * rollRate);
  } else {
   steadying = -rollInertia * ROLL_DAMPING_RATE * rollRate;
  }
  // Each part no more than the vehicle's whole weight could do at the height of its center of mass.
  double limit = mass * gravity * support.height();
  double torque = (Math.clamp(steadying, -limit, limit) - Math.clamp(sideMoment, -limit, limit)) * support.help() * fade;
  return Double.isFinite(torque) ? torque : 0;
 }
 /** The turn around {@code axis} that brings {@code from} closest to {@code to}, in radians. */
 private static double angleAround(Vector3d axis, Vector3d from, Vector3d to) {
  Vector3d flat = new Vector3d(to).fma(-to.dot(axis), axis);
  return Math.atan2(new Vector3d(from).cross(flat).dot(axis), from.dot(flat));
 }
}
