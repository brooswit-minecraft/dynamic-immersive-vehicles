package io.github.brooswitminecraft.div;

/**
 * What one installed propeller or jet engine really pushes with, from its own size, speed and
 * pitch - the same formulas IV's own {@code PartPropeller.addToForceOutput} and
 * {@code PartEngine.addToForceOutput} use, on plain numbers so they can be tested without a game.
 *
 * <p>IV keeps two scales of speed: a vehicle's {@code motion}, which its air forces read, and the
 * way it covers in the world, which is {@code motion} times its speed factor (.35 by default).
 * Wings, propeller pitch and engines in content packs are all made for the first one. So the
 * airspeed here is IV's own, {@link #airspeed}, and {@link #newtons} turns the force that comes out
 * into what the same push does to the vehicle in the world. Reading the world speed as airspeed
 * instead leaves a plane with about a third of its lift: a Comanche ran along the ground at 27 m/s,
 * where Immersive Vehicles alone has it in the air at 20.
 */
final class AircraftThrust {
 private AircraftThrust() {}
 /** (20 ticks per second) squared. */
 private static final double TICKS_SQUARED = 400.0;
 private static final double METERS_PER_INCH = 0.0254;

 /** The airspeed that IV's wings, propellers and engines see at a speed through the world, both in m/s. */
 static double airspeed(double worldSpeed, double speedFactor) {
  return speedFactor > 0 ? worldSpeed / speedFactor : worldSpeed;
 }

 /**
  * What a wing's or fin's force has to be multiplied by when it was worked out from the speed
  * through the world: the force grows with the square of the airspeed, and as a push in the world
  * it counts {@code speedFactor} times.
  */
 static double airForceScale(double speedFactor) {
  return speedFactor > 0 ? 1 / speedFactor : 1;
 }

 /** Tangent of the blade angle past which IV lets a propeller stall: about 25 degrees. */
 static final double STALL_ADVANCE = 0.4663;

 /**
  * A force in IV's unit as newtons. IV divides it by the vehicle's mass and adds that to
  * {@code motion}, in blocks per tick, but then moves the vehicle by {@code motion} times its speed
  * factor only. Leaving that factor out makes everything pull about three times too hard.
  *
  * @param speedFactor IV's {@code speedFactor} of this vehicle
  */
 static double newtons(double ivForce, double speedFactor) {
  return finite(ivForce * TICKS_SQUARED * speedFactor);
 }

 /**
  * Thrust along the propeller's own axis, in IV's unit of force (negative when it brakes or pushes backward).
  *
  * @param diameterInches {@code propeller.diameter}
  * @param rpm the propeller's current speed
  * @param pitchSpeed the airspeed at which these blades stop pulling, IV's
  *   {@code desiredLinearVelocity}, in m/s; negative for reversed pitch
  * @param axialSpeed IV's {@link #airspeed} of the aircraft along the propeller axis, in m/s
  * @param airDensity IV's {@code airDensity} at this height, in kg/m3
  */
 static double propeller(double diameterInches, double rpm, double pitchSpeed, double axialSpeed, double airDensity) {
  if (rpm == 0 || pitchSpeed == 0 || !(diameterInches > 0)) return 0;
  double diameter = diameterInches * METERS_PER_INCH;
  double slip = pitchSpeed - axialSpeed;
  double thrust = slip * Math.PI * diameter * diameter / 4 * (airDensity / 25 * 1.5);
  double advance = Math.abs(slip / (rpm / 60) / (diameter * Math.PI));
  if (advance > STALL_ADVANCE) thrust *= STALL_ADVANCE / advance;
  return finite(thrust);
 }

 /**
  * Thrust of a running jet or turbofan along the engine's own axis, in IV's unit of force; the caller checks that the
  * engine runs and has a jet power factor.
  *
  * @param axialSpeed IV's {@link #airspeed} of the aircraft along the engine axis, in m/s
  */
 static double jet(double rpm, double maxSafeRpm, double fuelConsumption, double bypassRatio, double jetPowerFactor,
   boolean reversed, double axialSpeed, double airDensity) {
  if (!(maxSafeRpm > 0) || !(jetPowerFactor > 0)) return 0;
  double speedFactor = rpm / maxSafeRpm;
  double core = Math.max(10 * airDensity * fuelConsumption * speedFactor - bypassRatio, 0);
  // IV compares blocks per tick here, so the airspeed goes back to that unit.
  double fan = 10 * airDensity * speedFactor * ((6.35 * rpm / 60 / 20 - axialSpeed / 20) / 200) * bypassRatio;
  double thrust = (core + fan) * jetPowerFactor;
  return finite(reversed ? -thrust : thrust);
 }

 /**
  * IV's air density at a height, in kg/m3. IV works it out inside the force step that DIV replaces,
  * so on a vehicle DIV drives its own field would stay at nothing, and with it every propeller's pull.
  *
  * @param aboveSea height over IV's configured sea level, in blocks
  * @param worldHeight how high the world reaches, in blocks
  */
 static double airDensity(double aboveSea, double worldHeight) {
  if (!(worldHeight > 0)) return SEA_LEVEL_DENSITY;
  double density = SEA_LEVEL_DENSITY * Math.pow(2, -aboveSea / (500.0 * worldHeight / 256));
  return Double.isFinite(density) ? density : SEA_LEVEL_DENSITY;
 }
 static final double SEA_LEVEL_DENSITY = 1.225;

 private static double finite(double value) { return Double.isFinite(value) ? value : 0; }
}
