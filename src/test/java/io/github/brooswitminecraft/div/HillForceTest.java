package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HillForceTest {
 private static final double GRAVITY = 11, DRIVE = 8000, BRAKE = 12000, RAMP = Math.sin(Math.toRadians(14)), SLABS = Math.sin(Math.toRadians(26.6));

 @Test void nothingChangesOnTheFlatOrDownhillForAnyWeight() {
  for (double mass : new double[]{450, 1500, 8210, 40000}) {
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, 0));
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, -RAMP));
   assertEquals(BRAKE, HillForce.brake(BRAKE, mass * GRAVITY, 0));
  }
 }
 @Test void anOrdinaryCarKeepsTheDefaultsOnARampToo() {
  for (double mass : new double[]{450, 1500, 2000}) {
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, RAMP));
   assertEquals(DRIVE, HillForce.drive(DRIVE, mass * GRAVITY, SLABS));
   assertEquals(BRAKE, HillForce.brake(BRAKE, mass * GRAVITY, RAMP));
  }
 }
 @Test void aHeavyTruckClimbsAndHoldsAnOrdinaryRamp() {
  for (double mass : new double[]{4000, 8210, 40000}) {
   double weight = mass * GRAVITY, down = weight * RAMP;
   assertTrue(HillForce.drive(DRIVE, weight, RAMP) > down, "climbs at " + mass);
   // With no more to spare than the same truck has on the flat.
   assertTrue(HillForce.drive(DRIVE, weight, RAMP) - down <= DRIVE + 1e-9);
   assertTrue(HillForce.brake(BRAKE, weight, RAMP) > 1.4 * down);
   assertEquals(HillForce.brake(BRAKE, weight, RAMP), HillForce.brake(BRAKE, weight, -RAMP));
  }
 }
 @Test void aHeavyTruckDoesNotClimbAStaircaseOfSlabs() {
  double weight = 8210 * GRAVITY;
  assertTrue(HillForce.drive(DRIVE, weight, SLABS) < weight * SLABS);
 }
 @Test void growsWithoutAJump() {
  for (double mass = 1000; mass < 20000; mass += 10)
   for (double rise : new double[]{.01, RAMP, SLABS}) {
    double step = HillForce.drive(DRIVE, (mass + 10) * GRAVITY, rise) - HillForce.drive(DRIVE, mass * GRAVITY, rise);
    assertTrue(step >= 0 && step <= 10 * GRAVITY * HillForce.MAX_CLIMB + 1e-6);
   }
 }
}
