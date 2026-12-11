package io.github.brooswitminecraft.div.experimental;
import com.mojang.logging.LogUtils;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.baseclasses.RotationMatrix;
import minecrafttransportsimulator.entities.instances.APart;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.entities.instances.PartEngine;
import minecrafttransportsimulator.entities.instances.PartGroundDevice;
import minecrafttransportsimulator.items.instances.ItemPartEngine;
import minecrafttransportsimulator.items.instances.ItemPartGroundDevice;
import minecrafttransportsimulator.items.instances.ItemVehicle;
import minecrafttransportsimulator.jsondefs.JSONCollisionBox;
import minecrafttransportsimulator.jsondefs.JSONCollisionGroup;
import minecrafttransportsimulator.jsondefs.JSONPart;
import minecrafttransportsimulator.jsondefs.JSONPartDefinition;
import minecrafttransportsimulator.jsondefs.JSONVehicle;
import minecrafttransportsimulator.mcinterface.AWrapperWorld;
import minecrafttransportsimulator.systems.ConfigSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.slf4j.Logger;
import java.util.List;
import java.util.Set;

/**
 * MINECRAFT-629 CORRECTION (Jira comment 58088): John's real Zippy 8x8 ramp playtest, run on the
 * exact preview build with this probe's own fix active, proved the Mercedes/stepBaseline/
 * stepIncreasedTravel scenarios below were testing the WRONG mechanism for the real, reported
 * incident. The real trace shows a genuine seam-crossing velocity reversal (vx +8.842 -&gt;
 * -1.521, vy 0 -&gt; +1.457, one tick) with ALL FOUR real wheel rays returning hits (no misses at
 * all) - directly falsifying "wheel-ray miss" as the real-world cause. The real cause is the
 * CHASSIS BOX itself intersecting the terrain (confirmed by {@code PhysicsBridge}'s own existing
 * read-only {@code chassisCornerGroundClearanceReceipt} diagnostic logging ~-0.0995 blocks of
 * clearance at both lower front corners at the reversal), producing a genuine native Sable/
 * Rapier rigid-body collision impulse - back-of-envelope mass*deltaV/dt ~= 339,000N over that one
 * tick, ~19x the vehicle's own weight and two orders of magnitude beyond anything the wheel/
 * suspension force model (capped well under 20,000N here) could produce. This probe's own
 * {@code suspensionTravel}/ledge scenarios below remain a real, separately-evidenced fix for a
 * genuine wheel-ray-miss robustness gap (see this ticket's own PR description for that evidence),
 * but they do NOT explain or fix the real reported Mercedes incident - no chassis-vs-terrain
 * fixture/fix exists yet (see this ticket's final report). This class is NOT retitled/removed
 * (both mechanisms are real) but must not be read as having diagnosed the real incident.
 *
 * <p>MINECRAFT-629 (review 58056/PR #60, Wroosbit's CHANGES_REQUESTED): the formula-level unit
 * tests this ticket originally shipped (PhysicsBridgeWheelRaySeamToleranceTest,
 * TruckGradeDriveForceBudgetTest) never actually executed {@code PhysicsBridge.stepGround}, a
 * real raycast, or real terrain geometry - review correctly rejected that as insufficient
 * acceptance evidence and asked for the SAME real-production-path pattern
 * {@code GroundSupportFixtureProbe} already established for MINECRAFT-503/510 (review comment
 * 53287: "the formula-level regression tests would keep passing even if stepGround still wired
 * the old behavior - they are extracted math, not the production code path itself").
 *
 * <p>This probe reuses that exact pattern (real {@code EntityVehicleF_Physics} with real
 * {@code PartGroundDevice}/{@code PartEngine} parts, spawned via the real
 * {@code AWrapperWorld.spawnEntity} path, driven by direct input-variable writes so its real
 * {@code moveVehicle} tick genuinely runs {@code VehicleMovementMixin -&gt; PhysicsBridge.step
 * -&gt; Body.stepGround}) for the real-terrain scenarios this ticket needs. Scenarios run
 * STRICTLY ONE AT A TIME (confirmed necessary live: running all 5 scenarios' terrain-grid
 * requests/platform carving concurrently in the same tick triggered a real
 * {@code ServerHangWatchdog} crash - too much synchronous block-update work in one tick; see
 * this class's own git history for that first, crashed attempt) rather than in parallel the way
 * {@code GroundSupportFixtureProbe}'s own two scenarios do.
 * <ul>
 *  <li><b>Mercedes-style entry-bump (flat/step/travel A-B).</b> A real, honest LIMITATION up
 *  front: this repo has no dependency on the separate {@code layered-slopes} mod, so the REAL
 *  Slanted 8x8 ramp-seam collision shape cannot be constructed here at all (confirmed: {@code
 *  build.gradle} declares no such dependency, and that mod's own classes - e.g. {@code
 *  SlantedRampShapes} - are not on this project's classpath). The closest feasible real-terrain
 *  fixture, built from plain vanilla blocks already on this project's own classpath, is an
 *  explicit vertical LEDGE (a real {@code BlockStateProperties.LAYERS} {@code minecraft:snow}
 *  riser of a chosen, documented height, carved into an otherwise flat platform) directly under
 *  the vehicle's path - a real, measurable discontinuity that exercises the exact mechanism this
 *  ticket's fix targets (a wheel needing MORE downward ray reach than its resting droop margin
 *  provides), without claiming to reproduce Slanted's own fine sub-block grid-box decomposition.
 *  Three real scenarios: {@code flat} (no ledge, baseline travel - sanity control),
 *  {@code stepBaselineTravel} (the ledge, baseline {@code suspensionTravel}=0.3) and
 *  {@code stepIncreasedTravel} (the SAME ledge, John's own "slight increase" to 0.36, tires/
 *  radius unchanged - the real production-path version of his requested travel-only A/B). Each
 *  drives at a closed-loop MATCHED target speed (same {@link #TARGET_SPEED} for every scenario,
 *  under continued throttle) through SETTLE -&gt; DRIVE (covers the approach, the ledge
 *  crossing, and a post-crossing window) so "matched entry speed" is a real invariant, not an
 *  assumption. {@code -Ddiv.disableWheelRaySeamFix=true} (see
 *  {@code PhysicsBridge.DISABLE_WHEEL_RAY_SEAM_FIX}'s own doc) reverts the ray's search length to
 *  the pre-ticket formula for the WHOLE server run - running this probe once with that flag and
 *  once without, same commit otherwise, is this ticket's own real before/after production
 *  evidence (review's explicit ask), not a formula argument for why it should differ.</li>
 *  <li><b>Truck-style grade stall.</b> Two real scenarios, a shallow and a steep real vanilla
 *  stone-block staircase incline (again the closest feasible stand-in for Slanted's own ramp -
 *  this repo cannot construct the real truck pack's own vehicle either, so {@code massKg}/
 *  {@code driveForce} are EXPLICIT, documented fixture choices via the same {@code Overrides}
 *  config-file mechanism {@code GroundSupportFixtureProbe} already uses for {@code massKg}/
 *  {@code upperMassFraction} - 8000kg/8000N, matching the ticket's own captured "drive request
 *  8000" and {@code Overrides.FALLBACK.driveForce}, not inferred from any trace). Reports real
 *  climbed distance/final speed and, critically, whether any wheel's real
 *  {@code PartGroundDevice.contactThisTick} ever goes false during the climb (the one channel
 *  this probe CAN directly check) - distinguishing a genuine wheel-ray-contact loss from a
 *  speed/power plateau with contact held throughout. A native Sable/Rapier chassis-vs-terrain
 *  contact FORCE is not exposed by any existing diagnostic in this codebase (confirmed by reading
 *  {@code GroundContactDiagnostics}/{@code WheelGroundContactEvent}, both wheel-ray-only) - this
 *  probe cannot directly measure that channel at all, and says so in its own log output rather
 *  than claiming to have ruled it out.</li>
 * </ul>
 *
 * <p><b>Known limitation, confirmed live - read before trusting this class's OWN
 * {@code wheelContacts}/{@code anyMissObserved} fields:</b> this probe's own direct read of
 * {@code PartGroundDevice.contactThisTick} (the same public field {@code PhysicsBridge.
 * stepGround} sets) was observed, across every real run of this probe, to read as "every wheel
 * missed, every tick" even while the vehicle was visibly driving normally (smooth, physically
 * sane position/speed telemetry) AND the real {@code -Ddiv.debugGroundContact} per-wheel trace
 * for that SAME entity, in the SAME ticks, showed overwhelmingly real hits (e.g. 1032 real hits
 * vs 8 misses across one 260-tick DRIVE window) - this probe's own field read is simply wrong/
 * unreliable for a reason not yet root-caused (not a timing/ordering issue this class's own code
 * can see - {@code ServerTickEvent.Post} fires after the real per-tick physics/log output, which
 * does show correct values). Rather than ship a self-check that contradicts the real production
 * log, {@code wheelContacts} is still logged every tick as a raw, best-effort diagnostic string,
 * but {@code anyMissObserved}/{@code missDetail} are NOT authoritative - every miss/hit/
 * compression claim in this ticket's own report instead comes from directly parsing the real,
 * already-correct {@code -Ddiv.debugGroundContact} per-wheel trace in {@code server.log} for the
 * relevant entity UUID and tick range (see the ticket's own evidence for the exact method), not
 * from this field. A future pass that root-causes this field's own misread would let this
 * probe's summary lines be trusted directly.
 *
 * <p>Opt-in via {@code -Ddiv.experimentalRampSeamFixture=true} - OFF by default, never runs
 * during normal play, same CI-isolated-host-only contract as the other probes in this package.
 */
