package io.github.brooswitminecraft.div;

import io.github.brooswitminecraft.div.ChassisContactTrace.BlockBox;
import io.github.brooswitminecraft.div.ChassisContactTrace.Box;
import io.github.brooswitminecraft.div.ChassisContactTrace.Config;
import io.github.brooswitminecraft.div.ChassisContactTrace.Contact;
import io.github.brooswitminecraft.div.ChassisContactTrace.Face;
import io.github.brooswitminecraft.div.ChassisContactTrace.Verdict;
import io.github.brooswitminecraft.div.ChassisContactTrace.WheelState;
import org.joml.Quaterniond;
import org.joml.Vector3d;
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

 // --- resident-only terrain -------------------------------------------------------------------

 /** A box straddling the x=16 chunk border with chunk column x=1 not resident. */
 private static Box boundaryBox() {
  return new Box(new double[]{16.0, GROUND_Y + CLEARANCE + HALF[1], 8.0}, identity(), HALF);
 }

 /** Terrain whose chunk columns with chunkX in {@code residentChunkX} are resident; floor tops at GROUND_Y. */
 private static final class CountingTerrain implements ChassisContactTrace.TerrainView {
  final java.util.Set<Integer> residentChunkX;
  final List<String> residentQueries = new ArrayList<>();
  int shapeCalls;
  final java.util.Set<Integer> riserZ = new java.util.HashSet<>();
  CountingTerrain(Integer... residentChunkX) { this.residentChunkX = java.util.Set.of(residentChunkX); }
  @Override public boolean resident(int chunkX, int chunkZ) {
   residentQueries.add(chunkX + "," + chunkZ);
   return residentChunkX.contains(chunkX);
  }
  @Override public List<double[]> shape(int x, int y, int z) {
   if (!residentChunkX.contains(x >> 4)) throw new AssertionError("read block " + x + "," + y + "," + z + " in a chunk that isn't resident (would load it)");
   shapeCalls++;
   boolean solid = y == (int) GROUND_Y - 1 || (y == (int) GROUND_Y && riserZ.contains(z));
   return solid ? List.of(new double[]{0, 0, 0, 1, 1, 1}) : List.of();
  }
 }

