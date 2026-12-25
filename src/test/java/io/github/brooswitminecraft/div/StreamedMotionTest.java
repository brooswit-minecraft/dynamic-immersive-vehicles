package io.github.brooswitminecraft.div;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class StreamedMotionTest {
 private final StreamedMotion motion = new StreamedMotion();

 private void tick(double... packets) {
  double moved = 0;
  for (double packet : packets) {
   motion.arrived();
   moved += packet;
  }
  motion.tick(0, 0, moved);
 }

 @Test void onePacketPerTickIsTheDistanceMoved() {
  tick(.2);
  assertEquals(.2, motion.z, 1e-12);
  tick(.3);
  assertEquals(.3, motion.z, 1e-12);
 }

 @Test void aTickWithoutAPacketDoesNotReadAsStandingStill() {
  tick(.2);
  tick();
  assertEquals(.2, motion.z, 1e-12);
 }

 @Test void twoPacketsInOneTickDoNotReadAsTwiceTheSpeed() {
  tick(.2);
  tick();
  tick(.2, .2);
  assertEquals(.2, motion.z, 1e-12);
 }

 @Test void aVehicleThatStopsReadsAsStopped() {
  tick(.2);
  tick(0);  // turned on the spot
  assertEquals(0, motion.z, 0);
 }

 @Test void aVehicleTheServerSendsNothingForStandsStill() {
  tick(.2);
  for (int i = 1; i < StreamedMotion.QUIET_TICKS; i++) tick();
  assertEquals(.2, motion.z, 1e-12);
  tick();
  assertEquals(0, motion.z, 0);
 }

 @Test void aShortGapStartsCountingAgainAfterEachPacket() {
  for (int round = 0; round < 5; round++) {
   tick(.2);
   for (int i = 1; i < StreamedMotion.QUIET_TICKS; i++) tick();
   assertEquals(.2, motion.z, 1e-12);
  }
 }

 @Test void packetsFromWhileImmersiveVehiclesDroveDoNotCount() {
  for (int i = 0; i < 50; i++) motion.arrived();
  motion.forget();
  tick(.2);
  assertEquals(.2, motion.z, 1e-12);
 }
}
