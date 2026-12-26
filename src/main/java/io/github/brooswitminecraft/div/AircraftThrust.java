package io.github.brooswitminecraft.div;

/**
 * What one installed propeller or jet engine really pushes with, from its own size, speed and
 * pitch - the same formulas IV's own {@code PartPropeller.addToForceOutput} and
 * {@code PartEngine.addToForceOutput} use, on plain numbers so they can be tested without a game.
 *
 * <p>Those give IV's own unit of force, and {@link #newtons} turns it into what the same push does
 * to the vehicle in the world. The one deliberate difference from calling
 * IV's own methods is the airspeed: those read the vehicle's own {@code motion}, which DIV writes
 * back divided by IV's speed factor, so a DIV-driven aircraft would look about three times as
 * fast to its own propeller as it is and run out of thrust far too early. The caller passes the
 * body's real speed along the thrust axis instead.
 */
final class AircraftThrust {
 private AircraftThrust() {}
 /** (20 ticks per second) squared. */
 private static final double TICKS_SQUARED = 400.0;
 private static final double METERS_PER_INCH = 0.0254;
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
  * @param axialSpeed the aircraft's real speed along the propeller axis, in m/s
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
  * @param axialSpeed the aircraft's real speed along the engine axis, in m/s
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
