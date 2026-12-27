package io.github.brooswitminecraft.div;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * The geometry an aircraft's landing gear needs and a car's wheels don't, on plain numbers so it
 * can be tested without a game. An aircraft or helicopter stands on its wheels, treads or skids
 * through the same suspension and tire step a ground vehicle uses ({@code Body.stepGround}).
 *
 * <p>Coordinates are the vehicle's own: x to its left, y up, z forward.
 */
final class LandingGear {
 private LandingGear() {}
 /** The most a gear leg may lean over, along the aircraft, and still push straight away from the ground. */
 static final double MAX_LEAN = Math.toRadians(35);

 /**
  * How far the gear's own upright leans from the airframe's, along the aircraft: the angle that turns
  * the airframe's up into straight away from the ground, about the axis to its left.
  *
  * <p>A car sits level on its wheels, so its suspension can push along the body's own up. An
  * aircraft doesn't: a taildragger stands with its nose well up on flat ground, and pushing along
  * its own up there drives it backwards with g times that angle, engines off. A wheel is round, so
  * whichever way the airframe pitches it still pushes straight away from the ground. Sideways it
  * can't, so a bank stays the airframe's own.
  *
  * @param up straight away from the ground, in the aircraft's own directions
  */
 static double lean(Vector3d up) {
  double lean = Math.atan2(up.z, up.y);
  return Double.isFinite(lean) ? Math.max(-MAX_LEAN, Math.min(MAX_LEAN, lean)) : 0;
 }

 /** How far inside the gear's own length an aircraft's weight has to sit, as a share of that length.
  * Each leg's spring is as stiff as the weight it carries at rest, so a nose wheel that carried only
  * a seventh of it gave way under the propeller's pull or the brakes: the nose dug in and the
  * aircraft went over it. With a third of the weight on it, it holds both. */
 static final double BALANCE_MARGIN = 1.0 / 3;

 /**
  * Where the collision box has to end, fore and aft, so that the aircraft balances on its gear.
  *
  * <p>The physics engine puts a body's weight in the middle of its box, and can't be told otherwise.
  * An airframe with a long thin tail has its middle far behind its cabin, engine and rotor, and
  * often behind its rear skids too, so it would sit back on its tail and wander off. IV's own
  * vehicles stand level on the same gear. The far end of the box is drawn in just enough to bring its
  * middle over the gear; a box whose middle is over the gear already keeps both its ends.
  *
  * @param z each installed gear's position along the vehicle, folded away or not
  * @return the rear and front end to build; the ones given without gear at two places along the hull
  */
 static double[] balanced(double[] z, double minZ, double maxZ) {
  double front = Double.NEGATIVE_INFINITY, rear = Double.POSITIVE_INFINITY;
  for (double place : z) { front = Math.max(front, place); rear = Math.min(rear, place); }
  double span = front - rear;
  if (!(span > 0.25) || !Double.isFinite(span)) return new double[] {minZ, maxZ};
  double middle = (minZ + maxZ) / 2;
  double wanted = Math.max(rear + BALANCE_MARGIN * span, Math.min(front - BALANCE_MARGIN * span, middle));
  double half = Math.min(maxZ - wanted, wanted - minZ);
  // Gear out beyond an end of the hull can't be balanced on by drawing the other end in.
  if (wanted == middle || half < span / 4) return new double[] {minZ, maxZ};
  return new double[] {wanted - half, wanted + half};
 }

 /** What the end of the hull that {@link #balanced} leaves out weighs, as a share of the whole
  * vehicle: enough to push the rest of it about when it hits something, too little to move the
  * vehicle's weight off its gear. */
 static final double END_SHARE = 0.02;
 /** Where the weight of a vehicle with such an end is, from the middle of its main box, and its
  * moments of inertia around that place. */
 record Whole(Vector3d middle, Vector3d inertia) {}
 /**
  * The main box and the end held to it, as the one body they move as. What the tires have to hold
  * against is worked out before the engine's step, and the end is light but far out: left out, a
  * parked helicopter seemed to tip a little every tick, and its brakes kept it creeping forward.
  *
  * @param half the main box's half sizes
  * @param endMiddle the end's middle, from the main box's middle
  * @param endHalf the end's half sizes
  */
 static Whole withEnd(double mass, Vector3dc half, Vector3dc endMiddle, Vector3dc endHalf) {
  double end = mass * END_SHARE, main = mass - end;
  Vector3d middle = new Vector3d(endMiddle).mul(END_SHARE);
  Vector3d inertia = boxInertia(main, half).add(boxInertia(end, endHalf))
    .add(offCenter(main, middle)).add(offCenter(end, new Vector3d(endMiddle).sub(middle)));
  return new Whole(middle, inertia);
 }
 private static Vector3d boxInertia(double mass, Vector3dc h) {
  return new Vector3d(h.y() * h.y() + h.z() * h.z(), h.x() * h.x() + h.z() * h.z(), h.x() * h.x() + h.y() * h.y()).mul(mass / 3);
 }
 private static Vector3d offCenter(double mass, Vector3dc d) {
  return new Vector3d(d.y() * d.y() + d.z() * d.z(), d.x() * d.x() + d.z() * d.z(), d.x() * d.x() + d.y() * d.y()).mul(mass);
 }
 /** An end shorter than this many blocks isn't worth a box of its own. */
 static final double MIN_END = 0.05;

