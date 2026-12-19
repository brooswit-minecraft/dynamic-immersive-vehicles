package io.github.brooswitminecraft.div;

import io.github.brooswitminecraft.div.ChassisContactTrace.BlockBox;
import io.github.brooswitminecraft.div.ChassisContactTrace.Box;
import io.github.brooswitminecraft.div.ChassisContactTrace.Config;
import io.github.brooswitminecraft.div.ChassisContactTrace.Contact;
import io.github.brooswitminecraft.div.ChassisContactTrace.Face;
import io.github.brooswitminecraft.div.ChassisContactTrace.Verdict;
import io.github.brooswitminecraft.div.ChassisContactTrace.WheelState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Proves the two things the opt-in chassis contact trace must do: stay silent unless explicitly
 * enabled for one named vehicle, and tell the box touching terrain horizontally (bumper at the face of
 * a rise, all wheels loaded) apart from a wheel that is not grounded. Geometry uses the merc230 numbers recorded in this
 * repo (floor-group box half extents 1.1875 x 0.75 x 2.8125, wheel anchors x=+-.90625,
 * z=-.03125/3.1875, stock radius .33), which put the box bottom 0.1425 m above level ground.
 */
class ChassisContactTraceTest {
 private static final String KEY = "mtsofficialpack:merc230";
 private static final String UUID = "3f1c0d4e-1111-2222-3333-444455556666";
 private static final double GROUND_Y = 140; // top of the floor blocks, like the Zippy lane at Y140
 private static final double CLEARANCE = 0.33 - 0.1875;
 private static final double[] HALF = {1.1875, 0.75, 2.8125};

 // --- silent by default -------------------------------------------------------------------

 @Test
 void noPropertiesMeansDisabledAndNoWindowForAnyVehicle() {
  Config config = Config.from(Map.<String, String>of()::get);
  assertFalse(config.enabled());
  assertFalse(config.missingSelector());
  assertNull(ChassisContactTrace.windowFor(config, KEY, UUID));
 }

 @Test
 void enabledWithoutSelectorTracesNothingAndFlagsTheMissingSelector() {
  Config config = Config.from(Map.of(ChassisContactTrace.ENABLED_PROPERTY, "true")::get);
  assertTrue(config.missingSelector());
  assertNull(ChassisContactTrace.windowFor(config, KEY, UUID));
 }

 @Test
 void selectorWithoutEnableFlagTracesNothing() {
  Config config = Config.from(Map.of(ChassisContactTrace.VEHICLE_PROPERTY, KEY)::get);
  assertNull(ChassisContactTrace.windowFor(config, KEY, UUID));
 }

 @Test
 void onlyTheSelectedVehicleGetsAWindowByKeyOrUuid() {
  Config byKey = Config.from(Map.of(ChassisContactTrace.ENABLED_PROPERTY, "true", ChassisContactTrace.VEHICLE_PROPERTY, KEY)::get);
  assertNotNull(ChassisContactTrace.windowFor(byKey, KEY, UUID));
  assertNull(ChassisContactTrace.windowFor(byKey, "mtsofficialpack:otherCar", "aaaa"));
  Config byUuid = Config.from(Map.of(ChassisContactTrace.ENABLED_PROPERTY, "true", ChassisContactTrace.VEHICLE_PROPERTY, UUID.toUpperCase())::get);
  assertNotNull(ChassisContactTrace.windowFor(byUuid, "anything:else", UUID));
  assertNull(ChassisContactTrace.windowFor(byUuid, KEY, "aaaa"));
 }

 @Test
 void windowWaitsForThrottleThenTracesExactlyTheConfiguredTicks() {
  Config config = Config.from(Map.of(ChassisContactTrace.ENABLED_PROPERTY, "true",
    ChassisContactTrace.VEHICLE_PROPERTY, KEY, ChassisContactTrace.TICKS_PROPERTY, "3")::get);
  var window = ChassisContactTrace.windowFor(config, KEY, UUID);
  assertEquals(-1, window.next(false));
  assertEquals(-1, window.next(false));
  assertEquals(0, window.next(true));
  assertEquals(1, window.next(false)); // keeps tracing once started, even off throttle
  assertEquals(2, window.next(true));
  assertEquals(-1, window.next(true));
  assertTrue(window.finished());
 }