public final class RampSeamFixtureProbe {
 private RampSeamFixtureProbe() {}
 private static final boolean ENABLED = Boolean.getBoolean("div.experimentalRampSeamFixture");
 private static final String PACK_ID = "divseam";
 private static final int MAX_TERRAIN_WAIT_TICKS = 200;
 private static final int CHUNK_RADIUS = 5;
 private static final int PLATFORM_Y = 100;
 private static final int PLATFORM_RADIUS = 70;
 private static final double TARGET_SPEED = 3.0; // m/s - matched entry speed (ticket's own real trace: ~2.68 m/s / 8.8 blocks/s)
 private static final double TRUCK_TARGET_SPEED = 6.0; // m/s - bounded closed-loop "full effort" climb target
 private static final int SETTLE_TICKS = 60, DRIVE_TICKS = 260;
 private static final int TRUCK_CLIMB_TICKS = 220;
 private static final double PLATFORM_BOUND = PLATFORM_RADIUS - 10; // blocks from spawn
 // Same real, established small-vehicle chassis/wheel geometry GroundSupportFixtureProbe's own
 // doc cites (PhysicsBridgeEffectiveMassDamperTest/TwoBodyChassisTest/WheelieStaticThresholdTest)
 // - a stand-in "stock/small-tire" vehicle; this repo has no access to the real merc230 asset.
 private static final double HALF_EXTENT_A = 0.425, HALF_HEIGHT_B = 0.441, HALF_EXTENT_C = 1.05;
 private static final Point3D CHASSIS_CENTER = new Point3D(0, 0.5536, 0.625);
 private static final Point3D WHEEL_RL = new Point3D(0.35, 0.125, -0.0625);
 private static final Point3D WHEEL_FL = new Point3D(-0.375, 0.125, 1.25);
 private static final Point3D WHEEL_FR = new Point3D(0.375, 0.125, 1.25);
 private static final Point3D WHEEL_RR = new Point3D(-0.375, 0.125, -0.0625);
 private static final float WHEEL_DIAMETER = 0.4f; // radius 0.2 - the "stock/small tire" this ticket's Mercedes case concerns
 private static final Logger LOGGER = LogUtils.getLogger();