 /**
  * The solid shape of the end of the hull that {@link #balanced} leaves out, so that a long tail
  * still hits what is in its way. As wide, low and high as the hull's own boxes are in that stretch.
  *
  * @param boxes the hull's own boxes, each as least x, y, z and greatest x, y, z
  * @param hull the whole hull, in the same order; the result never reaches out of it
  * @param ends the rear and front end {@link #balanced} gave
  * @return that end in the same order, or null when nothing solid was left out
  */
 static double[] leftOutEnd(Iterable<double[]> boxes, double[] hull, double[] ends) {
  boolean tail = ends[0] - hull[2] >= hull[5] - ends[1];
  double from = tail ? hull[2] : ends[1], to = tail ? ends[0] : hull[5];
  if (!(to - from >= MIN_END)) return null;
  double[] end = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, from, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, to};
  for (double[] box : boxes) {
   if (!(box[2] < to && box[5] > from)) continue;
   for (int i = 0; i < 2; i++) {
    end[i] = Math.min(end[i], Math.max(box[i], hull[i]));
    end[i + 3] = Math.max(end[i + 3], Math.min(box[i + 3], hull[i + 3]));
   }
  }
  return end[3] > end[0] && end[4] > end[1] ? end : null;
 }

 /**
  * Whether gear has folded up from where it is mounted by more than its own radius, which is more
  * than suspension moves it. The collision box doesn't stand clear of such gear: the aircraft lies
  * on its belly.
  */
 static boolean foldedAway(double y, double mountedY, double height) { return y - mountedY > height / 2; }

 /** The collision box always keeps at least this share of the hull's own height. */
 static final double MIN_HULL_SHARE = 0.25;

 /**
  * How low the hull's collision box may reach so that the aircraft stands on its gear and not on
  * the box. The box is flat, while an airframe usually rises toward the tail (a taildragger's
  * whole fuselage does), so a flat underside at the airframe's lowest point would touch the ground
  * at one end long before the gear carries anything.
  *
  * @param z each gear's position along the vehicle
  * @param contactY the height of each gear's lowest point
  * @param clearance room the gear needs to be pushed up by before the hull may touch
  * @return the underside to build, never below {@code minY}; {@code minY} itself without gear
  */
 static double underside(double[] z, double[] contactY, double minZ, double maxZ, double minY, double maxY, double clearance) {
  int n = z.length;
  if (n == 0) return minY;
  int front = 0, rear = 0;
  for (int i = 1; i < n; i++) {
   if (z[i] > z[front] || z[i] == z[front] && contactY[i] < contactY[front]) front = i;
   if (z[i] < z[rear] || z[i] == z[rear] && contactY[i] < contactY[rear]) rear = i;
  }
  double span = z[front] - z[rear];
  // Gear in one place along the vehicle gives no ground line to extend; take it as level.
  double slope = span > 0.25 ? (contactY[front] - contactY[rear]) / span : 0;
  double lowest = span > 0.25 ? contactY[rear] : Math.min(contactY[front], contactY[rear]);
  double atRearEnd = lowest + slope * (minZ - z[rear]), atFrontEnd = lowest + slope * (maxZ - z[rear]);
  double needed = Math.max(atRearEnd, atFrontEnd) + clearance;
  double highest = maxY - MIN_HULL_SHARE * (maxY - minY);
  double result = Math.max(minY, Math.min(needed, highest));
  return Double.isFinite(result) ? result : minY;
 }

 /**
  * Which way each steered gear turns with the rudder: 1 for a nose wheel, -1 for a tail wheel,
  * which has to swing the other way for the aircraft to turn the same way. The rest get 1.
  */
 static double[] steerSigns(double[] z, boolean[] steers) {
  double fixed = 0, all = 0;
  int fixedCount = 0;
  for (int i = 0; i < z.length; i++) {
   all += z[i];
   if (!steers[i]) { fixed += z[i]; fixedCount++; }
  }
  double pivot = fixedCount > 0 ? fixed / fixedCount : z.length > 0 ? all / z.length : 0;
  double[] signs = new double[z.length];
  for (int i = 0; i < z.length; i++) signs[i] = steers[i] && z[i] < pivot ? -1 : 1;
  return signs;
 }
}
