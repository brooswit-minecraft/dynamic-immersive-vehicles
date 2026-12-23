package io.github.brooswitminecraft.divqa;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DriveSessionTest {
 private static DriveSession.Reading moving(double speed) { return new DriveSession.Reading(true, true, false, false, speed); }

 @Test
 void rejectsOutOfRangeValues() {
  assertNull(DriveSession.of(0, 100));
  assertNull(DriveSession.of(-0.1, 100));
  assertNull(DriveSession.of(1.01, 100));
  assertNull(DriveSession.of(Double.NaN, 100));
  assertNull(DriveSession.of(0.3, 0));
  assertNull(DriveSession.of(0.3, DriveSession.MAX_TICKS + 1));
  assertNotNull(DriveSession.of(1, DriveSession.MAX_TICKS));
  assertNotNull(DriveSession.of(DriveSession.DEFAULT_THROTTLE, DriveSession.DEFAULT_TICKS));
 }

 @Test
 void holdsForExactlyTheIntervalThenStopsAndSettles() {
  DriveSession s = DriveSession.of(0.3, 3);
  for (int i = 1; i <= 3; i++) {
   DriveSession.Step step = s.step(moving(0.1));
   assertEquals(DriveSession.Action.HOLD, step.action());
   assertEquals(i, step.heldTicks());
  }
  DriveSession.Step stop = s.step(moving(0.1));
  assertEquals(DriveSession.Action.STOP, stop.action());
  assertEquals("interval", stop.reason());
  assertEquals(3, stop.heldTicks());
  assertFalse(s.holding());
  assertEquals(DriveSession.Action.SETTLE, s.step(moving(0.05)).action());
  DriveSession.Step end = s.step(moving(0.0));
  assertEquals(DriveSession.Action.FINISHED, end.action());
  assertEquals("rest", end.reason());
  assertTrue(s.over());
  assertEquals(DriveSession.Action.NONE, s.step(moving(0.0)).action());
 }

 @Test
 void stopsEarlyForEachReasonInOrder() {
  DriveSession a = DriveSession.of(0.3, 100);
  a.step(moving(0));
  assertEquals("dismount", a.step(new DriveSession.Reading(false, false, true, true, 0)).reason());
  DriveSession b = DriveSession.of(0.3, 100);
  assertEquals("engine", b.step(new DriveSession.Reading(true, false, true, false, 0)).reason());
  DriveSession c = DriveSession.of(0.3, 100);
  assertEquals("brake", c.step(new DriveSession.Reading(true, true, true, false, 0)).reason());
  DriveSession d = DriveSession.of(0.3, 100);
  assertEquals("brake", d.step(new DriveSession.Reading(true, true, false, true, 0)).reason());
 }

 @Test
 void givesUpWaitingForRestAfterTheLimit() {
  DriveSession s = DriveSession.of(0.3, 1);
  s.step(moving(0.2));
  assertEquals(DriveSession.Action.STOP, s.step(moving(0.2)).action());
  DriveSession.Step last = null;
  for (int i = 0; i < DriveSession.SETTLE_LIMIT; i++) last = s.step(moving(0.2));
  assertEquals(DriveSession.Action.FINISHED, last.action());
  assertEquals("timeout", last.reason());
 }

 @Test
 void forceStopEndsTheHoldAndSettles() {
  DriveSession s = DriveSession.of(0.3, 100);
  s.step(moving(0.1));
  s.forceStop();
  assertFalse(s.holding());
  assertEquals(DriveSession.Action.FINISHED, s.step(moving(0)).action());
 }

 @Test
 void refusalNamesTheFirstProblem() {
  DriveSession.Precheck ok = new DriveSession.Precheck(true, 1, true, 0, false, false, false);
  assertNull(DriveSession.refusal(ok));
  assertNull(DriveSession.refusal(new DriveSession.Precheck(true, 1, true, 2, false, false, false)));
  assertTrue(DriveSession.refusal(new DriveSession.Precheck(true, 1, true, 0, false, false, true)).contains("already running"));
  assertTrue(DriveSession.refusal(new DriveSession.Precheck(false, 1, true, 0, false, false, false)).contains("driver seat"));
  assertTrue(DriveSession.refusal(new DriveSession.Precheck(true, 0, false, 0, false, false, false)).contains("no engine"));
  assertTrue(DriveSession.refusal(new DriveSession.Precheck(true, 1, false, 0, false, false, false)).contains("/divqa start"));
  assertTrue(DriveSession.refusal(new DriveSession.Precheck(true, 1, true, -1, false, false, false)).contains("reverse"));
  assertTrue(DriveSession.refusal(new DriveSession.Precheck(true, 1, true, 0, true, true, false)).contains("parking brake"));
  assertTrue(DriveSession.refusal(new DriveSession.Precheck(true, 1, true, 0, false, true, false)).contains("simpleThrottle"));
 }
}
