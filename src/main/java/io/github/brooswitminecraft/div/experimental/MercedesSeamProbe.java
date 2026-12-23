package io.github.brooswitminecraft.div.experimental;

import com.mojang.logging.LogUtils;
import io.github.brooswitminecraft.div.Overrides;
import io.github.brooswitminecraft.div.PhysicsBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.baseclasses.RotationMatrix;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.entities.instances.PartEngine;
import minecrafttransportsimulator.entities.instances.PartGroundDevice;
import minecrafttransportsimulator.entities.instances.PartSeat;
import minecrafttransportsimulator.items.instances.ItemPartEngine;
import minecrafttransportsimulator.items.instances.ItemPartGroundDevice;
import minecrafttransportsimulator.items.instances.ItemPartSeat;
import minecrafttransportsimulator.items.instances.ItemVehicle;
import minecrafttransportsimulator.jsondefs.JSONCollisionBox;
import minecrafttransportsimulator.jsondefs.JSONCollisionGroup;
import minecrafttransportsimulator.jsondefs.JSONPart;
import minecrafttransportsimulator.jsondefs.JSONPartDefinition;
import minecrafttransportsimulator.jsondefs.JSONVehicle;
import minecrafttransportsimulator.mcinterface.AWrapperWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.slf4j.Logger;

/**
 * Investigation-only probe for PR #65's live finding (review 6475808841): the Mercedes stalls
 * nose-first at the bottom seam of the real "4/8/12 sandstone into stone" Slanted ramp with the
 * plain AND the tapered collider. It finds which contact stops it.
 *
 * <p>Each lane holds a real {@code dynamicterrain:layered_sandstone} ramp (layers 4, 8, 12, then a
 * full stone plateau) on a stone floor, with the Layered mods' own slanted collision, and one
 * Mercedes-shaped vehicle: merc230's chassis envelope (lower half 0.75 tall, z -1.406..4.219),
 * its four wheel anchors (front axle z=3.1875, rear axle z=-0.03125), an engine in gear and a
 * seated rider, driven forward with the same throttle rule in every lane. Lanes differ only in
 * wheel radius and the chassis end taper (the job's config sets the taper per vehicle key).
 *
 * <p>It logs the ramp cells' real collision boxes once, then each lane every 10 ticks, and a full
 * CONTACT dump the first time a lane stalls and at the end: each wheel's suspension ray (same
 * anchor and length as PhysicsBridge's), underside points of the front end (gap to the collision
 * top under each point; negative = inside a box), and a short forward cast from the front taper
 * junction and from each front tyre's contact point that names any riser face just ahead.
 * Nothing here changes production code; it only spawns its own vehicles in its own lanes.
 */
public final class MercedesSeamProbe {
 private MercedesSeamProbe() {}
 private static final boolean ENABLED = Boolean.getBoolean("div.experimentalMercedesSeamProbe");
 private static final Logger LOGGER = LogUtils.getLogger();
 private static final String TAG = "[DIV mercedesSeamProbe] ";
 private static final String PACK_ID = "divtest";

 // merc230 (repo pack receipt, see TurnComparisonProbe): chassis envelope and wheel anchors.
 static final double HALF_X = 1.1875, MIN_Y = -0.1875, MAX_Y = 1.3125, MIN_Z = -1.40625, MAX_Z = 4.21875;
 static final double WHEEL_X = 0.90625, FRONT_AXLE_Z = 3.1875, REAR_AXLE_Z = -0.03125;
 static final double LOWER_HALF_HEIGHT = (MAX_Y - MIN_Y) / 2;
 static final double TARGET_SPEED = 3.0; // m/s, throttle on below it
 private static final int X0 = 7400, Z0 = 7000, FLOOR_Y = 180, LANE_SPACING = 12, LANE_HALF_WIDTH = 4;
 private static final int APPROACH_BLOCKS = 3, PLATEAU_BLOCKS = 16, RUNWAY_BLOCKS = 12, CLEAR_HEIGHT = 6;
 // BLOCK_SETTLE_TICKS lets Layered Block Generation finish smoothing newly loaded chunks before any car moves.
 private static final int MAX_CHUNK_WAIT_TICKS = 300, BLOCK_SETTLE_TICKS = 400, MAX_ACTIVATION_TICKS = 200;
 private static final int SETTLE_TICKS = 30, DRIVE_TICKS = 400, STALL_TICKS = 20;
 private static final double CLIMBED_RISE = 0.9;

 private enum Phase { REQUEST, WAIT_CHUNKS, BUILD, WAIT_BLOCKS, SPAWN, WAIT_ACTIVE, SETTLE, DRIVE, DONE }
 private static Phase phase = Phase.REQUEST;
 private static int ticksInPhase = 0;

 private static final class Lane {
  final String name, systemName; final double radius, taperLength, taperRise; final int x;
  double targetSpeed = TARGET_SPEED, bodyLift = 0; int rampHalfWidth = LANE_HALF_WIDTH; double progressAt20 = Double.NEGATIVE_INFINITY;
  EntityVehicleF_Physics vehicle; PartEngine engine; net.minecraft.world.entity.Entity rider;
  double startY, startZ, maxRise = 0, maxNoseZ = Double.NEGATIVE_INFINITY, maxPitch = 0;
  int stallTick = -1, climbTick = -1; boolean climbed = false;
  Lane(String name, String systemName, double radius, double taperLength, double taperRise, int x) {
   this.name = name; this.systemName = systemName; this.radius = radius; this.taperLength = taperLength; this.taperRise = taperRise; this.x = x;
  }
  int seamZ() { return Z0; } // near face of the layers=4 cell
  /** Collider underside for this lane: merc230's, raised by bodyLift (test of more centre clearance). */
  double minY() { return MIN_Y + bodyLift; }
 }
 private static final List<Lane> lanes = new ArrayList<>();
 private static final List<long[]> chunks = new ArrayList<>();