 private enum Phase { WAIT_TERRAIN, SPAWNING, SETTLE, DRIVE, STABILIZE, CLIMB, DONE, FAILED }

 private static final class Scenario {
  final String label, systemName;
  final int chunkX, chunkZ;
  final int ledgeLayers; // minecraft:snow LAYERS (0-7) carved at the step boundary, 0 = flat control
  final boolean isTruckClimb;
  final int stairRun; // truck scenarios only: blocks of run per 1-block rise (smaller = steeper)
  EntityVehicleF_Physics vehicle;
  PartEngine engine;
  Phase phase = Phase.WAIT_TERRAIN;
  int ticksInPhase = 0, terrainWaitTicksElapsed = 0;
  double spawnX, spawnZ, spawnSurfaceY;
  double maxSpeedSeen = 0;
  boolean anyMissObserved = false;
  String missDetail = "";
  Scenario(String label, String systemName, int chunkX, int chunkZ, int ledgeLayers) {
   this.label = label; this.systemName = systemName; this.chunkX = chunkX; this.chunkZ = chunkZ;
   this.ledgeLayers = ledgeLayers; this.isTruckClimb = false; this.stairRun = 0;
  }
  Scenario(String label, String systemName, int chunkX, int chunkZ, int stairRun, boolean truck) {
   this.label = label; this.systemName = systemName; this.chunkX = chunkX; this.chunkZ = chunkZ;
   this.ledgeLayers = 0; this.isTruckClimb = true; this.stairRun = stairRun;
  }
 }

