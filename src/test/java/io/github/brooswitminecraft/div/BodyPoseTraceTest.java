package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

/** Pure coverage of the opt-in body-pose trace's flags, tick window and per-frame accumulator. */
class BodyPoseTraceTest {
 private static final String KEY = "mtsofficialpack:merc230_white";
 private static final String UUID = "0a1b2c3d-0000-0000-0000-000000000001";

 private static BodyPoseTrace.Config config(String... pairs) {
  Map<String, String> props = new HashMap<>();
  for (int i = 0; i < pairs.length; i += 2) props.put(pairs[i], pairs[i + 1]);
  return BodyPoseTrace.Config.from(props::get);
 }

 @Test void offByDefaultAndSelectsNothing() {
  BodyPoseTrace.Config c = config();
  assertFalse(c.enabled());
  assertFalse(c.missingSelector());
  assertFalse(c.selects(KEY, UUID));
  assertFalse(c.suppresses(KEY, UUID, "body"));
  assertEquals(BodyPoseTrace.DEFAULT_TICKS, c.ticks());
  assertTrue(c.suppressObjects().isEmpty());
 }

 @Test void enabledWithoutVehicleTracesNothingAndFlagsMissingSelector() {
  BodyPoseTrace.Config c = config(BodyPoseTrace.ENABLED_PROPERTY, "true", BodyPoseTrace.VEHICLE_PROPERTY, "  ");
  assertTrue(c.missingSelector());
  assertFalse(c.selects(KEY, UUID));
 }

 @Test void selectsByExactKeyOrCaseInsensitiveUuid() {
  BodyPoseTrace.Config byKey = config(BodyPoseTrace.ENABLED_PROPERTY, "true", BodyPoseTrace.VEHICLE_PROPERTY, " " + KEY + " ");
  assertTrue(byKey.selects(KEY, UUID));
  assertFalse(byKey.selects("mtsofficialpack:merc230_black", UUID));
  BodyPoseTrace.Config byUuid = config(BodyPoseTrace.ENABLED_PROPERTY, "true", BodyPoseTrace.VEHICLE_PROPERTY, UUID.toUpperCase());
  assertTrue(byUuid.selects("other:car", UUID));
  assertFalse(byUuid.selects("other:car", "0a1b2c3d-0000-0000-0000-000000000002"));
 }

 @Test void vehicleSelectorDoesNothingWhileTraceIsOff() {
  BodyPoseTrace.Config c = config(BodyPoseTrace.VEHICLE_PROPERTY, KEY, BodyPoseTrace.SUPPRESS_PROPERTY, "true");
  assertFalse(c.selects(KEY, UUID));
  assertFalse(c.suppresses(KEY, UUID, "body"));
 }

 @Test void suppressionNeedsItsOwnFlagAndASelectedVehicle() {
  BodyPoseTrace.Config traceOnly = config(BodyPoseTrace.ENABLED_PROPERTY, "true", BodyPoseTrace.VEHICLE_PROPERTY, KEY);
  assertFalse(traceOnly.suppresses(KEY, UUID, "body"));
  BodyPoseTrace.Config suppress = config(BodyPoseTrace.ENABLED_PROPERTY, "true", BodyPoseTrace.VEHICLE_PROPERTY, KEY,
    BodyPoseTrace.SUPPRESS_PROPERTY, "true");
  assertTrue(suppress.suppresses(KEY, UUID, "body"));
  assertTrue(suppress.suppresses(KEY, UUID, "door_l"));
  assertFalse(suppress.suppresses("other:car", "other-uuid", "body"));
 }

 @Test void objectListNarrowsSuppression() {
  BodyPoseTrace.Config c = config(BodyPoseTrace.ENABLED_PROPERTY, "true", BodyPoseTrace.VEHICLE_PROPERTY, KEY,
    BodyPoseTrace.SUPPRESS_PROPERTY, "true", BodyPoseTrace.SUPPRESS_OBJECTS_PROPERTY, " body , ,chassis_tilt ");
  assertEquals(Set.of("body", "chassis_tilt"), c.suppressObjects());
  assertTrue(c.suppresses(KEY, UUID, "body"));
  assertTrue(c.suppresses(KEY, UUID, "chassis_tilt"));
  assertFalse(c.suppresses(KEY, UUID, "door_l"));
 }

 @Test void ticksFallBackToDefaultWhenMissingInvalidOrOutOfRange() {
  assertEquals(50, BodyPoseTrace.parseTicks(" 50 "));
  assertEquals(BodyPoseTrace.MAX_TICKS, BodyPoseTrace.parseTicks(String.valueOf(BodyPoseTrace.MAX_TICKS)));
  assertEquals(BodyPoseTrace.DEFAULT_TICKS, BodyPoseTrace.parseTicks(null));
  assertEquals(BodyPoseTrace.DEFAULT_TICKS, BodyPoseTrace.parseTicks("0"));
  assertEquals(BodyPoseTrace.DEFAULT_TICKS, BodyPoseTrace.parseTicks("-3"));
  assertEquals(BodyPoseTrace.DEFAULT_TICKS, BodyPoseTrace.parseTicks(String.valueOf(BodyPoseTrace.MAX_TICKS + 1)));
  assertEquals(BodyPoseTrace.DEFAULT_TICKS, BodyPoseTrace.parseTicks("lots"));
 }