 public static void maybeRun(ServerLevel level) {
  if (!ENABLED || phase == Phase.DONE) return;
  ticksInPhase++;
  try {
   switch (phase) {
    case REQUEST -> { defineLanes(); requestChunks(level); next(Phase.WAIT_CHUNKS); }
    case WAIT_CHUNKS -> {
     if (chunksLoaded(level)) next(Phase.BUILD);
     else if (ticksInPhase > MAX_CHUNK_WAIT_TICKS) fail(level, "chunks never finished loading within " + MAX_CHUNK_WAIT_TICKS + " ticks");
    }
    case BUILD -> { for (Lane lane : lanes) buildLane(level, lane); next(Phase.WAIT_BLOCKS); }
    case WAIT_BLOCKS -> { if (ticksInPhase >= BLOCK_SETTLE_TICKS) { dumpRamp(level, lanes.get(0)); next(Phase.SPAWN); } }
    case SPAWN -> {
     // IV looks these up by pack id while constructing a vehicle (same as TurnComparisonProbe).
     minecrafttransportsimulator.systems.ConfigSystem.settings.general.packSpeedFactors.value.putIfAbsent(PACK_ID, 1.0);
     minecrafttransportsimulator.systems.ConfigSystem.settings.general.packVehicleScales.value.putIfAbsent(PACK_ID, 1.0);
     for (Lane lane : lanes) spawn(level, lane);
     next(Phase.WAIT_ACTIVE);
    }
    case WAIT_ACTIVE -> {
     for (Lane lane : lanes) holdStill(lane);
     if (lanes.stream().allMatch(l -> PhysicsBridge.activeTuning(l.vehicle) != null)) {
      LOGGER.info(TAG + "all " + lanes.size() + " vehicles active after " + ticksInPhase + " ticks; settling");
      next(Phase.SETTLE);
     } else if (ticksInPhase > MAX_ACTIVATION_TICKS) fail(level, "vehicles never became active within " + MAX_ACTIVATION_TICKS + " ticks");
    }
    case SETTLE -> {
     for (Lane lane : lanes) holdStill(lane);
     if (ticksInPhase >= SETTLE_TICKS) {
      for (Lane lane : lanes) {
       lane.startY = lane.vehicle.position.y; lane.startZ = lane.vehicle.position.z;
       var t = PhysicsBridge.activeTuning(lane.vehicle);
       LOGGER.info(TAG + "lane=" + lane.name + " settled at " + fmt(lane.vehicle.position) + " wheelRadius=" + lane.radius
         + " expectedBodyClearance=" + f(lane.radius - (-lane.minY())) + " bodyLift=" + lane.bodyLift + " taperLength=" + lane.taperLength + " taperRise=" + lane.taperRise
         + " mass=" + (t != null ? t.massKg : null) + " suspensionTravel=" + (t != null ? t.suspensionTravel : null) + " driveForce=" + (t != null ? t.driveForce : null));
       logContacts(level, lane, "settled");
      }
      LOGGER.info(TAG + "driving every lane forward (+z), throttle 1.0 below " + TARGET_SPEED + " m/s and 0 above it");
      next(Phase.DRIVE);
     }
    }
    case DRIVE -> {
     for (Lane lane : lanes) drive(level, lane);
     if (ticksInPhase % 10 == 0) for (Lane lane : lanes) if (lane.stallTick < 0 && (lane.climbTick < 0 || ticksInPhase - lane.climbTick <= 20)) logLane(lane);
     boolean allDone = lanes.stream().allMatch(l -> (l.climbed && ticksInPhase - l.climbTick > 40) || (l.stallTick >= 0 && ticksInPhase - l.stallTick > 40));
     if (ticksInPhase >= DRIVE_TICKS || allDone) {
      for (Lane lane : lanes) logContacts(level, lane, "end");
      summarize(); cleanup(level); next(Phase.DONE);
     }
    }
    case DONE -> {}
   }
  } catch (RuntimeException ex) {
   LOGGER.error(TAG + "FAILED - unexpected exception in phase " + phase, ex);
   cleanup(level);
   phase = Phase.DONE;
  }
 }

 private static void next(Phase p) { phase = p; ticksInPhase = 0; }
 private static void fail(ServerLevel level, String reason) { LOGGER.error(TAG + "FAILED - " + reason); cleanup(level); phase = Phase.DONE; }

 private static void defineLanes() {
  int i = 0;
  // Stock merc230 radius 0.33 plain and tapered, then the taper on small and large tyres, then a
  // longer taper whose slope starts behind each axle instead of just ahead of the front one.
  lanes.add(new Lane("r0.33-plain", "seam_plain", 0.33, 0, 0, X0 + LANE_SPACING * i++));
  lanes.add(new Lane("r0.33-taper1.0", "seam_taper", 0.33, 1.0, 0.3, X0 + LANE_SPACING * i++));
  lanes.add(new Lane("r0.25-taper1.0", "seam_taper", 0.25, 1.0, 0.3, X0 + LANE_SPACING * i++));
  lanes.add(new Lane("r0.42-taper1.0", "seam_taper", 0.42, 1.0, 0.3, X0 + LANE_SPACING * i++));
  lanes.add(new Lane("r0.33-taper1.4", "seam_taperlong", 0.33, 1.4, 0.42, X0 + LANE_SPACING * i++));
  lanes.add(new Lane("r0.25-taper1.4", "seam_taperlong", 0.25, 1.4, 0.42, X0 + LANE_SPACING * i++));
  // Live-condition checks: a slow creep onto the seam (1 m/s), and a ramp only three blocks
  // wide with open ground beside it, which changes the Slanted corner heights at its edges.
  Lane creepPlain = new Lane("r0.33-plain-creep", "seam_plain", 0.33, 0, 0, X0 + LANE_SPACING * i++); creepPlain.targetSpeed = 1.0; lanes.add(creepPlain);
  Lane creep = new Lane("r0.33-taper1.0-creep", "seam_taper", 0.33, 1.0, 0.3, X0 + LANE_SPACING * i++); creep.targetSpeed = 1.0; lanes.add(creep);
  Lane narrow = new Lane("r0.33-taper1.0-narrow", "seam_taper", 0.33, 1.0, 0.3, X0 + LANE_SPACING * i++); narrow.rampHalfWidth = 1; lanes.add(narrow);
  // Crest test (JW, Dec 23): small tyres with the whole collider underside raised, to measure how
  // much centre clearance lets them over the crest; plus medium and large tyres with the biggest
  // lift as controls. Probe only, the real merc230 and #65 are unchanged.
  for (double lift : new double[]{0.06, 0.12, 0.18}) lanes.add(lifted("r0.25-taper1.0-lift" + lift, 0.25, lift, X0 + LANE_SPACING * i++));
  lanes.add(lifted("r0.33-taper1.0-lift0.18", 0.33, 0.18, X0 + LANE_SPACING * i++));
  lanes.add(lifted("r0.42-taper1.0-lift0.18", 0.42, 0.18, X0 + LANE_SPACING * i++));
 }

