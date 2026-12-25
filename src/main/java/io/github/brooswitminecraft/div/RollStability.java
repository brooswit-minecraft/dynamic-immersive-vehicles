package io.github.brooswitminecraft.div;
import java.util.Set;
import org.joml.Vector3d;
/**
 * What a rider does with their weight on a vehicle too narrow to stay up by itself: a bike banks
 * into its turn, and an ATV or trike resists being tipped out of one. Worked out from where the
 * vehicle's own wheels stand and how high its center of mass is, never from which vehicle it is. Those two are
 * {@link PhysicsGroups#SINGLE_TRACK} and {@link PhysicsGroups#NARROW_TRACK}.
 *
 * <p>The tires push a turning vehicle sideways at the ground, below its center of mass, so every
 * turn also tries to roll it outward. Its wheels stand against that with
 * {@code margin / height} (the sideways distance from the center of mass to the edge of the area
 * between the wheels, over the height of the center of mass): the sideways acceleration, in g,
 * that lifts the inner wheels. The tires of a low, wide car slide before that. A bike has no margin
 * at all.
 *
 * <ul>
 * <li>{@link #WIDE} and wider: nothing is ever added.
 * <li>Narrower, on more than one track: the wheels do as much as they can by themselves, up to
 * {@link #WHEELS_HOLD} of what lifts the inner ones. Leaning on soft springs brings the center of
 * mass closer to the outer wheels, so that share shrinks with the lean. Only what the tires' tipping
 * moment has beyond it is taken back, and the roll damped as far as that is so. So the help grades itself: none in
 * an easy turn, more the narrower the vehicle and the harder the turn. Neutral: with no side force
 * there is no torque, so it never lifts a vehicle or tips it the other way.
 * <li>All wheels on one line: the wheels hold nothing, so the whole moment is taken back, and the
 * bike is steered to the lean at which gravity and the turn balance.
 * </ul>
 *
 * <p>Roll only, around the vehicle's own length: wheelies and pitch are left alone. Nothing at all
 * without a rider or without a wheel carrying weight, and past {@link #FADE_START_DEGREES} it lets
 * go, so a vehicle that is falling over does fall.
 */
