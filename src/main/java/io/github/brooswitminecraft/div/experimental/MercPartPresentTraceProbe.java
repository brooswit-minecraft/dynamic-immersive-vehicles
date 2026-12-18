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
import minecrafttransportsimulator.jsondefs.JSONAnimationDefinition;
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
import org.slf4j.Logger;
import java.util.List;
import java.util.Set;

/**
 * MINECRAFT-629 (John, Jira comment 58114): TEMPORARY, BOUNDED diagnostic only - NOT a fix, NOT
 * part of PR #60's shipped ray-reach fix, and not a permanent feature. Builds a real, minimal
 * synthetic vehicle whose part-slot structure deliberately MIRRORS the real, confirmed-on-disk
 * merc230.json structure John quoted (Jira 58114): four {@code ground_wheel} parts in slots 1-4
 * (JSON 1-indexed; {@code definition.parts} indices 0-3), an engine in slot 5, an always-visible
 * "interior floor" collision group (bottom at the real pack's own quoted -0.1875), and four
 * SEPARATE collision groups each gated by exactly one literal {@code part_present_1}/{@code _2}/
 * {@code _3}/{@code _4} VISIBILITY animation with {@code clampMin=clampMax=0} (visible only when
 * that variable reads exactly 0, i.e. "wheel absent") reaching down to the real pack's own quoted
 * -0.47 fallback depth - the exact structure John confirmed, used here to directly OBSERVE the
 * live evaluation this ticket's static code reading alone could not settle: once all four real
 * wheels are actually attached (same as the real, reported incident), does {@code part_present_N}
 * correctly resolve to "present" (excluding the -0.47 fallback, leaving only the -0.1875 floor),
 * or does it stay stuck/misresolve, reproducing John's real symptom?
 *
 * <p>Uses {@code PhysicsBridge.DIAGNOSTIC_CHASSIS_GROUP_VISIBILITY_TRACE}'s own per-group
 * include/exclude/variable/value log line (opt-in via the SAME
 * {@code -Ddiv.diagnosticChassisGroupVisibilityTrace=true} flag this probe also requires) for the
 * actual evidence; this class only builds the real vehicle and lets real ticks run so that
 * diagnostic has something real to observe. Opt-in via
 * {@code -Ddiv.experimentalMercPartPresentTraceProbe=true} - OFF by default, never runs during
 * normal play. Safe to delete this whole class (and its {@code DynamicImmersiveVehicles}
 * registration) once this ticket's live question is answered.
 */
public final class MercPartPresentTraceProbe {
 private MercPartPresentTraceProbe() {}
 private static final boolean ENABLED = Boolean.getBoolean("div.experimentalMercPartPresentTraceProbe");
 private static final String PACK_ID = "divmercslot";
 private static final int MAX_TERRAIN_WAIT_TICKS = 200;
 private static final int CHUNK_RADIUS = 4;
 private static final int PLATFORM_Y = 100;
 private static final int PLATFORM_RADIUS = 20;
 private static final int SETTLE_TICKS = 120;
 // Real, confirmed-on-disk merc230.json wheel-mount positions (Jira 58114/58111) - X+-0.90625,
 // Z-0.03125 (rear) / Z3.1875 (front). Chassis geometry otherwise reuses RampSeamFixtureProbe's
 // own established small-vehicle box (illustrative, not merc230's own real hull - this probe
 // only needs a REAL chassis-geometry union to exist, not to match the real hull's own exact
 // shape, since the question under test is slot-index/switchbox resolution, not hull size).
 private static final double HALF_EXTENT_A = 0.425, HALF_HEIGHT_B = 0.441, HALF_EXTENT_C = 1.05;
 private static final Point3D CHASSIS_CENTER = new Point3D(0, 0.5536, 0.625);
 private static final Point3D WHEEL_RL = new Point3D(0.90625, 0.125, -0.03125);
 private static final Point3D WHEEL_FL = new Point3D(-0.90625, 0.125, 3.1875);
 private static final Point3D WHEEL_FR = new Point3D(0.90625, 0.125, 3.1875);
 private static final Point3D WHEEL_RR = new Point3D(-0.90625, 0.125, -0.03125);
 private static final float WHEEL_DIAMETER = 0.66f; // radius .33, John's confirmed real value
 private static final double INTERIOR_FLOOR_BOTTOM = -0.1875; // real, quoted
 private static final double FALLBACK_BOTTOM = -0.47; // real, quoted
 private static final Logger LOGGER = LogUtils.getLogger();

