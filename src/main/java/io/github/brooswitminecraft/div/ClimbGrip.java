package io.github.brooswitminecraft.div;
/**
 * Which wheels put down the pull that a climb takes.
 *
 * <p>Every wheel drives with an even part of the whole force. A wheel that hangs in the air, or
 * hardly touches, can't use its part, and that part is lost. On the flat that is no loss. On a slope
 * the whole force is what holds the vehicle up ({@link HillForce}), so a truck stops there that has
 * all the engine and all the grip it needs: a trailer lifts its rear wheels at the foot of a ramp,
 * or the crest takes its front wheels off the road.
 *
 * <p>So on a slope, and only there, the wheels with grip left take over what the others can't put
 * down. Never more than the slope itself takes, so nothing pulls harder than it does on the flat,
 * and the whole force stays what it was. Whether a wheel is light is read from its own load, tire
 * and road, not from a list of vehicles.
 */
final class ClimbGrip {
 private ClimbGrip() {}
 /** How much of its grip a wheel may use to drive before it takes over nothing more. That leaves it
  * .6 of its grip for holding the vehicle sideways, as a tire has one grip for both. */
 static final double USED = .8;
 /**
  * @param drive the whole drive force in newtons, positive forward
  * @param part the force each touching wheel is asked for, in newtons, positive forward
  * @param grip the most force each touching wheel can hold in any direction, in newtons
  * @param pull what the slope takes, in newtons, against the way the vehicle drives
  * @param leads whether a wheel ahead of the center of mass touches, on the way the vehicle drives:
  * with none, more force would lift that end further
  * @return the force to ask of each touching wheel, or {@code part} itself when nothing changes
  */
 static double[] share(double drive, double[] part, double[] grip, double pull, boolean leads) {
  if (!leads || !(pull > 0) || !(Math.abs(drive) > 0)) return part;
  double way = Math.signum(drive), put = 0, left = 0;
  double[] room = new double[part.length];
  for (int i = 0; i < part.length; i++) {
   double asked = part[i] * way, holds = Math.max(0, grip[i]);
   put += Math.min(asked, holds);
   room[i] = Math.max(0, USED * holds - Math.max(0, asked));
   left += room[i];
  }
  double lost = Math.min(Math.abs(drive) - put, pull);
  if (!(lost > 1e-6 * Math.abs(drive)) || !(left > 0)) return part;
  double taken = Math.min(1, lost / left);
  double[] shared = part.clone();
  for (int i = 0; i < part.length; i++) shared[i] += way * room[i] * taken;
  return shared;
 }
}
