package io.github.brooswitminecraft.div;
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
  if (wheelZ.length == 0) return Double.POSITIVE_INFINITY;
  double front = Double.NEGATIVE_INFINITY, rear = Double.POSITIVE_INFINITY, height = 0;
  for (int i = 0; i < wheelZ.length; i++) {
   front = Math.max(front, wheelZ[i]);
   rear = Math.min(rear, wheelZ[i]);
   height -= contactY[i] / wheelZ.length;
  }
  double distance = Math.min(front, -rear);
  if (!(distance > 0) || !(height > 0)) return Double.POSITIVE_INFINITY;
  return massKg * gravity * MARGIN * distance / height;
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