 /**
  * MINECRAFT-629 (John, Jira 58131): "the synthetic pass does not explain the real -0.47 hull" -
  * the first probe run only ever exercised a FRESHLY-SPAWNED vehicle (parts added synchronously,
  * same tick as construction). This flag switches to the SAVED-WORLD-REJOIN path instead: this
  * run does NOT spawn anything at all - it only force-loads the same chunk grid a PRIOR run
  * (with this flag OFF) already spawned/settled/saved a vehicle in, then logs every tick for a
  * bounded window right after the world/chunk loads, so the real persisted vehicle's own
  * re-attach ordering (chassis multipart entity vs. its four separately-persisted wheel child
  * entities) can be observed exactly as it happens, not just at steady state. Requires an actual
  * two-process save-then-restart cycle (this flag OFF, let it SETTLE and get stopped cleanly via
  * a real "stop" command so the world saves; then this flag ON, same {@code run/world}
  * directory, fresh JVM) - a single process cannot "rejoin" its own still-running world, so this
  * is only meaningful across two separate {@code gradle runServer} invocations against the same
  * world save.
  */
 private static final boolean REJOIN_MODE = Boolean.getBoolean("div.experimentalMercPartPresentTraceProbeRejoinMode");
 private static final int REJOIN_OBSERVE_TICKS = 100;

 private enum Phase { WAIT_TERRAIN, SPAWNING, SETTLE, REJOIN_OBSERVE, DONE, FAILED }
 private static EntityVehicleF_Physics vehicle;
 private static PartEngine engine;
 private static Phase phase = Phase.WAIT_TERRAIN;
 private static int ticksInPhase = 0, terrainWaitTicksElapsed = 0;
 private static final int chunkX = 900, chunkZ = 900;

 public static void maybeRun(ServerLevel level) {
  if (!ENABLED || phase == Phase.DONE || phase == Phase.FAILED) return;
  try {
   switch (phase) {
    case WAIT_TERRAIN -> waitTerrain(level);
    case SPAWNING -> spawn(level);
    case SETTLE -> settle();
    case REJOIN_OBSERVE -> rejoinObserve(level);
    case DONE, FAILED -> {}
   }
  } catch (RuntimeException ex) {
   LOGGER.error("[DIV mercPartPresentTraceProbe] FAILED - unexpected exception in phase " + phase, ex);
   phase = Phase.FAILED;
  }
 }

 private static int rejoinTicksObserved = 0;
 private static void rejoinObserve(ServerLevel level) {
  rejoinTicksObserved++;
  // Deliberately does NOT try to locate/cast the persisted EntityVehicleF_Physics itself here -
  // MTS's real vanilla-side entity is a separate bridge/builder wrapper, not a direct Java
  // subtype of net.minecraft.world.entity.Entity (confirmed: `instanceof EntityVehicleF_Physics`
  // against a vanilla Entity is a compile error - genuinely unrelated hierarchies, not merely
  // inconvenient). The real evidence this mode needs - chassisCornerGroundClearanceReceipt/
  // diagnosticChassisGroupVisibilityTrace/classify/chassisReceipt - already fires automatically,
  // every tick, for ANY active vehicle server-wide, as part of DIV's own real
  // PhysicsBridge.active()/Body.stepGround path - this method only needs to log a tick counter
  // so the resulting server.log can be sliced tick-by-tick against those real lines by timestamp.
  if (rejoinTicksObserved == 1 || rejoinTicksObserved % 10 == 0 || rejoinTicksObserved >= REJOIN_OBSERVE_TICKS) {
   LOGGER.info("[DIV mercPartPresentTraceProbe] REJOIN_MODE tick=" + rejoinTicksObserved);
  }
  if (rejoinTicksObserved >= REJOIN_OBSERVE_TICKS) {
   phase = Phase.DONE;
   LOGGER.info("[DIV mercPartPresentTraceProbe] COMPLETE (REJOIN_MODE)");
  }
 }

