package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class OwnMassTest {
 @Test void aVehicleThatTowsNothingKeepsItsMass() { assertEquals(1360, OwnMass.of(1360)); }

 @Test void aTruckWeighsTheSameWithAndWithoutItsTrailer() {
  // A 1360 kg truck with a 100 kg driver and a 1000 kg trailer: IV reports 2460.
  assertEquals(OwnMass.of(1460), OwnMass.of(2460, 1000));
 }

 @Test void eachTrailerOfARoadTrainCountsOnce() {
  double last = 800, middle = 1000 + last, truck = 1460 + middle;
  assertEquals(800, OwnMass.of(last));
  assertEquals(1000, OwnMass.of(middle, last));
  assertEquals(1460, OwnMass.of(truck, middle));
 }

 @Test void severalTrailersOnOneVehicleAllComeOff() { assertEquals(1500, OwnMass.of(1500 + 400 + 300, 400, 300)); }

 @Test void neverLighterThanTheLeastABodyWeighs() {
  assertEquals(OwnMass.LEAST, OwnMass.of(20));
  assertEquals(OwnMass.LEAST, OwnMass.of(1000, 1000));
 }
}