 @Test void windowWaitsForThrottleThenCountsDownItsBudget() {
  BodyPoseTrace.Window w = new BodyPoseTrace.Window(3);
  assertEquals(-1, w.next(false));
  assertFalse(w.open());
  assertFalse(w.finished());
  assertEquals(0, w.next(true));
  assertTrue(w.open());
  assertEquals(1, w.next(false)); // keeps tracing after throttle is released (coast/brake)
  assertEquals(2, w.next(true));
  assertFalse(w.open());
  assertTrue(w.finished());
  assertEquals(-1, w.next(true));
 }

 @Test void accumulatorIgnoresIdentityAndTracksLargestRotation() {
  BodyPoseTrace.FrameAccumulator f = new BodyPoseTrace.FrameAccumulator();
  assertFalse(f.offer("glass", 0.0, 0.005, -0.004, false));
  assertTrue(f.offer("body", 0.8, 0.0, -0.2, false));
  assertFalse(f.offer("mirror", 0.1, 0.0, 0.0, false));
  assertTrue(f.offer("door_l", 0.0, -40.0, 0.0, true));
  assertEquals(3, f.animatedObjects());
  assertEquals(1, f.suppressedObjects());
  assertEquals("door_l", f.maxObject());
  assertEquals(40.0, f.maxDeg(), 1e-9);
  assertArrayEquals(new double[] {0.0, -40.0, 0.0}, f.maxAngles(), 1e-9);
  assertTrue(f.maxSuppressed());
 }

 @Test void accumulatorResetClearsFrameButKeepsRunMaxima() {
  BodyPoseTrace.FrameAccumulator f = new BodyPoseTrace.FrameAccumulator();
  f.offer("body", 0.5, 0.0, 0.0, false);
  f.reset();
  assertEquals(0, f.animatedObjects());
  assertNull(f.maxObject());
  assertNull(f.maxAngles());
  assertFalse(f.maxSuppressed());
  f.offer("body", 0.0, 0.0, -1.5, false);
  f.offer("body", 0.2, 0.0, 0.0, false);
  assertEquals(1.5, f.runMaxDeg().get("body"), 1e-9);
 }

 @Test void suppressedIdentityObjectStillCountsAsSuppressed() {
  BodyPoseTrace.FrameAccumulator f = new BodyPoseTrace.FrameAccumulator();
  assertFalse(f.offer("body", 0.0, 0.0, 0.0, true));
  assertEquals(0, f.animatedObjects());
  assertEquals(1, f.suppressedObjects());
 }

 @Test void formattingIsFixedPrecisionAndLocaleIndependent() {
  assertEquals("(1.0000,-0.1235,90.0000)", BodyPoseTrace.angles(1, -0.12345, 90));
  assertEquals("none", BodyPoseTrace.summary(Map.of()));
  Map<String, Double> seen = new LinkedHashMap<>();
  seen.put("body", 1.25);
  seen.put("door_l", 40.0);
  assertEquals("body:1.2500,door_l:40.0000", BodyPoseTrace.summary(seen));
 }

 @Test void sampleObjectIsReadAndTrimmed() {
  assertNull(config().sampleObject());
  assertEquals("body", config(BodyPoseTrace.SAMPLE_OBJECT_PROPERTY, " body ").sampleObject());
  assertNull(config(BodyPoseTrace.SAMPLE_OBJECT_PROPERTY, "  ").sampleObject());
 }

 @Test void sampledObjectIsRecordedByNameEvenWhenAnotherObjectRotatesMore() {
  BodyPoseTrace.FrameAccumulator f = new BodyPoseTrace.FrameAccumulator("body");
  f.offer("body", 0.6, 0.0, -0.3, false);
  f.offer("steering_wheel", 0.0, 0.0, 45.0, false);
  assertEquals("steering_wheel", f.maxObject());
  assertTrue(f.sampleSeen());
  assertArrayEquals(new double[] {0.6, 0.0, -0.3}, f.sampleAngles(), 1e-9);
  assertFalse(f.sampleSuppressed());
 }

 @Test void sampledObjectRecordsIdentityAndSuppressionAndResets() {
  BodyPoseTrace.FrameAccumulator f = new BodyPoseTrace.FrameAccumulator("body");
  f.offer("body", 0.0, 0.0, 0.0, true);
  assertTrue(f.sampleSeen());
  assertArrayEquals(new double[] {0.0, 0.0, 0.0}, f.sampleAngles(), 1e-9);
  assertTrue(f.sampleSuppressed());
  f.reset();
  assertFalse(f.sampleSeen());
  assertNull(f.sampleAngles());
  assertFalse(f.sampleSuppressed());
  f.offer("door_l", 0.0, 30.0, 0.0, false);
  assertFalse(f.sampleSeen());
 }

 @Test void noSampleObjectMeansNothingIsSampled() {
  BodyPoseTrace.FrameAccumulator f = new BodyPoseTrace.FrameAccumulator();
  f.offer("body", 0.6, 0.0, 0.0, false);
  assertNull(f.sampleObject());
  assertFalse(f.sampleSeen());
 }

