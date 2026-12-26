package io.github.brooswitminecraft.div;
/**
 * Brakes for a vehicle that is too heavy for the shared brake default.
 *
 * <p>The default ({@code 12000} N) is the same for every vehicle. A car stops well with it, but an
 * 8 tonne truck with a 10 tonne trailer, 12000 N each, loses only 1.3 blocks a second each second,
 * while its tires could hold many times that. Rolling back off a ramp at 6 blocks a second it was
 * still moving 14 to 17 blocks later. Real trucks have bigger brakes than cars.
 *
 * <p>So a vehicle's default brakes are worth at least {@link #SHARE} of its own weight. A trailer
 * has its own brakes and counts for itself. Like {@link TipSafeForce} and {@link HillForce} this is
 * for the default only: a force somebody configured is used as it is.
 */
final class HeavyBrakes {
 private HeavyBrakes() {}
 /** Chosen so that cars keep exactly the default: it takes over above 2.7 tonnes, and the heaviest
  * ordinary car of the tested packs weighs 2.65. It is also just under what {@link TipSafeForce}
  * allows a tall, short 8 tonne truck (.41), and far under what tires hold (1). */
 static final double SHARE = .4;
 /** @param base the shared default, in newtons
  * @param weight what the vehicle itself weighs, without anything it tows, in newtons */
 static double force(double base, double weight) {
  return weight > 0 ? Math.max(base, weight * SHARE) : base;
 }
}
