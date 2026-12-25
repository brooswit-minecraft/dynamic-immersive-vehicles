package io.github.brooswitminecraft.div;

/**
 * What one installed propeller or jet engine really pushes with, in newtons, from its own size,
 * speed and pitch - the same formulas IV's own {@code PartPropeller.addToForceOutput} and
 * {@code PartEngine.addToForceOutput} use, on plain numbers so they can be tested without a game.
 *
 * <p>IV's vehicle force is mass times blocks per tick squared; {@link #NEWTONS_PER_IV_FORCE}
 * turns it into mass times metres per second squared. The one deliberate difference from calling
 * IV's own methods is the airspeed: those read the vehicle's own {@code motion}, which DIV writes
 * back divided by IV's speed factor, so a DIV-driven aircraft would look about three times as
 * fast to its own propeller as it is and run out of thrust far too early. The caller passes the
 * body's real speed along the thrust axis instead.
 */
final class AircraftThrust {
 private AircraftThrust() {}
 /** (20 ticks per second) squared. */
 static final double NEWTONS_PER_IV_FORCE = 400.0;
 private static final double METERS_PER_INCH = 0.0254;
 /** Tangent of the blade angle past which IV lets a propeller stall: about 25 degrees. */
 static final double STALL_ADVANCE = 0.4663;

 /**
  * Thrust along the propeller's own axis (negative when it brakes or pushes backward).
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
  return finite(thrust * NEWTONS_PER_IV_FORCE);
 }

 /**
  * Thrust of a running jet or turbofan along the engine's own axis; the caller checks that the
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
  return finite((reversed ? -thrust : thrust) * NEWTONS_PER_IV_FORCE);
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