 private static void requestChunkGrid(ServerLevel level) {
  for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++)
   for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++) level.setChunkForced(chunkX + dx, chunkZ + dz, true);
 }

 private static boolean chunkGridLoaded(ServerLevel level) {
  var chunkSource = level.getChunkSource();
  for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++)
   for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++)
    if (chunkSource.getChunkNow(chunkX + dx, chunkZ + dz) == null) return false;
  return true;
 }

 private static void waitTerrain(ServerLevel level) {
  if (terrainWaitTicksElapsed == 0) { LOGGER.info("[DIV mercPartPresentTraceProbe] requesting terrain grid"); requestChunkGrid(level); }
  terrainWaitTicksElapsed++;
  if (!chunkGridLoaded(level)) {
   if (terrainWaitTicksElapsed > MAX_TERRAIN_WAIT_TICKS) { fail("terrain chunk grid never finished loading"); }
   return;
  }
  phase = REJOIN_MODE ? Phase.REJOIN_OBSERVE : Phase.SPAWNING;
 }

 private static void buildFlatPlatform(ServerLevel level, int centerX, int centerZ) {
  var stone = Blocks.STONE.defaultBlockState();
  var air = Blocks.AIR.defaultBlockState();
  for (int dx = -PLATFORM_RADIUS; dx <= PLATFORM_RADIUS; dx++) {
   for (int dz = -PLATFORM_RADIUS; dz <= PLATFORM_RADIUS; dz++) {
    level.setBlock(new BlockPos(centerX + dx, PLATFORM_Y, centerZ + dz), stone, 3);
    for (int dy = 1; dy <= 6; dy++) level.setBlock(new BlockPos(centerX + dx, PLATFORM_Y + dy, centerZ + dz), air, 3);
   }
  }
 }

 private static void spawn(ServerLevel level) {
  int blockX = chunkX * 16 + 8, blockZ = chunkZ * 16 + 8;
  buildFlatPlatform(level, blockX, blockZ);
  int surfaceY = PLATFORM_Y + 1;
  ConfigSystem.settings.general.packSpeedFactors.value.putIfAbsent(PACK_ID, 1.0);
  ConfigSystem.settings.general.packVehicleScales.value.putIfAbsent(PACK_ID, 1.0);

  var wheelSlotFL = wheelSlot(WHEEL_FL, true);
  var wheelSlotFR = wheelSlot(WHEEL_FR, true);
  var wheelSlotRL = wheelSlot(WHEEL_RL, false);
  var wheelSlotRR = wheelSlot(WHEEL_RR, false);
  var engineSlot = new JSONPartDefinition();
  engineSlot.pos = new Point3D(0, 0, 0);
  engineSlot.types = List.of("engine");

  JSONVehicle definition = buildVehicleDefinition();
  // Real merc230 order (Jira 58114): wheel mounts in slots 1-4 (indices 0-3), engine in slot 5
  // (index 4) - this exact order is WHY part_present_1.._4 ought to map onto the four wheels, not
  // past them, if the live resolution is working as John's confirmed on-disk file expects.
  definition.parts = List.of(wheelSlotFL, wheelSlotFR, wheelSlotRL, wheelSlotRR, engineSlot);
  AWrapperWorld world = mcinterface1211.WrapperWorld.getWrapperFor(level);
  var item = new ItemVehicle(definition, definition.definitions.get(0), PACK_ID);
  var v = new EntityVehicleF_Physics(world, null, item, null);
  v.position.set(blockX + 0.5, surfaceY + 1.0, blockZ + 0.5);
  v.orientation.set(new RotationMatrix());
  world.spawnEntity(v);

  addWheel(v, wheelSlotFL);
  addWheel(v, wheelSlotFR);
  addWheel(v, wheelSlotRL);
  addWheel(v, wheelSlotRR);
  engine = addEngine(v, engineSlot);

  vehicle = v;
  phase = Phase.SETTLE; ticksInPhase = 0;
  LOGGER.info("[DIV mercPartPresentTraceProbe] spawned at " + v.position + " key=" + PACK_ID + ":flat"
    + " - all four wheels attached BEFORE this probe's own first tick, matching DIV's real"
    + " activation gating (Classification requires installed ground devices before Body ever"
    + " constructs/queries computeChassisBounds at all) - SETTLE");
 }

 private static JSONVehicle buildVehicleDefinition() {
  var v = new JSONVehicle();
  v.packID = PACK_ID; v.systemName = "flat";
  v.motorized = new JSONVehicle.VehicleMotorized();
  v.motorized.litVariable = ""; v.motorized.panel = "";
  v.definitions = List.of(firstSubDefinition(v));
  v.rendering = new minecrafttransportsimulator.jsondefs.JSONRendering();
  v.rendering.modelType = minecrafttransportsimulator.jsondefs.JSONRendering.ModelType.NONE;
  v.general = new minecrafttransportsimulator.jsondefs.AJSONItem.General();
  v.general.health = 100;

  // Group 0: "interior floor" - always visible (no animations), real quoted bottom -0.1875.
  var floorBox = new JSONCollisionBox();
  floorBox.pos = new Point3D(0, INTERIOR_FLOOR_BOTTOM + 0.5, 0);
  floorBox.width = 2.0f; floorBox.height = 1.0f;
  var floorGroup = new JSONCollisionGroup();
  floorGroup.collisionTypes = Set.of(JSONCollisionGroup.CollisionType.VEHICLE);
  floorGroup.collisions = List.of(floorBox);

  // Groups 1-4: one per corner, each gated by its OWN literal part_present_N (N=1..4, matching
  // John's confirmed real variable names exactly), clampMin=clampMax=0 ("visible only when
  // value==0, i.e. wheel absent"), real quoted fallback bottom -0.47.
  List<JSONCollisionGroup> groups = new java.util.ArrayList<>();
  groups.add(floorGroup);
  Point3D[] corners = {WHEEL_RL, WHEEL_FL, WHEEL_FR, WHEEL_RR};
  for (int i = 0; i < 4; i++) {
   var box = new JSONCollisionBox();
   box.pos = new Point3D(corners[i].x, FALLBACK_BOTTOM + 0.3, corners[i].z);
   box.width = 0.6f; box.height = 0.6f;
   var animation = new JSONAnimationDefinition();
   animation.animationType = JSONAnimationDefinition.AnimationComponentType.VISIBILITY;
   animation.variable = "part_present_" + (i + 1);
   animation.clampMin = 0.0;
   animation.clampMax = 0.0;
   var group = new JSONCollisionGroup();
   group.collisionTypes = Set.of(JSONCollisionGroup.CollisionType.VEHICLE);
   group.collisions = List.of(box);
   group.animations = List.of(animation);
   groups.add(group);
  }
  v.collisionGroups = groups;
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

 private static void addWheel(EntityVehicleF_Physics v, JSONPartDefinition slot) {
  var ground = new JSONPart.JSONPartGroundDevice();
  ground.isWheel = true; ground.width = WHEEL_DIAMETER; ground.height = WHEEL_DIAMETER;
  ground.frictionModifiers = new java.util.LinkedHashMap<>();
  var def = new JSONPart();
  def.packID = PACK_ID; def.systemName = "wheel";
  def.generic = new JSONPart.JSONPartGeneric();
  def.ground = ground;
  def.definitions = List.of(firstSubDefinitionPart(def));
  def.rendering = new minecrafttransportsimulator.jsondefs.JSONRendering();
  def.rendering.modelType = minecrafttransportsimulator.jsondefs.JSONRendering.ModelType.NONE;
  def.general = new minecrafttransportsimulator.jsondefs.AJSONItem.General();
  def.general.health = 100;
  var item = new ItemPartGroundDevice(def, def.definitions.get(0), PACK_ID);
  APart part = new PartGroundDevice(v, null, slot, item, null);
  v.addPart(part, false);
 }

 private static minecrafttransportsimulator.jsondefs.JSONSubDefinition firstSubDefinitionPart(JSONPart p) {
  var sub = new minecrafttransportsimulator.jsondefs.JSONSubDefinition();
  sub.subName = ""; sub.name = p.systemName;
  return sub;
 }

 private static PartEngine addEngine(EntityVehicleF_Physics v, JSONPartDefinition slot) {
  var engineDef = new JSONPart.JSONPartEngine();
  engineDef.type = JSONPart.EngineType.NORMAL;
  engineDef.gearRatios = List.of(-2.0f, 0.0f, 2.0f);
  engineDef.maxRPM = 6000; engineDef.maxSafeRPM = 5500; engineDef.idleRPM = 800; engineDef.startRPM = 400; engineDef.stallRPM = 200;
  var def = new JSONPart();
  def.packID = PACK_ID; def.systemName = "engine";
  def.generic = new JSONPart.JSONPartGeneric();
  def.engine = engineDef;
  def.definitions = List.of(firstSubDefinitionPart(def));
  def.rendering = new minecrafttransportsimulator.jsondefs.JSONRendering();
  def.rendering.modelType = minecrafttransportsimulator.jsondefs.JSONRendering.ModelType.NONE;
  def.general = new minecrafttransportsimulator.jsondefs.AJSONItem.General();
  def.general.health = 100;
  var item = new ItemPartEngine(def, def.definitions.get(0), PACK_ID);
  var eng = new PartEngine(v, null, slot, item, null);
  v.addPart(eng, false);
  eng.running = true; eng.currentGearVar.setTo(1.0, false);
  return eng;
 }

 private static void fail(String reason) {
  LOGGER.error("[DIV mercPartPresentTraceProbe] FAILED - " + reason);
  phase = Phase.FAILED;
 }

 private static void settle() {
  ticksInPhase++;
  var v = vehicle;
  double[] values = {v.position.x, v.position.y, v.position.z, v.motion.x, v.motion.y, v.motion.z};
  for (double d : values) if (!Double.isFinite(d)) { fail("non-finite during SETTLE"); return; }
  if (ticksInPhase % 20 == 0 || ticksInPhase >= SETTLE_TICKS) {
   LOGGER.info("[DIV mercPartPresentTraceProbe] tick=" + ticksInPhase + " position=" + v.position + " motion=" + v.motion
     + " - the real [DIV diagnosticChassisGroupVisibilityTrace] lines for this entity (" + v.uniqueUUID + ") are this probe's actual evidence");
  }
  if (ticksInPhase >= SETTLE_TICKS) {
   phase = Phase.DONE;
   LOGGER.info("[DIV mercPartPresentTraceProbe] COMPLETE");
  }
 }
}
