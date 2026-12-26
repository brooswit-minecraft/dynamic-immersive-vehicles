package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HeavyBrakesTest {
 private static final double GRAVITY = 11, BASE = 12000, RAMP = Math.sin(Math.toRadians(14));

 /** The weights the game reported for a quad, two bikes and six cars and pickups. */
 @Test void everythingUpToAHeavyCarKeepsExactlyTheDefault() {
  for (double mass : new double[]{350, 450, 1047, 1340, 1647, 2030, 2560, 2650})
   assertEquals(BASE, HeavyBrakes.force(BASE, mass * GRAVITY), 0, "at " + mass);
 }
 @Test void aTruckSlowsDownAsWellAsItsWeightAllowsNotWorseTheHeavierItIs() {
  for (double mass : new double[]{4000, 5735, 8150, 10000, 40000})
   assertEquals(.4 * GRAVITY, HeavyBrakes.force(BASE, mass * GRAVITY) / mass, 1e-9, "at " + mass);
 }
 /** The pair that was still rolling after 14 to 17 blocks: 8150 kg and 10000 kg, 6.3 blocks a second. */
 @Test void aTruckAndItsTrailerStopOnTheSlopeTheyBackDown() {
  double truck = 8150 * GRAVITY, trailer = 10000 * GRAVITY, mass = 18150, pull = (truck + trailer) * RAMP;
  double was = (HillForce.brake(BASE, truck * RAMP) + HillForce.brake(BASE, trailer * RAMP) - pull) / mass;
  double is = (HillForce.brake(HeavyBrakes.force(BASE, truck), truck * RAMP) + HillForce.brake(HeavyBrakes.force(BASE, trailer), trailer * RAMP) - pull) / mass;
  assertTrue(is > 1.25 * was, was + " to " + is);
  // And on the flat, where the slope no longer asks for more, by far the most.
  assertTrue((HeavyBrakes.force(BASE, truck) + HeavyBrakes.force(BASE, trailer)) / mass > 3 * 2 * BASE / mass);
 }
 @Test void itStaysWellInsideWhatTheTiresHold() {
  double weight = 10000 * GRAVITY;
  // A trailer that rests four tenths of its weight on the truck still brakes without locking a wheel.
  assertTrue(HeavyBrakes.force(BASE, weight) < .8 * .6 * weight);
 }
 @Test void growsWithoutAJumpAndNeverLowersTheDefault() {
  for (double mass = 100; mass < 20000; mass += 10) {
   double step = HeavyBrakes.force(BASE, (mass + 10) * GRAVITY) - HeavyBrakes.force(BASE, mass * GRAVITY);
   assertTrue(step >= 0 && step <= 10 * GRAVITY * HeavyBrakes.SHARE + 1e-6);
   assertTrue(HeavyBrakes.force(BASE, mass * GRAVITY) >= BASE);
  }
  assertEquals(BASE, HeavyBrakes.force(BASE, 0));
  assertEquals(BASE, HeavyBrakes.force(BASE, Double.NaN));
 }
}
