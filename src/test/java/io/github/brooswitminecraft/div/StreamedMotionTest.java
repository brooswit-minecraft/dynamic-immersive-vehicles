package io.github.brooswitminecraft.div;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class StreamedMotionTest {
 private final StreamedMotion motion = new StreamedMotion();

 private void tick(double... packets) {
  for (double packet : packets) motion.arrived(0, 0, packet);
  motion.tick();
 }

 @Test void onePacketPerTickIsTheDistanceMoved() {
  tick(.2);
  assertEquals(.2, motion.z, 0);
  tick(-.3);
  assertEquals(-.3, motion.z, 0);
 }

 @Test void aTickWithoutAPacketDoesNotReadAsStandingStill() {
  tick(.2);
  tick();
  assertEquals(.2, motion.z, 0);
 }

 @Test void severalPacketsInOneTickReadAsTheNewestAndNotTheirSum() {
  tick(.2, .19, .18);
  assertEquals(.18, motion.z, 0);
 }

 @Test void aVehicleThatStopsWithinABurstReadsAsStopped() {
  tick(.2, .1, .004);
  assertEquals(0, motion.z, 0);
 }

 @Test void aVehicleThatOnlyTurnsOnTheSpotStands() {
  tick(.2);
  tick(0);
  assertEquals(0, motion.z, 0);
 }

 @Test void aBrakedVehicleThatCreepsStandsSoItCanLeaveNeutral() {
  tick(.0051);  // Trin's semi with a trailer, parked with its brakes on
  assertEquals(0, motion.z, 0);
  tick(StreamedMotion.CRAWL);
  assertEquals(StreamedMotion.CRAWL, motion.z, 0);
 }

 @Test void theCrawlIsMeasuredAlongTheWholeMovementOnASlope() {
  motion.arrived(0, .008, .008);
  assertEquals(.008, motion.z, 0);
  assertEquals(.008, motion.y, 0);
 }

 @Test void aVehicleTheServerSendsNothingForStandsAfterASecond() {
  tick(.2);
  for (int i = 1; i < StreamedMotion.QUIET_TICKS; i++) tick();
  assertEquals(.2, motion.z, 0);
  tick();
  assertEquals(0, motion.z, 0);
 }

 @Test void aGapStartsCountingAgainAfterEachPacket() {
  for (int round = 0; round < 5; round++) {
   tick(.2);
   for (int i = 1; i < StreamedMotion.QUIET_TICKS; i++) tick();
   assertEquals(.2, motion.z, 0);
  }
 }

 @Test void whileImmersiveVehiclesDrivesNothingIsKept() {
  tick(.2);
  motion.forget();
  assertEquals(0, motion.z, 0);
 }
}
