package io.github.brooswitminecraft.div;

import java.util.Arrays;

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
  * <p>{@code driven} is what drive, brakes and rolling put along the vehicle this tick over all wheels,
  * and {@code side} the part of each tire's sideways force along it, all in newtons and signed. Only
  * the wheels that push the way they push together give anything up, and what the others hold against
  * them counts, so that the sum comes out at what is allowed. The answer has a share per wheel, and
  * {@code limit} is {@link #limit}. Below {@link #TURNED} of the tipping force nothing changes, which
  * is always for an ordinary car. Beyond it the front slides a little instead. A turned wheel always
  * keeps what the drive's own limit leaves free, so the vehicle still steers at full throttle.
  *
  * <p>{@code lean} is how far the nose is up from the ground under it, in radians, and {@code weight}
  * the vehicle's in newtons. Leaning the way the wheels push it over brings the center of mass closer
  * to the wheels it would go over, and higher, so less is enough to finish it: see {@link #left}. The
  * quad reverses with its nose 5 to 9 degrees down, and from 17 on kept going over with the force that
  * a level one takes.
  */
 static double[] sideShares(double driven, double[] side, double limit, double weight, double lean) {
  double[] shares = new double[side.length];
  Arrays.fill(shares, 1);
  if (!Double.isFinite(limit)) return shares;
  double sum = 0, pushing = 0;
  for (double one : side) sum += one;
  for (double one : side) if (one * sum > 0) pushing += Math.abs(one);
  double tipsAt = limit / MARGIN * left(limit / MARGIN / weight, lean * Math.signum(sum));
  double room = Math.max(tipsAt * TURNED - driven * Math.signum(sum), tipsAt * (TURNED - MARGIN));
  double tooMuch = Math.abs(sum) - room;
  if (tooMuch > 0) for (int i = 0; i < side.length; i++) if (side[i] * sum > 0) shares[i] = 1 - tooMuch / pushing;
  return shares;
 }
 /**
  * What is left of the force that tips a level vehicle once it leans {@code lean} radians toward going
  * over, from 1 to 0. {@code reach} is how far the wheels it goes over stand from the center of mass,
  * as a part of that center's height. At {@code atan(reach)} the center is straight above those wheels.
  */
 static double left(double reach, double lean) {
  if (!(lean > 0)) return 1;
  double slope = Math.tan(Math.min(lean, Math.PI / 2 - .01));
  return Math.max(0, (1 - slope / reach) / (1 + slope * reach));
 }
}
