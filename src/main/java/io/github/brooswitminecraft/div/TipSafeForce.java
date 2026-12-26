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
 /** The part of the tipping force that turned wheels may bring drive and brakes up to together. The
  * same as {@link RollStability#WHEELS_HOLD}, the part that the wheels take by themselves in a roll. */
 static final double TURNED = .8;
 /**
  * How much of its sideways grip a turned wheel uses, from 0 to 1, so that it doesn't throw the
  * vehicle over its own front or rear wheels. Across the tire is partly along the vehicle for a wheel
  * that is turned far: at 45 degrees seven tenths of its grip pushes or brakes the vehicle, on top of
  * the drive and brakes that {@link #limit} holds back. The official quad, reversing at 45 km/h on
  * full lock, got its rear wheels off the ground that way and went over its front ones.
  *
  * <p>{@code driven} is what drive, brakes and rolling put along the vehicle this tick, {@code side}
  * the part of the tires' sideways force along it, both in newtons over all wheels and signed, and
  * {@code limit} is {@link #limit}. Below {@link #TURNED} of the tipping force nothing changes, which
  * is always for an ordinary car. Beyond it the front slides a little instead. A turned wheel always
  * keeps what the drive's own limit leaves free, so the vehicle still steers at full throttle.
  */
 static double sideShare(double driven, double side, double limit) {
  double tipsAt = limit / MARGIN, room = tipsAt * TURNED - driven * Math.signum(side);
  room = Math.max(room, tipsAt * (TURNED - MARGIN));
  return Math.abs(side) > room ? room / Math.abs(side) : 1;
 }
}
