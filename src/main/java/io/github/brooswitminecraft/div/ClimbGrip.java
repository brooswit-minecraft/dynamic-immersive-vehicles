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
 /** How much of its grip a wheel may use to drive before it takes over nothing more. A tire has one
  * grip for both ways, so what is taken over by itself still leaves a wheel .6 of it for holding the
  * vehicle sideways. This limits only what is taken over: a wheel whose own even part already asks
  * for more than this keeps asking for it, as it always did. */
 static final double USED = .8;
 /** The part of the load on the wheels, 0 to 1, that the leading ones must carry before anything is
  * taken over, and from where on all of it may be. Less than the first is no support: a wheel's ray
  * can reach the ground with nothing on it. In between it comes in evenly, so that it doesn't switch
  * on and off while the front end bounces. Trucks driven up a ramp with a trailer carry 6 to 21% there,
  * and 1.5% in the worst moment. */
 static final double NO_LEAD = .01, FULL_LEAD = .03;
 /**
  * How far the end that leads, on the way the vehicle drives, is really held down.
  *
  * @param ahead how far each touching wheel is ahead of the center of mass, negative behind it
  * @param load what each touching wheel carries, in newtons; one that only reaches the ground carries 0
  * @param drive the whole drive force, positive forward
  * @return 0 when the leading wheels carry nothing, or none is there, up to 1
  */
 static double lead(double[] ahead, double[] load, double drive) {
  double all = 0, leading = 0;
  for (int i = 0; i < load.length; i++) {
   if (!(load[i] > 0)) continue;
   all += load[i];
   if (ahead[i] * drive > 0) leading += load[i];
  }
  if (!(leading > 0)) return 0;
  return Math.max(0, Math.min(1, (leading / all - NO_LEAD) / (FULL_LEAD - NO_LEAD)));
 }
 /**
  * @param drive the whole drive force in newtons, positive forward
  * @param part the force each touching wheel is asked for, in newtons, positive forward
  * @param grip the most force each touching wheel can hold in any direction, in newtons
  * @param pull what the slope takes, in newtons, against the way the vehicle drives
  * @param lead how far the leading end is held down ({@link #lead}): with nothing on it, more force
  * would lift it further
  * @return the force to ask of each touching wheel, or {@code part} itself when nothing changes
  */
 static double[] share(double drive, double[] part, double[] grip, double pull, double lead) {
  if (!(lead > 0) || !(pull > 0) || !(Math.abs(drive) > 0)) return part;
  double way = Math.signum(drive), put = 0, left = 0;
  double[] room = new double[part.length];
  for (int i = 0; i < part.length; i++) {
   double asked = part[i] * way, holds = Math.max(0, grip[i]);
   put += Math.min(asked, holds);
   room[i] = Math.max(0, USED * holds - Math.max(0, asked));
   left += room[i];
  }
  double lost = Math.min(Math.abs(drive) - put, pull) * Math.min(1, lead);
  if (!(lost > 1e-6 * Math.abs(drive)) || !(left > 0)) return part;
  double taken = Math.min(1, lost / left);
  double[] shared = part.clone();
  for (int i = 0; i < part.length; i++) shared[i] += way * room[i] * taken;
  return shared;
 }
}