 @Test void driveFlagParsesOrRejects() {
  assertNull(BodyPoseTrace.Drive.parse(null));
  assertNull(BodyPoseTrace.Drive.parse("  "));
  assertEquals(new BodyPoseTrace.Drive(0.3, BodyPoseTrace.DEFAULT_DRIVE_TICKS), BodyPoseTrace.Drive.parse("0.3"));
  assertEquals(new BodyPoseTrace.Drive(0.25, 120), BodyPoseTrace.Drive.parse(" 0.25 , 120 "));
  assertEquals(new BodyPoseTrace.Drive(1.0, 400), BodyPoseTrace.Drive.parse("1,400"));
  assertNull(BodyPoseTrace.Drive.parse("0"));
  assertNull(BodyPoseTrace.Drive.parse("-0.2,50"));
  assertNull(BodyPoseTrace.Drive.parse("1.5"));
  assertNull(BodyPoseTrace.Drive.parse("NaN"));
  assertNull(BodyPoseTrace.Drive.parse("0.3,0"));
  assertNull(BodyPoseTrace.Drive.parse("0.3,401"));
  assertNull(BodyPoseTrace.Drive.parse("0.3,abc"));
  assertNull(BodyPoseTrace.Drive.parse("0.3,50,1"));
 }

 @Test void driveHoldWaitsForATapFromARealDriver() {
  BodyPoseTrace.DriveHold hold = new BodyPoseTrace.DriveHold(5);
  assertEquals(BodyPoseTrace.DriveHold.Action.NONE, hold.step(false, false, 1.0).action());
  assertEquals(BodyPoseTrace.DriveHold.Action.NONE, hold.step(true, false, 0.0).action());
  assertEquals(BodyPoseTrace.DriveHold.State.WAITING, hold.state());
  BodyPoseTrace.DriveHold.Step start = hold.step(true, false, 1.0);
  assertEquals(BodyPoseTrace.DriveHold.Action.START, start.action());
  assertEquals(1, start.heldTicks());
  assertEquals(BodyPoseTrace.DriveHold.State.HOLDING, hold.state());
 }

 @Test void driveHoldIgnoresATapWithTheBrakeOnOnceThenStartsWhenReleased() {
  BodyPoseTrace.DriveHold hold = new BodyPoseTrace.DriveHold(5);
  BodyPoseTrace.DriveHold.Step ignored = hold.step(true, true, 1.0);
  assertEquals(BodyPoseTrace.DriveHold.Action.IGNORED, ignored.action());
  assertEquals("brake", ignored.reason());
  assertEquals(BodyPoseTrace.DriveHold.Action.NONE, hold.step(true, true, 1.0).action());
  assertEquals(BodyPoseTrace.DriveHold.Action.START, hold.step(true, false, 1.0).action());
 }

 @Test void driveHoldRunsTheFixedIntervalThenStopsForGood() {
  BodyPoseTrace.DriveHold hold = new BodyPoseTrace.DriveHold(3);
  assertEquals(BodyPoseTrace.DriveHold.Action.START, hold.step(true, false, 1.0).action());
  // The driver lets go of gas: the hold keeps the throttle anyway.
  assertEquals(BodyPoseTrace.DriveHold.Action.HOLD, hold.step(true, false, 0.0).action());
  BodyPoseTrace.DriveHold.Step third = hold.step(true, false, 0.3);
  assertEquals(BodyPoseTrace.DriveHold.Action.HOLD, third.action());
  assertEquals(3, third.heldTicks());
  BodyPoseTrace.DriveHold.Step stop = hold.step(true, false, 0.3);
  assertEquals(BodyPoseTrace.DriveHold.Action.STOP, stop.action());
  assertEquals("interval", stop.reason());
  assertEquals(3, stop.heldTicks());
  assertEquals(BodyPoseTrace.DriveHold.State.DONE, hold.state());
  // One-shot: a second tap does nothing.
  assertEquals(BodyPoseTrace.DriveHold.Action.NONE, hold.step(true, false, 1.0).action());
 }

 @Test void driveHoldStopsEarlyOnDismountOrBrake() {
  BodyPoseTrace.DriveHold dismount = new BodyPoseTrace.DriveHold(100);
  dismount.step(true, false, 1.0);
  dismount.step(true, false, 0.3);
  BodyPoseTrace.DriveHold.Step left = dismount.step(false, false, 0.3);
  assertEquals(BodyPoseTrace.DriveHold.Action.STOP, left.action());
  assertEquals("dismount", left.reason());
  assertEquals(2, left.heldTicks());

  BodyPoseTrace.DriveHold brake = new BodyPoseTrace.DriveHold(100);
  brake.step(true, false, 1.0);
  BodyPoseTrace.DriveHold.Step braked = brake.step(true, true, 0.3);
  assertEquals(BodyPoseTrace.DriveHold.Action.STOP, braked.action());
  assertEquals("brake", braked.reason());
  assertEquals(BodyPoseTrace.DriveHold.State.DONE, brake.state());
 }
}
