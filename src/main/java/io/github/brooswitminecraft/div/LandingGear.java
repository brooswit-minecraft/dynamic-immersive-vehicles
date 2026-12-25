package io.github.brooswitminecraft.div;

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
 static double lean(org.joml.Vector3d up) {
  double lean = Math.atan2(up.z, up.y);
  return Double.isFinite(lean) ? Math.max(-MAX_LEAN, Math.min(MAX_LEAN, lean)) : 0;
 }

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