 private static Lane lifted(String name, double radius, double lift, int x) {
  Lane lane = new Lane(name, "seam_taper_lift" + Math.round(lift * 100), radius, 1.0, 0.3, x);
  lane.bodyLift = lift;
  return lane;
 }

 private static int laneMinZ() { return Z0 - APPROACH_BLOCKS - (int) Math.ceil(MAX_Z - MIN_Z) - RUNWAY_BLOCKS; }
 private static int laneMaxZ() { return Z0 + 3 + PLATEAU_BLOCKS; }

 private static void requestChunks(ServerLevel level) {
  // Keep the forced area small: Layered Block Generation 0.4.0 smoothing a newly loaded chunk
  // makes Sable read a neighbour chunk synchronously, which sometimes hangs the server; more
  // chunks means more chances (a two-chunk margin made it hang every time).
  int minCx = Math.floorDiv(X0 - LANE_HALF_WIDTH - 2, 16), maxCx = Math.floorDiv(X0 + LANE_SPACING * (lanes.size() - 1) + LANE_HALF_WIDTH + 2, 16);
  int minCz = Math.floorDiv(laneMinZ() - 2, 16), maxCz = Math.floorDiv(laneMaxZ() + 2, 16);
  for (int cx = minCx; cx <= maxCx; cx++) for (int cz = minCz; cz <= maxCz; cz++) { level.setChunkForced(cx, cz, true); chunks.add(new long[]{cx, cz}); }
  LOGGER.info(TAG + "requested " + chunks.size() + " chunks for " + lanes.size() + " lanes at floor y=" + FLOOR_Y);
 }

 private static boolean chunksLoaded(ServerLevel level) {
  for (long[] c : chunks) if (level.getChunkSource().getChunkNow((int) c[0], (int) c[1]) == null) return false;
  return true;
 }