/** A box whose scanned blocks all sit in chunk column x=0 (they end at x=15) while its shape halo reaches x=16. */
 private static Box haloOnlyBox() {
  double margin = ChassisContactTrace.CONTACT_GAP + 0.01;
  return new Box(new double[]{15.9 - HALF[0] - margin, GROUND_Y + CLEARANCE + HALF[1], 8.0}, identity(), HALF);
 }

 @Test
 void aMissingColumnOnlyInTheShapeHaloStillMakesTheScanIncomplete() {
  int[] s = ChassisContactTrace.scanBounds(haloOnlyBox()), h = ChassisContactTrace.haloBounds(haloOnlyBox());
  assertEquals(15, s[3], "fixture: scanned blocks end at x=15, inside chunk 0");
  assertEquals(0, s[0] >> 4, "fixture: scanned blocks start inside chunk 0");
  assertEquals(16, h[3], "fixture: the shape halo reaches x=16, in chunk 1");
  CountingTerrain terrain = new CountingTerrain(0);
  var scan = ChassisContactTrace.scanTerrain(haloOnlyBox(), terrain);
  assertEquals(1, scan.unloadedChunks(), "a neighbour in chunk 1 would read as air, so that column counts as missing");
  assertFalse(scan.complete());
  assertEquals(List.of("0,0", "1,0"), terrain.residentQueries, "each column under the halo is asked once");
  var contacts = ChassisContactTrace.contacts(haloOnlyBox(), scan.blocks());
  assertEquals(Verdict.INCOMPLETE, ChassisContactTrace.verdict(contacts, allGrounded(), scan.complete()), "not a confident NONE");
 }

 @Test
 void aResidentHaloOnlyColumnIsCheckedButNotScanned() {
  CountingTerrain terrain = new CountingTerrain(0, 1);
  var scan = ChassisContactTrace.scanTerrain(haloOnlyBox(), terrain);
  assertTrue(scan.complete());
  assertEquals(List.of("0,0", "1,0"), terrain.residentQueries);
  for (BlockBox b : scan.blocks()) assertTrue(b.bx() <= 15, "halo-only columns add no blocks of their own");
 }

 @Test
 void boxAcrossAChunkBorderReadsOnlyTheResidentChunkAndIsIncompleteNotNone() {
  CountingTerrain terrain = new CountingTerrain(0);
  var scan = ChassisContactTrace.scanTerrain(boundaryBox(), terrain);
  assertFalse(scan.complete());
  assertEquals(1, scan.unloadedChunks(), "chunk column (1,0) under the box's +x half isn't resident");
  assertEquals(List.of("0,0", "1,0"), terrain.residentQueries, "each chunk column is asked once, nothing else");
  assertTrue(terrain.shapeCalls > 0);
  for (BlockBox b : scan.blocks()) assertTrue(b.bx() < 16, "only blocks from the resident chunk");
  var contacts = ChassisContactTrace.contacts(boundaryBox(), scan.blocks());
  assertTrue(contacts.isEmpty(), "resting box: nothing within the contact gap in the resident half");
  assertEquals(Verdict.INCOMPLETE, ChassisContactTrace.verdict(contacts, allGrounded(), scan.complete()));
  List<WheelState> frontLeftMiss = new ArrayList<>(allGrounded());
  frontLeftMiss.set(2, WheelState.notGrounded(-0.90625, 0, 3.1875, 0.33));
  assertEquals(Verdict.INCOMPLETE_AND_WHEEL_NOT_GROUNDED, ChassisContactTrace.verdict(contacts, frontLeftMiss, scan.complete()));
  String line = ChassisContactTrace.line(UUID, KEY, 0, "single", 0.1, new double[]{0, 0, 0.5}, contacts, allGrounded(), scan.unloadedChunks());
  assertTrue(line.contains("verdict=INCOMPLETE "), line);
  assertTrue(line.contains("terrain=incomplete(unloadedChunks=1)"), line);
 }

 @Test
 void aTouchSeenInTheResidentPartIsStillReportedWithTerrainIncomplete() {
  CountingTerrain terrain = new CountingTerrain(0);
  // A one-block riser just ahead of the box's front face (front at z = 8 + 2.8125 = 10.8125).
  terrain.riserZ.add(10);
  var scan = ChassisContactTrace.scanTerrain(boundaryBox(), terrain);
  var contacts = ChassisContactTrace.contacts(boundaryBox(), scan.blocks());
  assertFalse(contacts.isEmpty());
  assertEquals(Verdict.BOX_HORIZONTAL_TOUCH, ChassisContactTrace.verdict(contacts, allGrounded(), scan.complete()));
  assertTrue(ChassisContactTrace.line(UUID, KEY, 0, "single", 0.1, new double[]{0, 0, 0.5}, contacts, allGrounded(), scan.unloadedChunks())
    .contains("terrain=incomplete(unloadedChunks=1)"));
 }

 @Test
 void allResidentTerrainIsCompleteAndKeepsTheOldNoneVerdict() {
  CountingTerrain terrain = new CountingTerrain(0, 1);
  var scan = ChassisContactTrace.scanTerrain(boundaryBox(), terrain);
  assertTrue(scan.complete());
  var contacts = ChassisContactTrace.contacts(boundaryBox(), scan.blocks());
  assertEquals(Verdict.NONE, ChassisContactTrace.verdict(contacts, allGrounded(), scan.complete()));
  assertTrue(ChassisContactTrace.line(UUID, KEY, 0, "single", 0.1, new double[]{0, 0, 0.5}, contacts, allGrounded(), 0).contains("terrain=complete"));
 }

 @Test
 void shapeLookupsAreBoundedToOneBlockAroundTheScannedBounds() {
  int[] scan = ChassisContactTrace.scanBounds(boundaryBox());
  int[] halo = ChassisContactTrace.haloBounds(boundaryBox());
  for (int i = 0; i < 3; i++) {
   assertEquals(scan[i] - ChassisContactTrace.SHAPE_HALO, halo[i]);
   assertEquals(scan[i + 3] + ChassisContactTrace.SHAPE_HALO, halo[i + 3]);
  }
  assertEquals(1, ChassisContactTrace.SHAPE_HALO);
 }

 @Test
 void disabledTraceNeverAsksForTerrain() {
  CountingTerrain terrain = new CountingTerrain(0, 1);
  var window = ChassisContactTrace.windowFor(Config.from(Map.<String, String>of()::get), KEY, UUID);
  // PhysicsBridge only scans when the body has a window (stepGround: contactTraceWindow != null).
  if (window != null) ChassisContactTrace.scanTerrain(boundaryBox(), terrain);
  assertNull(window);
  assertTrue(terrain.residentQueries.isEmpty());
  assertEquals(0, terrain.shapeCalls);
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

 // --- a chassis of several boxes that moves ------------------------------------------------

 private static final double LOWER_HALF_HEIGHT = HALF[1] / 2;
 /** Every box of a two-body chassis with tapered ends whose lower half is at {@code center}, pitched by {@code pitch}. */
 private static Map<String, Box> chassisAt(Vector3d center, double pitch) {
  var plan = ChassisEndTaper.plan(new Vector3d(HALF[0], LOWER_HALF_HEIGHT, HALF[2]), 823.5, new ChassisEndTaper.Config(1.03, .64, .64));
  var q = new Quaterniond().rotateX(-pitch);
  var boxes = new java.util.LinkedHashMap<String, Box>();
  boxes.put("lower", Box.at(center, q, plan.centralHalfExtents()));
  boxes.put("upper", Box.at(q.transform(new Vector3d(0, 2 * LOWER_HALF_HEIGHT, 0)).add(center), q, new Vector3d(HALF[0], LOWER_HALF_HEIGHT, HALF[2])));
  for (var piece : plan.pieces()) boxes.put(piece.label(), Box.at(ChassisEndTaper.pieceWorldPosition(center, q, piece), ChassisEndTaper.pieceWorldOrientation(q, piece), piece.halfExtents()));
  return boxes;
 }
 /** Front end of a box: the largest world Z any of its corners has. */
 private static double foremost(Box b) {
  double z = b.center()[2];
  for (int k = 0; k < 3; k++) z += b.half()[k] * Math.abs(b.axes()[k][2]);
  return z;
 }

 @Test
 void eachBoxOfAMovingChassisIsMeasuredWhereItIsNow() {
  // A wall of blocks 1.5 high, its face at z=20, met by a car whose underside is .17 off the ground.
  var wall = List.of(new BlockBox(-3, GROUND_Y, 20, 3, GROUND_Y + 1.5, 21, 0, 140, 20));
  double y = GROUND_Y + .17 + LOWER_HALF_HEIGHT;
  var built = chassisAt(new Vector3d(0, y, 10), 0);
  boolean upperTouched = false;
  for (double z = 10; z < 17.4; z += .2) {
   var now = chassisAt(new Vector3d(0, y, z), 0);
   for (var box : now.entrySet()) {
    boolean reaches = foremost(box.getValue()) >= 20 - ChassisContactTrace.CONTACT_GAP;
    var contacts = ChassisContactTrace.contacts(box.getValue(), wall);
    assertEquals(reaches, !contacts.isEmpty(), box.getKey() + " with the car at " + z);
    if (reaches && box.getKey().equals("upper")) { upperTouched = true; assertTrue(contacts.get(0).horizontal()); assertEquals(Face.PLUS_Z, contacts.get(0).face()); }
   }
  }
  assertTrue(upperTouched, "the upper half's front face is what meets a wall first");
  assertTrue(ChassisContactTrace.contacts(built.get("upper"), wall).isEmpty(), "at the place it was built it touches nothing, which is what an old pose reports");
 }

 @Test
 void aPitchedChassisKeepsItsBoxesTogether() {
  var flat = chassisAt(new Vector3d(), 0);
  var nosedUp = chassisAt(new Vector3d(), Math.toRadians(20));
  assertTrue(nosedUp.get("front").center()[1] > flat.get("front").center()[1] + .5, "the nose comes up");
  assertTrue(nosedUp.get("rear").center()[1] < flat.get("rear").center()[1] - .5);
  for (String label : flat.keySet()) {
   double[] a = flat.get(label).center(), b = nosedUp.get(label).center();
   assertEquals(Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]), Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]), 1e-9, label);
  }
 }

 @Test
 void aBoxWhosePlaceCannotBeReadIsNeverReportedClear() {
  String line = ChassisContactTrace.unknownPoseLine(UUID, KEY, 3, "upper", 1, new double[]{0, 0, 5}, List.of());
  assertTrue(line.contains("box=upper verdict=POSE_UNKNOWN terrain=unread"), line);
  assertFalse(line.contains("NONE"), line);
 }
}