 @Test
 void tickCountIsBoundedAndFallsBackOnBadInput() {
  assertEquals(ChassisContactTrace.DEFAULT_TICKS, ChassisContactTrace.parseTicks(null));
  assertEquals(ChassisContactTrace.DEFAULT_TICKS, ChassisContactTrace.parseTicks("nope"));
  assertEquals(ChassisContactTrace.DEFAULT_TICKS, ChassisContactTrace.parseTicks("0"));
  assertEquals(ChassisContactTrace.DEFAULT_TICKS, ChassisContactTrace.parseTicks(String.valueOf(ChassisContactTrace.MAX_TICKS + 1)));
  assertEquals(ChassisContactTrace.MAX_TICKS, ChassisContactTrace.parseTicks(String.valueOf(ChassisContactTrace.MAX_TICKS)));
 }

 // --- horizontal touch vs wheel not grounded ------------------------------------------------------------------------

 @Test
 void bumperAtTheRiseFaceWithAllWheelsLoadedReadsHorizontalTouchNotWheelNotGrounded() {
  double frontZ = 10;
  Box box = levelBox(frontZ - HALF[2]); // +z face exactly at z=10
  List<BlockBox> terrain = floor();
  terrain.add(block(0, 140, 10)); // one-block rise starting at z=10, above the floor
  List<Contact> contacts = ChassisContactTrace.contacts(box, terrain);
  assertEquals(1, contacts.size(), "only the riser touches; the floor is " + CLEARANCE + " m below");
  Contact c = contacts.get(0);
  assertTrue(c.horizontal());
  assertEquals(Face.PLUS_Z, c.face());
  assertEquals(-1, c.normalWorld()[2], 1e-9);
  assertEquals(0, c.gap(), 1e-9);
  assertEquals(10, c.pointWorld()[2], 1e-6);
  assertTrue(c.pointWorld()[1] >= GROUND_Y && c.pointWorld()[1] <= GROUND_Y + 1);
  assertEquals(Verdict.BOX_HORIZONTAL_TOUCH, ChassisContactTrace.verdict(contacts, allGrounded()));
 }

 @Test
 void wheelNotGroundedWithTheBoxClearOfTerrainReadsWheelNotGroundedNotATouch() {
  Box box = levelBox(0);
  List<Contact> contacts = ChassisContactTrace.contacts(box, floor());
  assertTrue(contacts.isEmpty());
  var wheels = allGrounded();
  wheels.set(0, WheelState.notGrounded(-0.90625, 0, 3.1875, 0.33));
  assertEquals(Verdict.WHEEL_NOT_GROUNDED, ChassisContactTrace.verdict(contacts, wheels));
 }

 @Test
 void bothAtOnceAreReportedTogether() {
  Box box = levelBox(10 - HALF[2]);
  List<BlockBox> terrain = floor();
  terrain.add(block(0, 140, 10));
  var wheels = allGrounded();
  wheels.set(1, WheelState.notGrounded(0.90625, 0, 3.1875, 0.33));
  assertEquals(Verdict.BOX_HORIZONTAL_TOUCH_AND_WHEEL_NOT_GROUNDED,
    ChassisContactTrace.verdict(ChassisContactTrace.contacts(box, terrain), wheels));
 }

 @Test
 void bellyOnTheFloorReadsBottomTouchNotHorizontal() {
  double centerY = GROUND_Y + HALF[1]; // box bottom flush on the floor
  Box box = new Box(new double[]{0.5, centerY, 0}, identity(), HALF);
  List<Contact> contacts = ChassisContactTrace.contacts(box, floor());
  assertFalse(contacts.isEmpty());
  for (Contact c : contacts) { assertFalse(c.horizontal()); assertEquals(Face.BOTTOM, c.face()); }
  assertEquals(Verdict.BOX_BOTTOM_TOUCH, ChassisContactTrace.verdict(contacts, allGrounded()));
 }

 @Test
 void roofAgainstACeilingIsAnOtherTouchNeverABottomTouch() {
  Box box = levelBox(0);
  double roofY = box.center()[1] + HALF[1]; // low tunnel: ceiling blocks start exactly at the roof
  List<BlockBox> terrain = floor();
  for (int x = -1; x <= 1; x++) for (int z = -3; z <= 3; z++)
   terrain.add(new BlockBox(x, roofY, z, x + 1, roofY + 1, z + 1, x, (int) Math.floor(roofY), z));
  List<Contact> contacts = ChassisContactTrace.contacts(box, terrain);
  assertFalse(contacts.isEmpty());
  for (Contact c : contacts) { assertEquals(Face.TOP, c.face()); assertFalse(c.horizontal()); }
  assertEquals(Verdict.BOX_OTHER_TOUCH, ChassisContactTrace.verdict(contacts, allGrounded()));
 }