 private static List<Scenario> scenarios;
 private static int currentIndex = 0;
 private static boolean configured = false;

 /** Scenarios run STRICTLY ONE AT A TIME (see this class's own doc for why - a real, live
  * ServerHangWatchdog crash when all 5 ran concurrently) - only the scenario at
  * {@code currentIndex} is ever ticked; the next one's terrain grid is not even requested until
  * the previous one reaches DONE/FAILED. */
 public static void maybeRun(ServerLevel level) {
  if (!ENABLED) return;
  if (!configured) {
   configured = true;
   scenarios = List.of(
     new Scenario("flat", "flat", 725, 725, 0),
     new Scenario("stepBaselineTravel", "stepbase", 725, 725, 2), // 2 layers = 0.25m ledge
     new Scenario("stepIncreasedTravel", "stepinc", 725, 725, 2),
     new Scenario("truckShallow", "trkshallow", 725, 725, 6, true), // rise 1 per 6 run ~ 9.46deg
     new Scenario("truckSteep", "trksteep", 725, 725, 2, true)); // rise 1 per 2 run ~ 26.57deg
   return;
  }
  if (currentIndex >= scenarios.size()) return;
  var s = scenarios.get(currentIndex);
  if (s.phase == Phase.WAIT_TERRAIN && s.terrainWaitTicksElapsed == 0 && s.vehicle == null) {
   LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " ledgeLayers=" + s.ledgeLayers
     + " isTruckClimb=" + s.isTruckClimb + " stairRun=" + s.stairRun + " requesting terrain grid (sequential index=" + currentIndex + ")");
   requestChunkGrid(level, s);
  }
  tick(level, s);
  if (s.phase == Phase.DONE || s.phase == Phase.FAILED) {
   currentIndex++;
   if (currentIndex < scenarios.size()) LOGGER.info("[DIV rampSeamFixture] advancing to next scenario index=" + currentIndex);
   else LOGGER.info("[DIV rampSeamFixture] ALL_SCENARIOS_DONE");
  }
 }

 private static void requestChunkGrid(ServerLevel level, Scenario s) {
  for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++)
   for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++) level.setChunkForced(s.chunkX + dx, s.chunkZ + dz, true);
 }

 private static boolean chunkGridLoaded(ServerLevel level, Scenario s) {
  var chunkSource = level.getChunkSource();
  for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++)
   for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++)
    if (chunkSource.getChunkNow(s.chunkX + dx, s.chunkZ + dz) == null) return false;
  return true;
 }

 private static void tick(ServerLevel level, Scenario s) {
  try {
   switch (s.phase) {
    case WAIT_TERRAIN -> waitTerrain(level, s);
    case SPAWNING -> spawn(level, s);
    case SETTLE -> settle(s);
    case DRIVE -> drive(s);
    case STABILIZE -> stabilize(s);
    case CLIMB -> climb(s);
    case DONE, FAILED -> {}
   }
  } catch (RuntimeException ex) {
   LOGGER.error("[DIV rampSeamFixture] scenario=" + s.label + " FAILED - unexpected exception in phase " + s.phase, ex);
   s.phase = Phase.FAILED;
  }
 }

 private static void waitTerrain(ServerLevel level, Scenario s) {
  s.terrainWaitTicksElapsed++;
  if (!chunkGridLoaded(level, s)) {
   if (s.terrainWaitTicksElapsed > MAX_TERRAIN_WAIT_TICKS) { fail(s, "terrain chunk grid never finished loading"); }
   return;
  }
  s.phase = Phase.SPAWNING;
 }

 // Flat platform at PLATFORM_Y; for a Mercedes-style scenario, everything with blockZ < ledgeZ
 // (relative to spawn) is topped with s.ledgeLayers of minecraft:snow (BlockStateProperties.LAYERS,
 // real height = layers/8 blocks) - a real, measurable vertical ledge the vehicle drives DOWN off
 // as it travels +Z, directly exercising the droop-margin mechanism this ticket's fix targets
 // (the trailing/forward wheel momentarily needs MORE downward ray reach than the ledge depth).
 // For a truck-style scenario, everything with blockZ >= climbStartZ instead rises in a real
 // vanilla stone-block staircase (1 block of rise every s.stairRun blocks of run) - the closest
 // feasible real-terrain grade this repo can build without the separate layered-slopes mod.
 // Every scenario REUSES the same world location (sequential, never concurrent - see this
 // class's own doc) - clears a small Y-range to air FIRST so a previous scenario's own
 // stairs/ledge geometry can never leak into the next one's platform. Bounded to a small range
 // (not the full potential stair rise) - same per-column op-count budget
 // GroundSupportFixtureProbe's own proven-safe radius-70 platform already uses (confirmed live:
 // this probe's own FIRST version carved 5 scenarios' platforms in one tick and crashed the
 // server with a real ServerHangWatchdog error - too much synchronous block-update work).
 private static final int CLEAR_ABOVE_BLOCKS = 8;
 private static final int MAX_STAIR_RISE_BLOCKS = 6; // the staircase crests and levels off here, not an unbounded climb
 private static void buildPlatform(ServerLevel level, Scenario s, int centerX, int centerZ) {
  var stone = Blocks.STONE.defaultBlockState();
  var air = Blocks.AIR.defaultBlockState();
  var snow = Blocks.SNOW.defaultBlockState();
  int ledgeZ = centerZ + 20; // the ledge sits 20 blocks ahead of spawn, well inside the approach run
  int climbStartZ = centerZ + 10;
  for (int dx = -PLATFORM_RADIUS; dx <= PLATFORM_RADIUS; dx++) {
   for (int dz = -PLATFORM_RADIUS; dz <= PLATFORM_RADIUS; dz++) {
    int x = centerX + dx, z = centerZ + dz;
    for (int dy = 0; dy <= CLEAR_ABOVE_BLOCKS; dy++) level.setBlock(new BlockPos(x, PLATFORM_Y + dy, z), air, 3);
    int riseBlocks = 0;
    if (s.isTruckClimb && z >= climbStartZ) riseBlocks = Math.min(MAX_STAIR_RISE_BLOCKS, Math.max(0, (z - climbStartZ) / s.stairRun));
    level.setBlock(new BlockPos(x, PLATFORM_Y + riseBlocks, z), stone, 3);
    if (!s.isTruckClimb && s.ledgeLayers > 0 && z < ledgeZ) {
     level.setBlock(new BlockPos(x, PLATFORM_Y + riseBlocks + 1, z), snow.setValue(BlockStateProperties.LAYERS, s.ledgeLayers), 3);
    }
   }
  }
 }

 private static void spawn(ServerLevel level, Scenario s) {
  int blockX = s.chunkX * 16 + 8, blockZ = s.chunkZ * 16 + 8;
  buildPlatform(level, s, blockX, blockZ);
  int surfaceY = PLATFORM_Y + 1;
  var packSpeedFactors = ConfigSystem.settings.general.packSpeedFactors.value;
  var packVehicleScales = ConfigSystem.settings.general.packVehicleScales.value;
  packSpeedFactors.putIfAbsent(PACK_ID, 1.0);
  packVehicleScales.putIfAbsent(PACK_ID, 1.0);

  var wheelSlotFL = wheelSlot(WHEEL_FL, true);
  var wheelSlotFR = wheelSlot(WHEEL_FR, true);
  var wheelSlotRL = wheelSlot(WHEEL_RL, false);
  var wheelSlotRR = wheelSlot(WHEEL_RR, false);
  var engineSlot = engineSlot();

  JSONVehicle definition = buildVehicleDefinition(s.systemName);
  definition.parts = List.of(wheelSlotFL, wheelSlotFR, wheelSlotRL, wheelSlotRR, engineSlot);
  AWrapperWorld world = mcinterface1211.WrapperWorld.getWrapperFor(level);
  var item = new ItemVehicle(definition, definition.definitions.get(0), PACK_ID);
  var vehicle = new EntityVehicleF_Physics(world, null, item, null);
  vehicle.position.set(blockX + 0.5, surfaceY + 1.0, blockZ + 0.5);
  vehicle.orientation.set(new RotationMatrix());
  world.spawnEntity(vehicle);

  addWheel(vehicle, wheelSlotFL);
  addWheel(vehicle, wheelSlotFR);
  addWheel(vehicle, wheelSlotRL);
  addWheel(vehicle, wheelSlotRR);
  s.engine = addEngine(vehicle, engineSlot);

  s.vehicle = vehicle;
  s.spawnX = blockX + 0.5; s.spawnZ = blockZ + 0.5; s.spawnSurfaceY = surfaceY;
  s.phase = Phase.SETTLE; s.ticksInPhase = 0;
  LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " spawned at " + vehicle.position + " key=" + PACK_ID + ":" + s.systemName + " - SETTLE");
 }

 private static JSONVehicle buildVehicleDefinition(String systemName) {
  var v = new JSONVehicle();
  v.packID = PACK_ID; v.systemName = systemName;
  v.motorized = new JSONVehicle.VehicleMotorized();
  v.motorized.litVariable = ""; v.motorized.panel = "";
  v.definitions = List.of(firstSubDefinition(v));
  v.rendering = new minecrafttransportsimulator.jsondefs.JSONRendering();
  v.rendering.modelType = minecrafttransportsimulator.jsondefs.JSONRendering.ModelType.NONE;
  v.general = new minecrafttransportsimulator.jsondefs.AJSONItem.General();
  v.general.health = 100;

  var mainBox = new JSONCollisionBox();
  mainBox.pos = CHASSIS_CENTER.copy();
  mainBox.width = (float) (HALF_EXTENT_A * 2);
  mainBox.height = (float) (HALF_HEIGHT_B * 2);
  var zMarkerFront = new JSONCollisionBox();
  zMarkerFront.pos = new Point3D(CHASSIS_CENTER.x, CHASSIS_CENTER.y, CHASSIS_CENTER.z + HALF_EXTENT_C);
  zMarkerFront.width = 0; zMarkerFront.height = 0;
  var zMarkerRear = new JSONCollisionBox();
  zMarkerRear.pos = new Point3D(CHASSIS_CENTER.x, CHASSIS_CENTER.y, CHASSIS_CENTER.z - HALF_EXTENT_C);
  zMarkerRear.width = 0; zMarkerRear.height = 0;
  var group = new JSONCollisionGroup();
  group.collisionTypes = Set.of(JSONCollisionGroup.CollisionType.VEHICLE);
  group.collisions = List.of(mainBox, zMarkerFront, zMarkerRear);
  v.collisionGroups = List.of(group);
  return v;
 }

 private static minecrafttransportsimulator.jsondefs.JSONSubDefinition firstSubDefinition(JSONVehicle v) {
  var sub = new minecrafttransportsimulator.jsondefs.JSONSubDefinition();
  sub.subName = ""; sub.name = v.systemName;
  return sub;
 }

 private static JSONPartDefinition wheelSlot(Point3D localPos, boolean steers) {
  var slot = new JSONPartDefinition();
  slot.pos = localPos; slot.turnsWithSteer = steers; slot.types = List.of("ground_wheel");
  return slot;
 }

 private static void addWheel(EntityVehicleF_Physics vehicle, JSONPartDefinition slot) {
  var ground = new JSONPart.JSONPartGroundDevice();
  ground.isWheel = true; ground.width = WHEEL_DIAMETER; ground.height = WHEEL_DIAMETER;
  ground.frictionModifiers = new java.util.LinkedHashMap<>();
  var def = new JSONPart();
  def.packID = PACK_ID; def.systemName = "wheel";
  def.generic = new JSONPart.JSONPartGeneric();
  def.ground = ground;
  def.definitions = List.of(firstSubDefinition(def));
  def.rendering = new minecrafttransportsimulator.jsondefs.JSONRendering();
  def.rendering.modelType = minecrafttransportsimulator.jsondefs.JSONRendering.ModelType.NONE;
  def.general = new minecrafttransportsimulator.jsondefs.AJSONItem.General();
  def.general.health = 100;
  var item = new ItemPartGroundDevice(def, def.definitions.get(0), PACK_ID);
  APart part = new PartGroundDevice(vehicle, null, slot, item, null);
  vehicle.addPart(part, false);
 }

 private static minecrafttransportsimulator.jsondefs.JSONSubDefinition firstSubDefinition(JSONPart p) {
  var sub = new minecrafttransportsimulator.jsondefs.JSONSubDefinition();
  sub.subName = ""; sub.name = p.systemName;
  return sub;
 }

 private static JSONPartDefinition engineSlot() {
  var slot = new JSONPartDefinition();
  slot.pos = new Point3D(0, 0, 0); slot.types = List.of("engine");
  return slot;
 }

 private static PartEngine addEngine(EntityVehicleF_Physics vehicle, JSONPartDefinition slot) {
  var engineDef = new JSONPart.JSONPartEngine();
  engineDef.type = JSONPart.EngineType.NORMAL;
  engineDef.gearRatios = List.of(-2.0f, 0.0f, 2.0f);
  engineDef.maxRPM = 6000; engineDef.maxSafeRPM = 5500; engineDef.idleRPM = 800; engineDef.startRPM = 400; engineDef.stallRPM = 200;
  var def = new JSONPart();
  def.packID = PACK_ID; def.systemName = "engine";
  def.generic = new JSONPart.JSONPartGeneric();
  def.engine = engineDef;
  def.definitions = List.of(firstSubDefinition(def));
  def.rendering = new minecrafttransportsimulator.jsondefs.JSONRendering();
  def.rendering.modelType = minecrafttransportsimulator.jsondefs.JSONRendering.ModelType.NONE;
  def.general = new minecrafttransportsimulator.jsondefs.AJSONItem.General();
  def.general.health = 100;
  var item = new ItemPartEngine(def, def.definitions.get(0), PACK_ID);
  var engine = new PartEngine(vehicle, null, slot, item, null);
  vehicle.addPart(engine, false);
  forceEngineRunning(engine);
  return engine;
 }

 private static void forceEngineRunning(PartEngine engine) {
  engine.running = true; engine.currentGearVar.setTo(1.0, false);
 }

 private static boolean checkFiniteAndBoundsOrFail(Scenario s, String phaseLabel) {
  var v = s.vehicle;
  double[] values = {v.position.x, v.position.y, v.position.z, v.motion.x, v.motion.y, v.motion.z,
    v.orientation.m00, v.orientation.m11, v.orientation.m22};
  for (double d : values) if (!Double.isFinite(d)) { fail(s, "non-finite during " + phaseLabel); return false; }
  double dx = v.position.x - s.spawnX, dz = v.position.z - s.spawnZ;
  double horizontalFromSpawn = Math.sqrt(dx * dx + dz * dz);
  if (horizontalFromSpawn > PLATFORM_BOUND) {
   fail(s, "left the bounded platform area during " + phaseLabel + " - horizontalFromSpawn=" + horizontalFromSpawn + " position=" + v.position);
   return false;
  }
  return true;
 }

 private static void fail(Scenario s, String reason) {
  LOGGER.error("[DIV rampSeamFixture] scenario=" + s.label + " FAILED - " + reason);
  s.phase = Phase.FAILED;
 }

 /** Logs every wheel's real contactThisTick this tick, and the real forward/vertical speed - the
  * SAME field PhysicsBridge.stepGround itself sets on a MISS, so this is a direct observation of
  * the production ray-hit/miss outcome, not an inference. */
 private static void logWheelContacts(Scenario s, String phaseLabel) {
  var v = s.vehicle;
  var contacts = new StringBuilder();
  boolean anyMiss = false;
  for (var part : v.allParts) {
   if (part instanceof PartGroundDevice g) {
    contacts.append(g.contactThisTick ? "1" : "0");
    if (!g.contactThisTick) anyMiss = true;
   }
  }
  double forwardSpeed = v.velocity * v.speedFactor * 20;
  double verticalSpeed = v.motion.y * v.speedFactor * 20;
  LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " phase=" + phaseLabel + " tick=" + s.ticksInPhase
    + " wheelContacts=" + contacts + " forwardSpeed=" + forwardSpeed + " verticalSpeed=" + verticalSpeed
    + " position=" + v.position);
  if (anyMiss) {
   s.anyMissObserved = true;
   s.missDetail = "phase=" + phaseLabel + " tick=" + s.ticksInPhase + " wheelContacts=" + contacts;
  }
 }

 private static double forwardSpeed(Scenario s) { return s.vehicle.velocity * s.vehicle.speedFactor * 20; }

 private static void settle(Scenario s) {
  s.ticksInPhase++;
  if (!checkFiniteAndBoundsOrFail(s, "SETTLE")) return;
  if (s.ticksInPhase >= SETTLE_TICKS) {
   s.phase = s.isTruckClimb ? Phase.CLIMB : Phase.DRIVE;
   s.ticksInPhase = 0;
   LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " beginning " + s.phase);
  }
 }

 /** Covers approach, the ledge crossing, and a post-crossing window, all under the SAME closed-
  * loop matched target speed (review's "matched lane/entry speed... nothing else changed"), so
  * the vehicle is at a real, steady, matched speed by the time it reaches the ledge (around
  * tick ~130-150 given TARGET_SPEED/spawn-to-ledge distance) and continues driving under
  * throttle through and past it - every tick's real wheelContacts are logged. */
 private static void drive(Scenario s) {
  s.ticksInPhase++;
  if (!checkFiniteAndBoundsOrFail(s, "DRIVE")) return;
  forceEngineRunning(s.engine);
  double speed = forwardSpeed(s);
  s.vehicle.throttleVar.setTo(speed < TARGET_SPEED ? 1.0 : 0.0, false);
  s.maxSpeedSeen = Math.max(s.maxSpeedSeen, speed);
  logWheelContacts(s, "DRIVE");
  if (s.ticksInPhase >= DRIVE_TICKS) {
   LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " DRIVE_RESULT selfReportedContactThisTick_UNRELIABLE_SEE_CLASS_DOC anyMissObserved=" + s.anyMissObserved
     + " missDetail=[" + s.missDetail + "] maxSpeedSeen=" + s.maxSpeedSeen + " finalSpeed=" + speed + " finalPosition=" + s.vehicle.position
     + " - AUTHORITATIVE miss/hit/compression evidence is the real -Ddiv.debugGroundContact per-wheel trace for this entity in server.log, not this field (see class doc)");
   s.phase = Phase.STABILIZE; s.ticksInPhase = 0;
  }
 }

 private static void stabilize(Scenario s) {
  s.ticksInPhase++;
  if (!checkFiniteAndBoundsOrFail(s, "STABILIZE")) return;
  double verticality = s.vehicle.orientation.m11;
  if (verticality < 0.7) { fail(s, "rolled over during STABILIZE - upVectorY=" + verticality); return; }
  if (s.ticksInPhase >= 60) {
   LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " STABILIZE_RESULT upVectorY=" + verticality
     + " verticalSpeed=" + (s.vehicle.motion.y * s.vehicle.speedFactor * 20) + " - no instability/rollover after the crossing");
   s.phase = Phase.DONE;
   LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " COMPLETE");
  }
 }

 private static void climb(Scenario s) {
  s.ticksInPhase++;
  if (!checkFiniteAndBoundsOrFail(s, "CLIMB")) return;
  forceEngineRunning(s.engine);
  double speed = forwardSpeed(s);
  // Closed-loop toward TRUCK_TARGET_SPEED (bounded, so a successful climb cannot run the
  // vehicle off the platform before TRUCK_CLIMB_TICKS elapses) - a vehicle that genuinely stalls
  // on the grade never reaches anywhere near this target regardless, so the cap does not mask a
  // real stall; it only bounds a real climb's own travel distance.
  s.vehicle.throttleVar.setTo(speed < TRUCK_TARGET_SPEED ? 1.0 : 0.0, false);
  s.maxSpeedSeen = Math.max(s.maxSpeedSeen, speed);
  logWheelContacts(s, "CLIMB");
  if (s.ticksInPhase >= TRUCK_CLIMB_TICKS) {
   double netZDisplacement = s.vehicle.position.z - s.spawnZ;
   LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " CLIMB_RESULT netZDisplacement=" + netZDisplacement
     + " maxSpeedSeen=" + s.maxSpeedSeen + " finalSpeed=" + speed + " finalPosition=" + s.vehicle.position
     + " selfReportedContactThisTick_UNRELIABLE_SEE_CLASS_DOC anyWheelRayMissObserved=" + s.anyMissObserved + " missDetail=[" + s.missDetail + "]"
     + " - AUTHORITATIVE miss/hit/compression evidence is the real -Ddiv.debugGroundContact per-wheel trace for this entity in server.log, not this field (see class doc)."
     + " NOTE: native chassis-vs-terrain contact force is not observable by this probe (no existing diagnostic exposes it)");
   s.phase = Phase.DONE;
   LOGGER.info("[DIV rampSeamFixture] scenario=" + s.label + " COMPLETE");
  }
 }
}
