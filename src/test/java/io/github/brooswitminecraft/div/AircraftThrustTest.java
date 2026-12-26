package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AircraftThrustTest {
 private static final double AIR = 1.225;

 @Test void standingPropellerPullsForward() {
  double pull = AircraftThrust.propeller(80, 2000, 60, 0, AIR);
  double diameter = 80 * 0.0254, area = Math.PI * diameter * diameter / 4;
  double advance = 60 / (2000 / 60.0) / (diameter * Math.PI);
  double expected = 60 * area * (AIR / 25 * 1.5) * Math.min(1, AircraftThrust.STALL_ADVANCE / advance);
  assertEquals(expected, pull, 1e-6);
  assertTrue(pull > 0);
 }

 @Test void thrustFadesToNothingAtPitchSpeedAndBrakesBeyondIt() {
  assertTrue(AircraftThrust.propeller(80, 2000, 60, 30, AIR) < AircraftThrust.propeller(80, 2000, 60, 0, AIR));
  assertEquals(0, AircraftThrust.propeller(80, 2000, 60, 60, AIR), 1e-9);
  assertTrue(AircraftThrust.propeller(80, 2000, 60, 70, AIR) < 0);
 }

 @Test void stoppedPropellerDoesNothingAndReversedPitchPushesBack() {
  assertEquals(0, AircraftThrust.propeller(80, 0, 60, 0, AIR));
  assertEquals(0, AircraftThrust.propeller(80, 2000, 0, 0, AIR));
  assertTrue(AircraftThrust.propeller(80, 2000, -20, 0, AIR) < 0);
 }

 @Test void jetPushesWithItsSpeedAndReverses() {
  double full = AircraftThrust.jet(10000, 10000, 2, 1, 1, false, 0, AIR);
  assertTrue(full > AircraftThrust.jet(5000, 10000, 2, 1, 1, false, 0, AIR));
  assertEquals(-full, AircraftThrust.jet(10000, 10000, 2, 1, 1, true, 0, AIR), 1e-9);
  assertEquals(0, AircraftThrust.jet(10000, 0, 2, 1, 1, false, 0, AIR));
  assertEquals(0, AircraftThrust.jet(10000, 10000, 2, 1, 0, false, 0, AIR));
 }

 @Test void airThinsWithHeightLikeInIv() {
  assertEquals(AIR, AircraftThrust.airDensity(0, 384), 1e-12);
  assertEquals(AIR / 2, AircraftThrust.airDensity(500.0 * 384 / 256, 384), 1e-12);
  assertTrue(AircraftThrust.airDensity(-60, 384) > AIR);
  assertEquals(AIR, AircraftThrust.airDensity(100, 0));
  // A propeller only pulls because of it.
  assertEquals(0, AircraftThrust.propeller(120, 210, 7, 0, 0));
  assertTrue(AircraftThrust.propeller(120, 210, 7, 0, AircraftThrust.airDensity(97, 384)) > 1);
 }

 @Test void aPushMovesTheAircraftAsFastAsIvWould() {
  // IV: motion grows by force / mass each tick, and the aircraft moves by motion times its factor.
  double force = 12, mass = 820, factor = 0.35;
  double blocksPerTickSquared = force / mass * factor;
  assertEquals(blocksPerTickSquared * 20 * 20, AircraftThrust.newtons(force, factor) / mass, 1e-12);
  assertEquals(0, AircraftThrust.newtons(Double.NaN, factor));
 }

 @Test void aWingLiftsAsMuchAsItDoesInIvAtTheSameSpeedThroughTheWorld() {
  // IV works lift out from the airspeed, 1 / factor times the speed through the world. The force grows with
  // its square, and moves the vehicle through the world by factor times as much.
  double world = 20, factor = 0.35, area = 16, coefficient = .6;
  double here = FlightForces.aeroForce(coefficient, area, FlightForces.dynamicPressure(AIR, world) * AircraftThrust.airForceScale(factor));
  double grows = FlightForces.aeroForce(coefficient, area, FlightForces.dynamicPressure(AIR, 2 * world) * AircraftThrust.airForceScale(factor));
  assertEquals(4 * here, grows, 1e-9);
  double iv = FlightForces.aeroForce(coefficient, area, FlightForces.dynamicPressure(AIR, AircraftThrust.airspeed(world, factor)));
  assertEquals(iv * factor, here, 1e-9);
 }

 @Test void aVehicleWithNoSpeedFactorKeepsTheWorldSpeed() {
  assertEquals(12, AircraftThrust.airspeed(12, 0));
  assertEquals(1, AircraftThrust.airForceScale(0));
  assertEquals(12, AircraftThrust.airspeed(12, 1));
 }

 @Test void aRotorLiftsMoreThanItsHelicopterWeighs() {
  // The Bell 206 of the official pack: rotor 570 inches, 477 rpm and a pull speed of 28.25 with full collective.
  double weight = 1900 * 11;
  double full = AircraftThrust.newtons(AircraftThrust.propeller(570, 477, 28.25, 0, AIR), .35);
  assertTrue(full > 1.5 * weight && full < 4 * weight, "full collective lifts " + full + " N of " + weight);
  // Without any collective it pushes down a little and can't hold the helicopter.
  assertTrue(AircraftThrust.newtons(AircraftThrust.propeller(570, 388, -1.48, 0, AIR), .35) <= 0);
  // Climbing takes some of the lift away.
  assertTrue(AircraftThrust.propeller(570, 477, 28.25, 5, AIR) < AircraftThrust.propeller(570, 477, 28.25, 0, AIR));
 }
}