 @Test
 void nonHorizontalTouchOnASideFaceIsAnOtherTouchNeverABottomTouch() {
  // e.g. a steeply rolled box whose side face meets the ground: normal mostly up, face PLUS_X.
  Contact side = new Contact(0, 139, 0, 0, new double[]{0, 0.9, 0.436}, new double[]{-0.9, 0.1, 0},
    new double[]{0, 140, 0}, new double[]{1, 0, 0}, Face.PLUS_X, false);
  assertEquals(Verdict.BOX_OTHER_TOUCH, ChassisContactTrace.verdict(List.of(side), allGrounded()));
  var wheels = allGrounded();
  wheels.set(2, WheelState.notGrounded(-0.90625, 0, 3.1875, 0.33));
  assertEquals(Verdict.BOX_OTHER_TOUCH_AND_WHEEL_NOT_GROUNDED, ChassisContactTrace.verdict(List.of(side), wheels));
 }

 @Test
 void aRiseJustAheadButNotYetTouchingIsNotAContact() {
  Box box = levelBox(10 - HALF[2] - 0.05); // 5 cm short of the riser
  List<BlockBox> terrain = floor();
  terrain.add(block(0, 140, 10));
  assertTrue(ChassisContactTrace.contacts(box, terrain).isEmpty());
 }

 @Test
 void pitchedNoseUpBoxStillReadsAFrontFaceTouchAsHorizontal() {
  double pitch = Math.toRadians(10); // nose (+z) up 10 degrees
  double[][] axes = {{1, 0, 0}, {0, Math.cos(pitch), -Math.sin(pitch)}, {0, Math.sin(pitch), Math.cos(pitch)}};
  double cz = 10 - HALF[2] * Math.cos(pitch) - HALF[1] * Math.sin(pitch); // lowest front corner at z=10
  double cy = GROUND_Y + 0.6;
  Box box = new Box(new double[]{0.5, cy, cz}, axes, HALF);
  List<BlockBox> terrain = new ArrayList<>();
  terrain.add(block(0, 140, 10));
  terrain.add(block(0, 141, 10));
  List<Contact> contacts = ChassisContactTrace.contacts(box, terrain);
  assertFalse(contacts.isEmpty());
  assertTrue(contacts.stream().anyMatch(Contact::horizontal));
 }

 @Test
 void logLineCarriesTickVerdictContactBlockNormalAndAllFourWheels() {
  Box box = levelBox(10 - HALF[2]);
  List<BlockBox> terrain = floor();
  terrain.add(block(0, 140, 10));
  var contacts = ChassisContactTrace.contacts(box, terrain);
  String line = ChassisContactTrace.line(UUID, KEY, 7, "single", 0.2, new double[]{0, 0, 0.4}, contacts, allGrounded());
  assertTrue(line.startsWith("chassisContact tick=7 "));
  assertTrue(line.contains("verdict=BOX_HORIZONTAL_TOUCH "));
  assertTrue(line.contains("block=0,140,10 face=PLUS_Z horizontal=true"));
  assertTrue(line.contains("normalWorld=(0.0000,0.0000,-1.0000)"));
  assertTrue(line.contains("impulse=unavailable"));
  assertTrue(line.contains("contactSource=geometry(boxToBlockWithin0.02m)"));
  for (int i = 0; i < 4; i++) assertTrue(line.contains("wheel" + i + " "));
 }

 // --- fixtures ------------------------------------------------------------------------------

 /** Level merc230-sized box resting on its wheels: bottom CLEARANCE above the floor. */
 private static Box levelBox(double centerZ) {
  return new Box(new double[]{0.5, GROUND_Y + CLEARANCE + HALF[1], centerZ}, identity(), HALF);
 }

 private static double[][] identity() { return new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}; }

 private static BlockBox block(int x, int y, int z) { return new BlockBox(x, y, z, x + 1, y + 1, z + 1, x, y, z); }

 /** Full floor blocks with tops at GROUND_Y under and around the box. */
 private static List<BlockBox> floor() {
  List<BlockBox> out = new ArrayList<>();
  for (int x = -3; x <= 3; x++) for (int z = -12; z <= 14; z++) out.add(block(x, (int) GROUND_Y - 1, z));
  return out;
 }

 private static List<WheelState> allGrounded() {
  double[][] anchors = {{-0.90625, -0.03125}, {0.90625, -0.03125}, {-0.90625, 3.1875}, {0.90625, 3.1875}};
  List<WheelState> out = new ArrayList<>();
  for (double[] a : anchors) out.add(new WheelState(a[0], 0, a[1], 0.33, true, 0.15, 4000, 0, 139, 0));
  return out;
 }
}