final class RollStability {
 private RollStability() {}
 /** How much of the moment that lifts the inner wheels a vehicle is left to hold by itself. The
  * rest is what keeps them on the ground while its springs settle into the turn. */
 static final double WHEELS_HOLD = .8;
 /** {@code margin / height} from which a vehicle's own wheels hold all that tires with a grip of 1,
  * the default, can do. */
 static final double WIDE = 1 / WHEELS_HOLD;
 /** The steepest lean a bike is steered to, and how much of the lean at which its own body would
  * touch the ground it may use. The smaller of the two counts. */
 static final double MAX_BANK_DEGREES = 35, BANK_CLEARANCE = .8;
 static final double FADE_START_DEGREES = 50, FADE_END_DEGREES = 70;
 /** How fast a bike goes to its lean, and how hard a narrow vehicle's roll is damped (rad/s). */
 static final double BANK_RATE = 5, ROLL_DAMPING_RATE = 4;
 /** How the wheels hold the vehicle up sideways. {@code narrow} is whether it is helped at all,
  * {@code maxBank} the steepest lean (radians) it is steered to where it banks. */
 record Support(double margin, double height, boolean inline, boolean narrow, double maxBank) {
  static final Support NONE = new Support(0, 0, false, false, 0);
  /** The {@link PhysicsGroups} this geometry puts the vehicle in. */
  Set<String> groups() {
   return inline ? Set.of(PhysicsGroups.SINGLE_TRACK) : narrow ? Set.of(PhysicsGroups.NARROW_TRACK) : Set.of();
  }
  /**
   * The same wheels with the help its groups call for. One help or the other, never both:
   * {@code single_track} comes first.
   */
  Support in(Set<String> groups) {
   if (height <= 0) return NONE;
   boolean banks = groups.contains(PhysicsGroups.SINGLE_TRACK);
   return new Support(margin, height, banks, banks || groups.contains(PhysicsGroups.NARROW_TRACK), maxBank);
  }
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
  double scrape = Math.atan2(Math.max(0, bodyBottomY + height), bodyHalfWidth);
  double maxBank = Math.min(Math.toRadians(MAX_BANK_DEGREES), BANK_CLEARANCE * scrape);
  if (WheelLoadDistribution.onOneLine(x, z)) return new Support(0, height, true, true, maxBank);
  double margin = Math.max(right, -left);
  return new Support(margin, height, false, margin < WIDE * height, maxBank);
 }
 /**
  * The torque around {@code forward}, in N*m.
  *
  * @param forward the vehicle's unit forward axis, {@code up} its unit up axis, both in world space
  * @param sideMoment the moment around {@code forward} of this tick's tire forces ({@link #tireMoment})
  * @param rollInertia the vehicle's moment of inertia around {@code forward}
  * @param wheelLoad the weight its wheels carry this tick, in N
  * @param forwardSpeed its speed along {@code forward}, negative in reverse
  */
 static double torque(Support support, Vector3d forward, Vector3d up, Vector3d angularVelocity, double forwardSpeed,
     double sideMoment, double mass, double gravity, double rollInertia, boolean occupied, double wheelLoad) {
  if (!support.narrow() || !occupied || !(wheelLoad > 0)) return 0;
  double lean = angleAround(forward, up, new Vector3d(0, 1, 0));
  double fade = 1 - Math.clamp((Math.toDegrees(Math.abs(lean)) - FADE_START_DEGREES) / (FADE_END_DEGREES - FADE_START_DEGREES), 0, 1);
  if (!(fade > 0)) return 0;
  double rollRate = angularVelocity.dot(forward);
  double steadying, excess = sideMoment;
  if (support.inline()) {
   // Toward the turn's center, whichever way it drives: turning rate x velocity.
   Vector3d turn = new Vector3d(0, angularVelocity.y, 0).cross(new Vector3d(forward).mul(forwardSpeed));
   double most = gravity * Math.tan(support.maxBank());
   if (turn.length() > most) turn.normalize(most);
   double error = angleAround(forward, up, turn.add(0, gravity, 0));
   steadying = rollInertia * BANK_RATE * (BANK_RATE * error - 2 * rollRate);
  } else {
   // How far it already leans the way its tires push it, and what is left of its margin there.
   double tipped = Math.max(0, -lean * Math.signum(sideMoment));
   double arm = Math.max(0, support.margin() * Math.cos(tipped) - support.height() * Math.sin(tipped));
   double beyond = Math.abs(sideMoment) - WHEELS_HOLD * arm * wheelLoad;
   if (!(beyond > 0)) return 0;
   excess = Math.copySign(beyond, sideMoment);
   steadying = -rollInertia * ROLL_DAMPING_RATE * rollRate * beyond / Math.abs(sideMoment);
  }
  // Each part no more than the vehicle's whole weight could do at the height of its center of mass.
  double limit = mass * gravity * support.height();
  double torque = (Math.clamp(steadying, -limit, limit) - Math.clamp(excess, -limit, limit)) * fade;
  return Double.isFinite(torque) ? torque : 0;
 }
 /**
  * What one tire's grip does to the roll: its moment around {@code forward} for a contact at
  * {@code point} from the center of mass. Both directions of it count: a steered wheel that drives or
  * brakes also pushes the vehicle sideways.
  */
 static double tireMoment(Vector3d forward, Vector3d point, Vector3d wheelForward, double longitudinal, Vector3d wheelRight, double lateral) {
  return new Vector3d(point).cross(new Vector3d(wheelForward).mul(longitudinal).fma(lateral, wheelRight)).dot(forward);
 }
 /** The turn around {@code axis} that brings {@code from} closest to {@code to}, in radians. */
 private static double angleAround(Vector3d axis, Vector3d from, Vector3d to) {
  Vector3d flat = new Vector3d(to).fma(-to.dot(axis), axis);
  return Math.atan2(new Vector3d(from).cross(flat).dot(axis), from.dot(flat));
 }
}
