package io.github.brooswitminecraft.div;
import java.util.List;
/**
 * How hard a vehicle's wheels can push or brake before the vehicle itself tips over, from its
 * weight, its wheelbase and the height of its center of mass.
 *
 * <p>The drive and brake defaults ({@code 8000}/{@code 12000} N) are the same for every vehicle,
 * which suits a car but is about twice what lifts the front wheels of a 450 kg quad. The front (or
 * rear) wheels leave the ground when the force's moment about the other axle's contact line equals
 * the weight's: {@code force * height == mass * gravity * distance}. {@link #limit} is
 * {@link #MARGIN} of that, for whichever axle is nearer the center of mass, because the same
 * vehicle also brakes and reverses.
 *
 * <p>This only ever lowers a DEFAULT, never raises it: a long, low or heavy vehicle's limit is far
 * above both defaults, so nothing changes for it, and a force somebody configured is used as it is
 * (see {@code PhysicsBridge.groundForce}).
 */
final class TipSafeForce {
 private TipSafeForce() {}
 /** The part of the static tipping force that a default may use. 0.65 keeps the official quad
  * (450 kg with its driver) at about 2500 N. Driven in the game, it then leans about 8 degrees at
  * most when it pulls away or brakes hard; with 8000/12000 N it leaned 36 and rolled over. */
 static final double MARGIN = .65;
 /** Pull that gets a vehicle moving uphill, against what the slope takes just to stand still. */
 private static final double UPHILL = 1.25;
 /** The part of its own limit a vehicle keeps when a trailer nearly lifts its front by itself.
  * Chosen, not measured: enough to move the pair on the flat. */
 static final double LEAST_TOWING = .25;
 /**
  * The most force, in newtons over all wheels, that a default may ask of the tires.
  * {@code wheelZ} and {@code contactY} are each wheel's position along the vehicle and the height
  * of its contact with the ground, both relative to the center of mass (so {@code contactY} is
  * negative). Always {@link #MARGIN} of the tipping force, however small that is: a center of mass
  * almost over an axle leaves next to nothing, and such a vehicle needs a configured force to pull
  * harder than it can without tipping. Infinite, meaning "no limit", when the wheels don't reach both sides of the center of
  * mass: such a vehicle (a single axle, for example) isn't balanced by its own wheels, and this
  * calculation says nothing about it.
  */
 static double limit(double massKg, double gravity, double[] wheelZ, double[] contactY) {
  return limit(massKg, gravity, wheelZ, contactY, List.of());
 }
 /**
  * One trailer on the hitch: its weight in kg with everything it tows itself, the part of its own
  * weight in kg that rests on the hitch ({@link #onHitch}), and where the hitch is on the towing
  * vehicle, along it and in height, both relative to that vehicle's center of mass.
  */
 record Trailer(double kg, double onHitchKg, double hitchZ, double hitchY) {}
 /** The part of a trailer's weight, in kg, that its hitch carries: the rest of it stands on its own
  * wheels. {@code wheelZ} and {@code hookupZ} are measured from the trailer's center of mass. None
  * for a trailer with wheels on both sides of that, which stands by itself. */
 static double onHitch(double massKg, double[] wheelZ, double hookupZ) {
  if (wheelZ.length == 0) return 0;
  double mean = 0;
  for (double z : wheelZ) {
   if (!(z * hookupZ < 0)) return 0;
   mean += z / wheelZ.length;
  }
  return massKg * Math.abs(mean) / (Math.abs(mean) + Math.abs(hookupZ));
 }
 /**
  * The same for a vehicle that tows. Of its wheels' force only its own share of the whole weight
  * acts at its own center of mass. The rest pulls the trailers, at the height of the hitch, which
  * is lower; and what rests on the hitch holds the vehicle down. So a truck can usually pull
  * harder with its trailer than alone, which it has to on a slope. A heavy tongue far behind the
  * rear wheels, or a high hitch, lifts the front instead and leaves it less, though always
  * {@link #LEAST_TOWING} of what it may use alone, so that the pair can still be moved.
  * These are the weights and wheels as built: wheels that hang in the air over a crest, and weight
  * that shifts between truck and trailer while driving, aren't counted.
  */
 static double limit(double massKg, double gravity, double[] wheelZ, double[] contactY, List<Trailer> trailers) {
  if (wheelZ.length == 0) return Double.POSITIVE_INFINITY;
  double front = Double.NEGATIVE_INFINITY, rear = Double.POSITIVE_INFINITY, height = 0;
  for (int i = 0; i < wheelZ.length; i++) {
   front = Math.max(front, wheelZ[i]);
   rear = Math.min(rear, wheelZ[i]);
   height -= contactY[i] / wheelZ.length;
  }
  double distance = Math.min(front, -rear);
  if (!(distance > 0) || !(height > 0)) return Double.POSITIVE_INFINITY;
  double alone = massKg * gravity * MARGIN * distance / height;
  double all = massKg, turning = massKg * height, overRear = massKg * -rear, overFront = massKg * front;
  for (var trailer : trailers) {
   all += trailer.kg;
   turning += trailer.kg * (height + trailer.hitchY);
   overRear += trailer.onHitchKg * (trailer.hitchZ - rear);
   overFront += trailer.onHitchKg * (front - trailer.hitchZ);
  }
  double towing = gravity * MARGIN * Math.min(overRear, overFront) * all / turning;
  return turning > 0 && Double.isFinite(towing) ? Math.max(LEAST_TOWING * alone, towing) : alone;
 }
 /**
  * {@link #limit} for driving up a slope. {@code pull} is what the slope takes, in newtons, from
  * everything the wheels have to move. Holding still against that tips a vehicle no further than
  * its brakes do when it stands there, so it isn't what the margin is for: the margin counts only
  * for the force on top of it. It is raised only as far as {@link #UPHILL} of that pull, so a
  * vehicle the limit already lets up the slope keeps exactly the limit it had, as does everything
  * on the flat and downhill.
  */
 static double onSlope(double limit, double pull) {
  if (!(pull > 0) || !Double.isFinite(limit)) return limit;
  double tipsAt = limit / MARGIN;
  return Math.max(limit, Math.min(limit + (1 - MARGIN) * Math.min(pull, tipsAt), UPHILL * pull));
 }
 /**
  * {@link #limit} for a drive force while the vehicle stands astride the foot of a ramp. With its
  * front wheels on the rise and its rear ones still on the flat, the ground already tilts it back
  * over the wheels that push, and those push level, not up the rise. Far less tips it there than on
  * the flat, or once all of it is on the ramp.
  *
  * <p>{@code way} is 1 to drive forward and -1 in reverse; {@code astride} is how many radians
  * steeper the vehicle stands than the road under the wheels at its other end
  * ({@link WheelRoad#astride}). It only ever lowers {@code limit}, and only when that isn't zero, so
  * nothing changes on the flat or on an even slope. How far the body itself leans on its springs, or
  * in a wheelie, isn't asked. What only holds the vehicle against {@code pull}, the slope's own, tips
  * nothing that stands there by itself, so that much always stays.
  */
 static double astride(double limit, double massKg, double gravity, double[] wheelZ, double[] contactY, double way, double astride, double pull) {
  if (!(astride > 0) || !Double.isFinite(limit) || way == 0) return limit;
  double behind = 0, height = 0;
  for (int i = 0; i < wheelZ.length; i++) {
   behind = Math.max(behind, -wheelZ[i] * Math.signum(way));
   height -= contactY[i] / wheelZ.length;
  }
  double left = Math.atan2(behind, height) - astride;
  return Math.min(limit, Math.max(Math.max(0, pull), left > 0 ? massKg * gravity * MARGIN * Math.tan(left) : 0));
 }
}