 private static BlockState layeredSandstone(int layers) {
  Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("dynamicterrain", "layered_sandstone"));
  if (block == Blocks.AIR) throw new IllegalStateException("dynamicterrain:layered_sandstone is not registered - Layered Blocks not loaded");
  var prop = block.getStateDefinition().getProperty("layers");
  if (!(prop instanceof IntegerProperty layersProp)) throw new IllegalStateException("layered_sandstone has no integer 'layers' property");
  return block.defaultBlockState().setValue(layersProp, layers);
 }

 /** Stone floor, air above, then the real ramp: layered sandstone 4, 8, 12 into a stone plateau. */
 private static void buildLane(ServerLevel level, Lane lane) {
  BlockState stone = Blocks.STONE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
  for (int dx = -LANE_HALF_WIDTH; dx <= LANE_HALF_WIDTH; dx++) {
   for (int z = laneMinZ(); z <= laneMaxZ(); z++) {
    level.setBlock(new BlockPos(lane.x + dx, FLOOR_Y, z), stone, 3);
    for (int dy = 1; dy <= CLEAR_HEIGHT; dy++) {
     BlockPos pos = new BlockPos(lane.x + dx, FLOOR_Y + dy, z);
     if (!level.getBlockState(pos).isAir()) level.setBlock(pos, air, 3);
    }
   }
  }
  // The ramp tops out with a full layered sandstone cell, then stone bricks, which Layered Block
  // Generation leaves alone (it rewrote a plain stone plateau into an uneven layered step).
  BlockState[] ramp = {layeredSandstone(4), layeredSandstone(8), layeredSandstone(12), layeredSandstone(16)};
  BlockState plateau = Blocks.STONE_BRICKS.defaultBlockState();
  for (int dx = -lane.rampHalfWidth; dx <= lane.rampHalfWidth; dx++) {
   for (int k = 0; lane.seamZ() + k <= laneMaxZ(); k++) {
    level.setBlock(new BlockPos(lane.x + dx, FLOOR_Y + 1, lane.seamZ() + k), k < ramp.length ? ramp[k] : plateau, 3);
   }
  }
 }

 /** The real collision boxes of each ramp cell on the lane's centre line. */
 private static void dumpRamp(ServerLevel level, Lane lane) {
  for (int k = -1; k <= 5; k++) {
   BlockPos pos = new BlockPos(lane.x, FLOOR_Y + 1, lane.seamZ() + k);
   BlockState st = level.getBlockState(pos);
   var shape = st.getCollisionShape(level, pos);
   StringBuilder sb = new StringBuilder(TAG + "RAMP cell k=" + k + " (z=" + pos.getZ() + ") " + st + " boxes=" + shape.toAabbs().size() + ":");
   for (var box : shape.toAabbs())
    sb.append(String.format(Locale.ROOT, " [x %.3f..%.3f z %.3f..%.3f top %.4f]", box.minX, box.maxX, box.minZ, box.maxZ, box.maxY));
   LOGGER.info(sb.toString());
  }
  // Collision top along the centre line every 1/24 block, as the vehicle meets it.
  StringBuilder profile = new StringBuilder(TAG + "RAMP profile (blocks past seam : collision top above floor):");
  for (int i = -6; i <= 6 * 24; i++) {
   double dz = i / 24.0;
   profile.append(String.format(Locale.ROOT, " %.3f:%.4f", dz, topBelow(level, lane.x + 0.5, FLOOR_Y + 3.0, lane.seamZ() + dz) - (FLOOR_Y + 1)));
  }
  LOGGER.info(profile.toString());
  raySweep(level, lane);
 }

 /** Highest collision-box top under (x, z) across the ramp's cells, read straight from each
  *  cell's collision shape (independent of level.clip), or NaN if none. */
 private static double shapeTop(ServerLevel level, double x, double z) {
  double best = Double.NaN;
  for (int y = FLOOR_Y; y <= FLOOR_Y + 3; y++) {
   BlockPos pos = BlockPos.containing(x, y, z);
   var shape = level.getBlockState(pos).getCollisionShape(level, pos);
   for (var b : shape.toAabbs()) {
    double lx = x - pos.getX(), lz = z - pos.getZ();
    if (lx >= b.minX && lx <= b.maxX && lz >= b.minZ && lz <= b.maxZ) {
     double top = pos.getY() + b.maxY;
     if (Double.isNaN(best) || top > best) best = top;
    }
   }
  }
  return best;
 }

 private static final java.util.Map<Long, List<net.minecraft.world.phys.AABB>> SWEEP_BOXES = new java.util.HashMap<>();

 /** True if the point lies inside (or on) any collision box of the cell that contains it. */
 private static boolean solidAt(ServerLevel level, Vec3 p) {
  BlockPos pos = BlockPos.containing(p);
  var boxes = SWEEP_BOXES.computeIfAbsent(pos.asLong(), k -> level.getBlockState(pos).getCollisionShape(level, pos).toAabbs());
  double lx = p.x - pos.getX(), ly = p.y - pos.getY(), lz = p.z - pos.getZ();
  for (var b : boxes)
   if (lx >= b.minX - 1e-6 && lx <= b.maxX + 1e-6 && ly >= b.minY - 1e-6 && ly <= b.maxY + 1e-6 && lz >= b.minZ - 1e-6 && lz <= b.maxZ + 1e-6) return true;
  return false;
 }

 /** The wheel ray exactly as PhysicsBridge.stepGround casts it (COLLIDER, no fluid, null
  *  entity), swept across the seam at several start heights relative to the real surface and
  *  several pitches. Each cast is checked against the collision boxes by sampling the segment:
  *  a MISS where the segment passes through a box is an anomaly. */
 private static void raySweep(ServerLevel level, Lane lane) {
  double[] startAbove = {0.63, 0.48, 0.40, 0.30, 0.20, 0.15, 0.10, 0.05, 0.02, 0.005, 0.0, -0.005, -0.02, -0.05, -0.10, -0.20};
  double[] pitchDeg = {0, 4, 8, 12, 16, 20, -4, -8};
  double[] xs = {lane.x + 0.5 - WHEEL_X, lane.x + 0.5, lane.x + 0.5 + WHEEL_X};
  double length = 0.63;
  int casts = 0, misses = 0, anomalies = 0, insideHits = 0, insideStarts = 0, insideStartMiss = 0;
  java.util.Map<String, Integer> byKind = new java.util.TreeMap<>();
  StringBuilder bad = new StringBuilder();
  int reported = 0;
  for (double x : xs) for (int i = -32; i <= 3 * 64; i++) {
   double z = lane.seamZ() + i / 64.0;
   double surf = shapeTop(level, x, z);
   if (Double.isNaN(surf)) continue;
   for (double a : startAbove) for (double pd : pitchDeg) {
    double r = Math.toRadians(pd);
    Vec3 dir = new Vec3(0, -Math.cos(r), -Math.sin(r)); // nose-up pitch tilts down vector to -z
    Vec3 start = new Vec3(x, surf + a, z), end = start.add(dir.scale(length));
    if (!loaded(level, start.x, start.z) || !loaded(level, end.x, end.z)) continue;
    double firstSolidT = Double.NaN;
    for (int k = 0; k <= 160; k++) {
     double t = k / 160.0;
     if (solidAt(level, start.add(dir.scale(length * t)))) { firstSolidT = t; break; }
    }
    boolean startInside = firstSolidT == 0.0;
    if (startInside) insideStarts++;
    var hit = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
    casts++;
    boolean miss = hit.getType() == HitResult.Type.MISS;
    if (miss) misses++;
    else if (((net.minecraft.world.phys.BlockHitResult) hit).isInside()) insideHits++;
    String verdict = null;
    if (miss && !Double.isNaN(firstSolidT)) {
     verdict = startInside ? "MISS_FROM_INSIDE" : "MISS_THROUGH_BOX";
     if (startInside) insideStartMiss++;
    } else if (!miss && Double.isNaN(firstSolidT)) verdict = "HIT_IN_AIR";
    else if (!miss && !startInside) {
     double expectT = firstSolidT, gotT = hit.getLocation().distanceTo(start) / length;
     if (Math.abs(gotT - expectT) > 0.01) verdict = "HIT_AT_WRONG_DISTANCE got=" + f(gotT * length) + " expected=" + f(expectT * length);
    }
    if (verdict != null) {
     anomalies++;
     String kind = verdict.split(" ")[0] + " startAbove" + (a > 0 ? ">0" : a == 0 ? "=0" : "<0") + " pitch=" + (int) pd;
     byKind.merge(kind, 1, Integer::sum);
     if (reported < 40) {
      reported++;
      bad.append(String.format(Locale.ROOT, " || %s x=%.4f dz=%.4f surfAboveFloor=%.4f startAbove=%.3f pitch=%.0f", verdict, x - lane.x, i / 64.0, surf - (FLOOR_Y + 1), a, pd));
      if (!miss) bad.append(" hitY=").append(f(hit.getLocation().y - (FLOOR_Y + 1)));
     }
    }
   }
  }
  SWEEP_BOXES.clear();
  LOGGER.info(TAG + "RAYSWEEP casts=" + casts + " misses=" + misses + " insideStarts=" + insideStarts + " insideHits=" + insideHits
    + " insideStartMisses=" + insideStartMiss + " anomalies=" + anomalies + " byKind=" + byKind + bad);
 }


 /** True when (x, z) is finite and its chunk is already loaded, so a diagnostic clip there can
  *  never make the server load or generate a chunk synchronously. */
 private static boolean loaded(ServerLevel level, double x, double z) {
  return Double.isFinite(x) && Double.isFinite(z) && level.getChunkSource().hasChunk(net.minecraft.util.Mth.floor(x) >> 4, net.minecraft.util.Mth.floor(z) >> 4);
 }

 private static double topBelow(ServerLevel level, double x, double fromY, double z) {
  if (!loaded(level, x, z) || !Double.isFinite(fromY)) return Double.NaN;
  var hit = level.clip(new ClipContext(new Vec3(x, fromY, z), new Vec3(x, fromY - 4, z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
  return hit.getType() == HitResult.Type.MISS ? Double.NaN : hit.getLocation().y;
 }

 private static void spawn(ServerLevel level, Lane lane) {
  JSONVehicle definition = vehicleDefinition(lane.systemName, lane.minY());
  var wheelFL = wheelSlot(new Point3D(-WHEEL_X, 0, FRONT_AXLE_Z), true);
  var wheelFR = wheelSlot(new Point3D(WHEEL_X, 0, FRONT_AXLE_Z), true);
  var wheelRL = wheelSlot(new Point3D(-WHEEL_X, 0, REAR_AXLE_Z), false);
  var wheelRR = wheelSlot(new Point3D(WHEEL_X, 0, REAR_AXLE_Z), false);
  var engineSlot = new JSONPartDefinition(); engineSlot.pos = new Point3D(0, 0, 0); engineSlot.types = List.of("engine");
  var seatSlot = new JSONPartDefinition(); seatSlot.pos = new Point3D(0, 0.5, 1.4); seatSlot.isController = true; seatSlot.types = List.of("seat");
  definition.parts = List.of(wheelFL, wheelFR, wheelRL, wheelRR, engineSlot, seatSlot);
  AWrapperWorld world = mcinterface1211.WrapperWorld.getWrapperFor(level);
  var item = new ItemVehicle(definition, definition.definitions.get(0), PACK_ID);
  var vehicle = new EntityVehicleF_Physics(world, null, item, null);
  // Nose APPROACH_BLOCKS short of the seam, wheels resting on the floor.
  vehicle.position.set(lane.x + 0.5, FLOOR_Y + 1 + lane.radius + 0.05, lane.seamZ() - APPROACH_BLOCKS - MAX_Z);
  vehicle.orientation.set(new RotationMatrix());
  world.spawnEntity(vehicle);
  for (var slot : List.of(wheelFL, wheelFR, wheelRL, wheelRR)) addWheel(vehicle, slot, lane.radius);
  lane.engine = addEngine(vehicle, engineSlot);
  PartSeat seat = addSeat(vehicle, seatSlot);
  var rider = new net.minecraft.world.entity.animal.Pig(net.minecraft.world.entity.EntityType.PIG, level);
  rider.setPos(vehicle.position.x, vehicle.position.y, vehicle.position.z);
  rider.setNoAi(true);
  level.addFreshEntity(rider);
  seat.setRider(mcinterface1211.WrapperEntity.getWrapperFor(rider), true);
  lane.rider = rider;
  lane.vehicle = vehicle;
  LOGGER.info(TAG + "lane=" + lane.name + " spawned key=" + PACK_ID + ":" + lane.systemName + " at " + fmt(vehicle.position) + " wheelRadius=" + lane.radius);
 }

 private static JSONVehicle vehicleDefinition(String systemName, double minY) {
  var v = new JSONVehicle();
  v.packID = PACK_ID; v.systemName = systemName;
  v.motorized = new JSONVehicle.VehicleMotorized();
  v.motorized.litVariable = ""; v.motorized.panel = "";
  var sub = new minecrafttransportsimulator.jsondefs.JSONSubDefinition(); sub.subName = ""; sub.name = systemName;
  v.definitions = List.of(sub);
  v.rendering = new minecrafttransportsimulator.jsondefs.JSONRendering();
  v.rendering.modelType = minecrafttransportsimulator.jsondefs.JSONRendering.ModelType.NONE;
  v.general = new minecrafttransportsimulator.jsondefs.AJSONItem.General();
  v.general.health = 100;
  // IV collision boxes are square in x/z, so two square boxes at the z extremes give merc230's
  // exact envelope (only the union matters to PhysicsBridge's chassis bounds).
  double width = HALF_X * 2, centerY = (minY + MAX_Y) / 2, height = MAX_Y - minY;
  var front = new JSONCollisionBox(); front.pos = new Point3D(0, centerY, MAX_Z - HALF_X); front.width = (float) width; front.height = (float) height;
  var rear = new JSONCollisionBox(); rear.pos = new Point3D(0, centerY, MIN_Z + HALF_X); rear.width = (float) width; rear.height = (float) height;
  var group = new JSONCollisionGroup();
  group.collisionTypes = Set.of(JSONCollisionGroup.CollisionType.BLOCK);
  group.collisions = List.of(front, rear);
  v.collisionGroups = List.of(group);
  return v;
 }

 private static JSONPartDefinition wheelSlot(Point3D pos, boolean steers) {
  var slot = new JSONPartDefinition();
  slot.pos = pos; slot.turnsWithSteer = steers; slot.types = List.of("ground_wheel");
  return slot;
 }

 private static minecrafttransportsimulator.jsondefs.JSONSubDefinition sub(JSONPart p) {
  var s = new minecrafttransportsimulator.jsondefs.JSONSubDefinition(); s.subName = ""; s.name = p.systemName; return s;
 }

 private static JSONPart partDefinition(String systemName) {
  var def = new JSONPart();
  def.packID = PACK_ID; def.systemName = systemName;
  def.generic = new JSONPart.JSONPartGeneric();
  def.definitions = List.of(sub(def));
  def.rendering = new minecrafttransportsimulator.jsondefs.JSONRendering();
  def.rendering.modelType = minecrafttransportsimulator.jsondefs.JSONRendering.ModelType.NONE;
  def.general = new minecrafttransportsimulator.jsondefs.AJSONItem.General();
  def.general.health = 100;
  return def;
 }

 private static void addWheel(EntityVehicleF_Physics vehicle, JSONPartDefinition slot, double radius) {
  var def = partDefinition("wheel");
  var ground = new JSONPart.JSONPartGroundDevice();
  ground.isWheel = true; ground.width = (float) (radius * 2); ground.height = (float) (radius * 2);
  ground.frictionModifiers = new java.util.LinkedHashMap<>();
  def.ground = ground;
  var item = new ItemPartGroundDevice(def, def.definitions.get(0), PACK_ID);
  vehicle.addPart(new PartGroundDevice(vehicle, null, slot, item, null), false);
 }

 private static PartEngine addEngine(EntityVehicleF_Physics vehicle, JSONPartDefinition slot) {
  var def = partDefinition("engine");
  var engineDef = new JSONPart.JSONPartEngine();
  engineDef.type = JSONPart.EngineType.NORMAL;
  engineDef.gearRatios = List.of(-2.0f, 0.0f, 2.0f);
  engineDef.maxRPM = 6000; engineDef.maxSafeRPM = 5500; engineDef.idleRPM = 800; engineDef.startRPM = 400; engineDef.stallRPM = 200;
  def.engine = engineDef;
  var item = new ItemPartEngine(def, def.definitions.get(0), PACK_ID);
  var engine = new PartEngine(vehicle, null, slot, item, null);
  vehicle.addPart(engine, false);
  return engine;
 }

 private static PartSeat addSeat(EntityVehicleF_Physics vehicle, JSONPartDefinition slot) {
  var def = partDefinition("seat");
  def.generic.type = "seat";
  def.seat = new JSONPart.JSONPartSeat();
  var item = new ItemPartSeat(def, def.definitions.get(0), PACK_ID);
  var seat = new PartSeat(vehicle, null, slot, item, null);
  vehicle.addPart(seat, false);
  return seat;
 }

 private static void holdStill(Lane lane) {
  lane.vehicle.throttleVar.setTo(0.0, false);
  lane.vehicle.brakeVar.setActive(true, false);
 }

 private static double speed(Lane lane) {
  var v = PhysicsBridge.debugReadLinearVelocity(lane.vehicle);
  return v != null ? v.length() : Double.NaN;
 }

 /** Nose-up positive, from the live physics body's forward axis (same pose PhysicsBridge uses). */
 private static double pitchDegrees(EntityVehicleF_Physics v) {
  Vector3d f = dir(v, 0, 0, 1);
  return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, f.y))));
 }

 /** World position of a vehicle-local point, exactly as PhysicsBridge places wheel anchors:
  *  pose.position + pose.orientation * (local - center). */
 private static Vector3d world(EntityVehicleF_Physics v, double x, double y, double z) {
  var pose = PhysicsBridge.debugReadPose(v);
  var center = PhysicsBridge.debugReadCenter(v);
  if (pose == null || center == null) return new Vector3d(v.position.x + x, v.position.y + y, v.position.z + z);
  Quaterniond q = new Quaterniond(pose.orientation());
  Vector3d local = new Vector3d(x, y, z).sub(center);
  return q.transform(local).add(chassisCentreWorld(v, pose.position(), q));
 }

 /** debugReadPose is the LOWER half's box pose when the two-body chassis is active, while
  *  debugReadCenter is the whole chassis centre G, so G has to be rebuilt the same way
  *  PhysicsBridge.step() does (TwoBodyChassis.vehicleWorldPositionFromLowerBody). Without this
  *  every probe point sat half the lower half's height (0.375 block) too low along body-up. */
 private static Vector3d chassisCentreWorld(EntityVehicleF_Physics v, org.joml.Vector3dc lowerPosition, Quaterniond q) {
  Object body = PhysicsBridge.debugCaptureBody(v);
  Boolean twoBody = (Boolean) bodyField(body, "twoBodyActive");
  Object half = bodyField(body, "halfExtents");
  if (Boolean.TRUE.equals(twoBody) && half instanceof Vector3d h)
   return TwoBodyChassis.vehicleWorldPositionFromLowerBody(new Vector3d(lowerPosition), q, h.y);
  return new Vector3d(lowerPosition);
 }

 private static Object bodyField(Object body, String name) {
  if (body == null) return null;
  try {
   var field = body.getClass().getDeclaredField(name);
   field.setAccessible(true);
   return field.get(body);
  } catch (ReflectiveOperationException | RuntimeException ex) {
   return null;
  }
 }

 /** Every live Sable box of the chassis (lower and upper halves, tilted end boxes), each with its
  *  own pose and half extents, exactly as the physics engine has them. */
 private static List<Object[]> liveBoxes(EntityVehicleF_Physics v) {
  List<Object[]> out = new ArrayList<>();
  Object body = PhysicsBridge.debugCaptureBody(v);
  if (bodyField(body, "box") instanceof dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject b)
   out.add(new Object[]{Boolean.TRUE.equals(bodyField(body, "twoBodyActive")) ? "lower" : "single", b});
  if (bodyField(body, "upperBox") instanceof dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject b) out.add(new Object[]{"upper", b});
  if (bodyField(body, "endTaper") instanceof io.github.brooswitminecraft.div.ChassisEndTaperBodies.Assembly a)
   for (var piece : a.pieces()) out.add(new Object[]{"taper-" + piece.piece().label(), piece.box()});
  return out;
 }

 /** Bottom face of every live box, sampled on a 3 x 9 grid: each point's gap to the collision top
  *  under it (negative = the point is inside a block), the lowest point, and its place past the seam. */
 private static void appendLiveBoxes(ServerLevel level, Lane lane, StringBuilder sb, EntityVehicleF_Physics v) {
  for (Object[] entry : liveBoxes(v)) {
   var box = (dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject) entry[1];
   var pose = box.getPose();
   Vector3d half = new Vector3d(box.getHalfExtents());
   double minGap = Double.POSITIVE_INFINITY; Vector3d minAt = null; double minX = 0;
   StringBuilder line = new StringBuilder();
   for (int iz = 0; iz <= 8; iz++) {
    double lz = -half.z + 2 * half.z * iz / 8.0;
    double rowMin = Double.POSITIVE_INFINITY; Vector3d rowAt = null;
    for (double sx : new double[]{-0.95, 0.0, 0.95}) {
     Vector3d p = pose.transformPosition(new Vector3d(sx * half.x, -half.y, lz), new Vector3d());
     double top = topBelow(level, p.x, p.y + 0.6, p.z);
     if (!Double.isFinite(top)) continue;
     double gap = p.y - top;
     if (gap < rowMin) { rowMin = gap; rowAt = p; }
     if (gap < minGap) { minGap = gap; minAt = p; minX = sx; }
    }
    if (rowAt != null) line.append(' ').append(f(rowAt.z - lane.seamZ())).append(':').append(f(rowMin));
   }
   sb.append(" | box ").append(entry[0]).append(" half=").append(f(half.x)).append(',').append(f(half.y)).append(',').append(f(half.z));
   if (minAt != null) sb.append(" minGap=").append(f(minGap)).append(" at z=").append(f(minAt.z - lane.seamZ()))
     .append(" y=").append(f(minAt.y - (FLOOR_Y + 1))).append(" xSide=").append(minX);
   sb.append(" rows(z past seam:lowest gap)").append(line);
  }
 }

 private static Vector3d dir(EntityVehicleF_Physics v, double x, double y, double z) {
  var pose = PhysicsBridge.debugReadPose(v);
  if (pose == null) return new Vector3d(x, y, z);
  return new Quaterniond(pose.orientation()).transform(new Vector3d(x, y, z));
 }

 private static void drive(ServerLevel level, Lane lane) {
  var v = lane.vehicle;
  lane.engine.running = true;
  lane.engine.currentGearVar.setTo(1.0, false);
  v.brakeVar.setActive(false, false);
  v.rudderInputVar.setTo(0.0, false);
  double speed = speed(lane);
  if (lane.climbed) { v.throttleVar.setTo(0.0, false); v.brakeVar.setActive(true, false); }
  else v.throttleVar.setTo(speed < lane.targetSpeed ? 1.0 : 0.0, false);
  double rise = v.position.y - lane.startY;
  lane.maxRise = Math.max(lane.maxRise, rise);
  lane.maxNoseZ = Math.max(lane.maxNoseZ, world(v, 0, lane.minY(), MAX_Z).z - lane.seamZ());
  lane.maxPitch = Math.max(lane.maxPitch, Math.abs(pitchDegrees(v)));
  if (!lane.climbed && rise >= CLIMBED_RISE && world(v, 0, 0, REAR_AXLE_Z).z > lane.seamZ() + 3) {
   lane.climbed = true; lane.climbTick = ticksInPhase;
   LOGGER.info(TAG + "lane=" + lane.name + " CLIMBED at tick " + ticksInPhase + " rise=" + f(rise));
  }
  if (lane.climbed || lane.stallTick >= 0) return;
  // Stalled: the nose gained under 2 cm over the last STALL_TICKS ticks with throttle applied.
  if (ticksInPhase % STALL_TICKS == 0) {
   double nose = world(v, 0, lane.minY(), MAX_Z).z;
   boolean stuck = ticksInPhase > 40 && nose - lane.progressAt20 < 0.02;
   lane.progressAt20 = nose;
   if (!stuck) return;
   lane.stallTick = ticksInPhase;
   LOGGER.info(TAG + "lane=" + lane.name + " STALLED at tick " + ticksInPhase + " (nose moved under 2 cm in " + STALL_TICKS + " ticks with throttle on)");
   logContacts(level, lane, "stall");
  }
 }

 private static void logLane(Lane lane) {
  var v = lane.vehicle;
  LOGGER.info(TAG + "lane=" + lane.name + " tick=" + ticksInPhase + " speed=" + f(speed(lane))
    + " noseZ=" + f(world(v, 0, lane.minY(), MAX_Z).z - lane.seamZ()) + " frontAxleZ=" + f(world(v, 0, 0, FRONT_AXLE_Z).z - lane.seamZ())
    + " rise=" + f(v.position.y - lane.startY) + " pitch=" + f(pitchDegrees(v)) + " throttle=" + f(v.throttleVar.currentValue));
 }

 /**
  * Which surfaces are touching: wheel rays, front-end underside gaps, and forward casts from
  * the taper junction (or plain box front edge) and from each front tyre's contact point.
  * Distances along the lane are blocks past the seam (the layers=4 cell's near face).
  */
 private static void logContacts(ServerLevel level, Lane lane, String when) {
  var v = lane.vehicle;
  var tuning = PhysicsBridge.activeTuning(v);
  double travel = tuning != null && tuning.suspensionTravel != null ? tuning.suspensionTravel : 0.3;
  Vector3d up = dir(v, 0, 1, 0), fwd = dir(v, 0, 0, 1);
  StringBuilder sb = new StringBuilder(TAG + "CONTACT " + when + " lane=" + lane.name + " tick=" + ticksInPhase
    + " speed=" + f(speed(lane)) + " pitch=" + f(pitchDegrees(v)) + " rise=" + f(v.position.y - lane.startY));
  // Wheel suspension rays, exactly as PhysicsBridge casts them (anchor travel/2 above the wheel
  // centre, length radius + travel along the body's down axis).
  String[] names = {"FL", "FR", "RL", "RR"};
  double[][] wheels = {{-WHEEL_X, FRONT_AXLE_Z}, {WHEEL_X, FRONT_AXLE_Z}, {-WHEEL_X, REAR_AXLE_Z}, {WHEEL_X, REAR_AXLE_Z}};
  for (int i = 0; i < 4; i++) {
   Vector3d start = world(v, wheels[i][0], travel * 0.5, wheels[i][1]);
   double length = lane.radius + travel;
   Vector3d end = new Vector3d(start).fma(-length, up);
   if (!loaded(level, start.x, start.z) || !loaded(level, end.x, end.z)) { sb.append(" | wheel ").append(names[i]).append(" NOT-IN-LOADED-CHUNK at ").append(start); continue; }
   var hit = level.clip(new ClipContext(vec(start), vec(end), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
   sb.append(" | wheel ").append(names[i]).append(" at ").append(f(start.z - lane.seamZ()));
   if (hit.getType() == HitResult.Type.MISS) sb.append(" MISS");
   else sb.append(" hitTop=").append(f(hit.getLocation().y - (FLOOR_Y + 1))).append(" face=").append(((BlockHitResult) hit).getDirection())
     .append(" compression=").append(f(length - hit.getLocation().distanceTo(vec(start))));
  }
  // Front-end underside: the plain box, or the central box plus the tilted front end box.
  double junctionZ = lane.taperLength > 0 ? MAX_Z - lane.taperLength : MAX_Z;
  sb.append(" | underside(centre line, blocks past seam: height above floor / gap to collision top below)");
  for (double lz = junctionZ - 0.6; lz <= MAX_Z + 1e-9; lz += 0.1) {
   double ly = lane.minY() + (lz > junctionZ ? lane.taperRise * (lz - junctionZ) / lane.taperLength : 0);
   Vector3d p = world(v, 0, ly, lz);
   double top = topBelow(level, p.x, p.y + 0.6, p.z);
   sb.append(' ').append(f(p.z - lane.seamZ())).append(':').append(f(p.y - (FLOOR_Y + 1))).append('/').append(f(p.y - top));
  }
  // Forward casts: from the junction's (or plain front's) bottom edge and from each front
  // tyre's ground point, 5 mm up, 0.25 block along the body's forward axis.
  for (double x : new double[]{-1.0, 0.0, 1.0}) castAhead(level, lane, sb, "junctionEdge x=" + x, world(v, x, lane.minY() + 0.005, junctionZ - 0.01), fwd);
  for (int i = 0; i < 2; i++) castAhead(level, lane, sb, "tyreGround " + names[i], world(v, wheels[i][0], -lane.radius + 0.005, wheels[i][1]), fwd);
  appendLiveBoxes(level, lane, sb, v);
  LOGGER.info(sb.toString());
 }

 private static void castAhead(ServerLevel level, Lane lane, StringBuilder sb, String label, Vector3d from, Vector3d fwd) {
  Vector3d to = new Vector3d(from).fma(0.25, fwd);
  if (!loaded(level, from.x, from.z) || !loaded(level, to.x, to.z)) { sb.append(" | ahead ").append(label).append(" NOT-IN-LOADED-CHUNK at ").append(from); return; }
  var hit = level.clip(new ClipContext(vec(from), vec(to), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
  sb.append(" | ahead ").append(label).append(" from z=").append(f(from.z - lane.seamZ())).append(" y=").append(f(from.y - (FLOOR_Y + 1)));
  if (hit.getType() == HitResult.Type.MISS) { sb.append(" clear"); return; }
  var bh = (BlockHitResult) hit;
  double dist = hit.getLocation().distanceTo(vec(from));
  double riserTop = topBelow(level, hit.getLocation().x, from.y + 1.0, hit.getLocation().z + 0.01 * Math.signum(fwd.z)) - (FLOOR_Y + 1);
  sb.append(dist < 1e-4 ? " INSIDE" : " hit").append(" at ").append(f(dist)).append(" face=").append(bh.getDirection())
    .append(" riserTop=").append(f(riserTop));
 }

 private static Vec3 vec(Vector3d v) { return new Vec3(v.x, v.y, v.z); }
 private static String f(double d) { return String.format(Locale.ROOT, "%.3f", d); }
 private static String fmt(Point3D p) { return "(" + f(p.x) + "," + f(p.y) + "," + f(p.z) + ")"; }

 private static void summarize() {
  for (Lane lane : lanes)
   LOGGER.info(TAG + "RESULT lane=" + lane.name + " " + (lane.climbed ? "CLIMBED" : lane.stallTick >= 0 ? "STALLED" : "NEITHER")
     + " maxNoseZ=" + f(lane.maxNoseZ) + " maxRise=" + f(lane.maxRise) + " maxPitch=" + f(lane.maxPitch)
     + (lane.stallTick >= 0 ? " stallTick=" + lane.stallTick : ""));
  LOGGER.info(TAG + "COMPLETE");
 }

 private static void cleanup(ServerLevel level) {
  for (Lane lane : lanes) {
   if (lane.rider != null) lane.rider.discard();
   if (lane.vehicle != null) lane.vehicle.remove();
  }
  for (long[] c : chunks) level.setChunkForced((int) c[0], (int) c[1], false);
 }
}
