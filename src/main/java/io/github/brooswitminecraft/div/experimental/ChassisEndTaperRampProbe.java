package io.github.brooswitminecraft.div.experimental;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import io.github.brooswitminecraft.div.ChassisEndTaper;
import io.github.brooswitminecraft.div.ChassisEndTaperBodies;
import io.github.brooswitminecraft.div.TwoBodyLifecycle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * Opt-in CI probe ({@code -Ddiv.experimentalChassisEndTaperRampProbe=true}, run by the
 * diagnostics workflow's {@code chassis-end-taper-ramp} job) for tapered chassis ends: does a
 * tilted end box really ride up a stepped ramp that stops a plain box, without changing flat
 * running or letting the body pass through a wall?
 *
 * <p>Builds the exact production assemblies - {@link TwoBodyLifecycle#create} for the two-body
 * chassis and {@link ChassisEndTaperBodies#create} for the end boxes, the same calls
 * {@code PhysicsBridge.Body} makes - with a Mercedes-230-sized box (full half extents
 * {@value #HX} x {@value #HY} x {@value #HZ}, {@value #MASS_KG} kg, even split), side by side in
 * a disposable stone-floored test area. Every lane gets the same drive: a capped per-tick push
 * toward {@value #TARGET_SPEED} m/s along the lane, on the reference (lower) body.
 *
 * <p>Lanes, each run once with the plain box and once tapered: a gentle ramp and a steep ramp, each
 * approached nose-first (forward) and tail-first (reverse); a flat lane; and a three-block wall.
 * The ramp steps are fixed-height vanilla blocks rather than snow layers, because the Layered
 * mods that DIV now requires at runtime rewrite vanilla snow (a 2-layer snow step became a
 * 0.75-tall layered snow cell). Gentle: redstone repeater 2/16, iron trapdoor 3/16, unlit campfire
 * 7/16, smooth stone slab 8/16, stonecutter 9/16, enchanting table 12/16, end portal frame 13/16,
 * mud 14/16, then a full block (risers of 4/16 at most). Steep: iron trapdoor 3/16, smooth stone
 * slab 8/16, enchanting table 12/16, then a full block (risers of 5/16 at most). Both are taller
 * than the Slanted ramp's own risers (about 1.2/16 block at most), so a body that climbs these climbs
 * that. The blocks each lane really got, and their collision tops, are logged as TERRAIN lines.
 *
 * <p>What this does NOT cover: there are no wheels here, so the body slides on its underside -
 * the worst case for the collider, but not a drive of the real Mercedes. Whether the real car on
 * small/medium/large tires climbs the copied Slanted ramp still needs a live run.
 */
public final class ChassisEndTaperRampProbe {
 private ChassisEndTaperRampProbe() {}
 private static final boolean ENABLED = Boolean.getBoolean("div.experimentalChassisEndTaperRampProbe");
 private static final Logger LOGGER = LogUtils.getLogger();
 private static final String TAG = "[DIV chassisEndTaperRampProbe] ";

 // Mercedes 230 chassis box (from the repo's own merc230 pack receipt) and a plausible mass.
 static final double HX = 1.1875, HY = 0.75, HZ = 2.8125, MASS_KG = 1200;
 // The taper under test: 1.0 block in from each end, 0.3 block rise at each end (~16.7 degrees).
 static final double TAPER_LENGTH = 1.0, TAPER_RISE = 0.3;
 static final double TARGET_SPEED = 2.5; // m/s
 // Per-tick push cap: 1.5 g on the whole assembly - well above belly friction (~0.45 g) plus a
 // 14-degree climb (~0.69 g), so a stall means the geometry blocked it, not the drive.
 static final double MAX_IMPULSE_PER_TICK = MASS_KG * 9.81 * 1.5 * 0.05;
 private static final int X0 = 7000, Z0 = 7000, FLOOR_Y = 180, LANE_SPACING = 10, LANE_HALF_WIDTH = 3;
 private static final int LANE_HALF_LENGTH = 40, CLEAR_HEIGHT = 6;
 private static final double APPROACH_GAP = 1.5; // blocks between the body's end and the first ramp block
 private static final int MAX_CHUNK_WAIT_TICKS = 300, BLOCK_SETTLE_TICKS = 10, MAX_ACTIVATION_TICKS = 100;
 private static final int SETTLE_TICKS = 20, DRIVE_TICKS = 260;
 // Pass thresholds.
 private static final double CLIMBED_RISE = 0.9; // reference body ended up on the 1-block plateau
 private static final double FLAT_PROGRESS_RATIO = 0.8, FLAT_MIN_PROGRESS = 5;
 private static final double WALL_MAX_PENETRATION = 0.1, MAX_TAPER_JOINT_DRIFT = 0.05;

 private enum Terrain { GENTLE, STEEP, FLAT, WALL }
 private enum Phase { REQUEST, WAIT_CHUNKS, BUILD, WAIT_BLOCKS, SPAWN, WAIT_ACTIVE, SETTLE, DRIVE, DONE }

 private static final class Lane {
  final String name; final Terrain terrain; final int dir; final boolean tapered; final int x;
  final double obstacleZ; // world z of the near face of the first ramp/wall block
  TwoBodyLifecycle.Bodies bodies; ChassisEndTaperBodies.Assembly taper; ChassisEndTaper.Plan plan;
  Vector3d start; double maxRise, maxPitchDeg, progress, maxTaperDrift, maxWallPenetration = Double.NEGATIVE_INFINITY;
  boolean nonFinite, stallLogged; double progressAt20;
  Lane(String name, Terrain terrain, int dir, boolean tapered, int x) {
   this.name = name; this.terrain = terrain; this.dir = dir; this.tapered = tapered; this.x = x;
   this.obstacleZ = Z0 + dir * (HZ + APPROACH_GAP);
  }
  BoxPhysicsObject reference() { return bodies.lowerBox(); }
  List<BoxPhysicsObject> allBoxes() {
   var out = new ArrayList<BoxPhysicsObject>(List.of(bodies.lowerBox(), bodies.upperBox()));
   if (taper != null) for (var p : taper.pieces()) out.add(p.box());
   return out;
  }
  boolean active() { return bodies != null && bodies.lowerBox().getRuntimeId() != -1 && bodies.upperBox().getRuntimeId() != -1
    && (taper == null || taper.pieces().stream().allMatch(p -> p.box().getRuntimeId() != -1)); }
 }

 private static Phase phase = Phase.REQUEST;
 private static int ticksInPhase = 0;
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
     else if (ticksInPhase > MAX_CHUNK_WAIT_TICKS) fail("chunks never finished loading within " + MAX_CHUNK_WAIT_TICKS + " ticks");
    }
    case BUILD -> { for (Lane lane : lanes) buildLane(level, lane); next(Phase.WAIT_BLOCKS); }
    case WAIT_BLOCKS -> { if (ticksInPhase >= BLOCK_SETTLE_TICKS) next(Phase.SPAWN); }
    case SPAWN -> { for (Lane lane : lanes) spawn(level, lane); next(Phase.WAIT_ACTIVE); }
    case WAIT_ACTIVE -> {
     if (lanes.stream().allMatch(Lane::active)) {
      for (Lane lane : lanes) { lane.reference().updatePose(); lane.start = new Vector3d(lane.reference().getPose().position()); }
      LOGGER.info(TAG + "all " + lanes.size() + " lanes active after " + ticksInPhase + " ticks; settling");
      next(Phase.SETTLE);
     } else if (ticksInPhase > MAX_ACTIVATION_TICKS) fail("bodies never became active within " + MAX_ACTIVATION_TICKS + " ticks");
    }
    case SETTLE -> {
     if (ticksInPhase >= SETTLE_TICKS) {
      for (Lane lane : lanes) { lane.reference().updatePose(); lane.start = new Vector3d(lane.reference().getPose().position()); }
      for (Lane lane : lanes) dumpTerrain(level, lane, "beforeDrive");
      LOGGER.info(TAG + "driving every lane toward " + TARGET_SPEED + " m/s, push capped at " + MAX_IMPULSE_PER_TICK + " N*s per tick");
      next(Phase.DRIVE);
     }
    }
    case DRIVE -> {
     for (Lane lane : lanes) driveAndMeasure(lane);
     if (ticksInPhase % 40 == 0) for (Lane lane : lanes) logLane("tick=" + ticksInPhase, lane);
     // Contact trace (review 6475808841): the gentle lanes, forward and reverse, every 10 ticks
     // through the window where tapered gentle-forward stalled (tick ~80), plus once at any
     // ramp lane's first stall.
     for (Lane lane : lanes) {
      if (lane.terrain != Terrain.GENTLE && lane.terrain != Terrain.STEEP) continue;
      boolean window = lane.terrain == Terrain.GENTLE && ticksInPhase >= 30 && ticksInPhase <= 140 && ticksInPhase % 10 == 0;
      if (ticksInPhase % 20 == 0) {
       if (!lane.stallLogged && ticksInPhase >= 40 && lane.progress - lane.progressAt20 < 0.02) { lane.stallLogged = true; logContacts(level, lane, "STALL tick=" + ticksInPhase); window = false; }
       lane.progressAt20 = lane.progress;
      }
      if (window) logContacts(level, lane, "tick=" + ticksInPhase);
     }
     if (ticksInPhase >= DRIVE_TICKS) { for (Lane lane : lanes) dumpTerrain(level, lane, "afterDrive"); summarize(); cleanup(level); next(Phase.DONE); }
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
 private static void fail(String reason) { LOGGER.error(TAG + "FAILED - " + reason); phase = Phase.DONE; }

 private static void defineLanes() {
  int i = 0;
  for (boolean tapered : new boolean[]{false, true}) {
   String kind = tapered ? "tapered" : "plain";
   lanes.add(new Lane(kind + "-gentle-forward", Terrain.GENTLE, +1, tapered, X0 + LANE_SPACING * i++));
   lanes.add(new Lane(kind + "-gentle-reverse", Terrain.GENTLE, -1, tapered, X0 + LANE_SPACING * i++));
   lanes.add(new Lane(kind + "-steep-forward", Terrain.STEEP, +1, tapered, X0 + LANE_SPACING * i++));
   lanes.add(new Lane(kind + "-steep-reverse", Terrain.STEEP, -1, tapered, X0 + LANE_SPACING * i++));
   lanes.add(new Lane(kind + "-flat", Terrain.FLAT, +1, tapered, X0 + LANE_SPACING * i++));
   lanes.add(new Lane(kind + "-wall", Terrain.WALL, +1, tapered, X0 + LANE_SPACING * i++));
  }
 }

 private static void requestChunks(ServerLevel level) {
  int minCx = Math.floorDiv(X0 - LANE_HALF_WIDTH - 2, 16), maxCx = Math.floorDiv(X0 + LANE_SPACING * lanes.size() + LANE_HALF_WIDTH + 2, 16);
  int minCz = Math.floorDiv(Z0 - LANE_HALF_LENGTH - 2, 16), maxCz = Math.floorDiv(Z0 + LANE_HALF_LENGTH + 2, 16);
  for (int cx = minCx; cx <= maxCx; cx++) for (int cz = minCz; cz <= maxCz; cz++) { level.setChunkForced(cx, cz, true); chunks.add(new long[]{cx, cz}); }
  LOGGER.info(TAG + "requested " + chunks.size() + " chunks for " + lanes.size() + " lanes at floor y=" + FLOOR_Y);
 }

 private static boolean chunksLoaded(ServerLevel level) {
  for (long[] c : chunks) if (level.getChunkSource().getChunkNow((int) c[0], (int) c[1]) == null) return false;
  return true;
 }

 /**
  * A closed bottom-half iron trapdoor: a fixed 3/16-block step nobody can open by hand. Never
  * placed next to a power source, which would open it (a daylight detector did, in an earlier run).
  */
 private static final BlockState LOW_STEP = Blocks.IRON_TRAPDOOR.defaultBlockState()
   .setValue(TrapDoorBlock.HALF, Half.BOTTOM).setValue(TrapDoorBlock.OPEN, false);
 /** An unlit campfire: a fixed 7/16-block step that neither burns nor changes shape. */
 private static final BlockState UNLIT_CAMPFIRE = Blocks.CAMPFIRE.defaultBlockState()
   .setValue(CampfireBlock.LIT, false);

 private static void buildLane(ServerLevel level, Lane lane) {
  BlockState stone = Blocks.STONE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
  for (int dx = -LANE_HALF_WIDTH; dx <= LANE_HALF_WIDTH; dx++) {
   for (int z = Z0 - LANE_HALF_LENGTH; z <= Z0 + LANE_HALF_LENGTH; z++) {
    level.setBlock(new BlockPos(lane.x + dx, FLOOR_Y, z), stone, 3);
    for (int dy = 1; dy <= CLEAR_HEIGHT; dy++) {
     BlockPos pos = new BlockPos(lane.x + dx, FLOOR_Y + dy, z);
     if (!level.getBlockState(pos).isAir()) level.setBlock(pos, air, 3);
    }
   }
  }
  // Block index k along the lane: k = 0 is the block whose near face is obstacleZ.
  BlockState[] steps = switch (lane.terrain) {
   case GENTLE -> new BlockState[]{Blocks.REPEATER.defaultBlockState(), LOW_STEP,
     UNLIT_CAMPFIRE, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(),
     Blocks.STONECUTTER.defaultBlockState(), Blocks.ENCHANTING_TABLE.defaultBlockState(),
     Blocks.END_PORTAL_FRAME.defaultBlockState(), Blocks.MUD.defaultBlockState()};
   case STEEP -> new BlockState[]{LOW_STEP, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(),
     Blocks.ENCHANTING_TABLE.defaultBlockState()};
   default -> new BlockState[0];
  };
  for (int k = 0; k < LANE_HALF_LENGTH; k++) {
   int z = blockZ(lane, k);
   if (Math.abs(z - Z0) > LANE_HALF_LENGTH) break;
   for (int dx = -LANE_HALF_WIDTH; dx <= LANE_HALF_WIDTH; dx++) {
    BlockPos pos = new BlockPos(lane.x + dx, FLOOR_Y + 1, z);
    switch (lane.terrain) {
     case GENTLE, STEEP -> level.setBlock(pos, k < steps.length ? steps[k] : stone, 3);
     case WALL -> { if (k == 0) for (int dy = 0; dy < 3; dy++) level.setBlock(pos.above(dy), stone, 3); }
     case FLAT -> {}
    }
   }
  }
 }

 /** Logs what each ramp lane's step blocks really are and their collision tops. */
 private static void dumpTerrain(ServerLevel level, Lane lane, String when) {
  if (lane.terrain != Terrain.GENTLE && lane.terrain != Terrain.STEEP) return;
  StringBuilder sb = new StringBuilder(TAG + "TERRAIN " + when + " lane=" + lane.name);
  for (int k = -1; k < 9; k++) {
   for (int dy = 0; dy <= 1; dy++) {
    BlockPos pos = new BlockPos(lane.x, FLOOR_Y + 1 + dy, blockZ(lane, k));
    BlockState st = level.getBlockState(pos);
    if (dy == 1 && st.isAir()) continue;
    var shape = st.getCollisionShape(level, pos);
    sb.append(" | k=").append(k).append(dy == 1 ? "+1" : "").append(' ').append(st)
      .append(" colTop=").append(shape.isEmpty() ? "empty" : String.format(Locale.ROOT, "%.4f", shape.max(net.minecraft.core.Direction.Axis.Y)))
      .append(" boxes=").append(shape.toAabbs().size());
   }
  }
  LOGGER.info(sb.toString());
 }

 /** World z of the block at index k ahead of the body along the lane's direction. */
 private static int blockZ(Lane lane, int k) {
  // Forward: the first block spans [obstacleZ, obstacleZ+1). Reverse: [obstacleZ-1, obstacleZ).
  int first = lane.dir > 0 ? (int) Math.ceil(lane.obstacleZ) : (int) Math.floor(lane.obstacleZ) - 1;
  return first + lane.dir * k;
 }
 /** The near face of the first obstacle block as actually placed (after rounding to the grid). */
 private static double obstacleFace(Lane lane) { int z = blockZ(lane, 0); return lane.dir > 0 ? z : z + 1; }

 private static void spawn(ServerLevel level, Lane lane) {
  Vector3d half = new Vector3d(HX, HY, HZ);
  Vector3d center = new Vector3d(lane.x + 0.5, FLOOR_Y + 1 + HY + 0.01, Z0);
  Quaterniond q = new Quaterniond();
  var config = TwoBodyChassis.Config.DEFAULT;
  if (lane.tapered) {
   lane.plan = ChassisEndTaper.plan(new Vector3d(HX, HY / 2, HZ), TwoBodyChassis.lowerMassKg(MASS_KG, config),
     new ChassisEndTaper.Config(TAPER_LENGTH, TAPER_RISE, TAPER_RISE));
  }
  lane.bodies = TwoBodyLifecycle.create(level, center, q, half, MASS_KG, config, lane.plan);
  if (lane.plan != null) {
   lane.taper = ChassisEndTaperBodies.create(level, lane.bodies.lowerBox(), new Vector3d(lane.bodies.lowerBox().getPose().position()), q,
     lane.plan, lane.bodies.upperBox(), p -> new Vector3d(), new Vector3d());
   LOGGER.info(TAG + "lane=" + lane.name + " taper " + ChassisEndTaper.describe(lane.plan));
  }
 }

 private static void driveAndMeasure(Lane lane) {
  for (BoxPhysicsObject b : lane.allBoxes()) b.updatePose();
  var refPose = lane.reference().getPose();
  Vector3d pos = new Vector3d(refPose.position());
  Quaterniond rot = new Quaterniond(refPose.orientation());
  if (!pos.isFinite() || !Double.isFinite(rot.w)) { lane.nonFinite = true; return; }
  lane.maxRise = Math.max(lane.maxRise, pos.y - lane.start.y);
  lane.progress = (pos.z - lane.start.z) * lane.dir;
  Vector3d forward = rot.transform(new Vector3d(0, 0, 1));
  lane.maxPitchDeg = Math.max(lane.maxPitchDeg, Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, Math.abs(forward.y))))));
  if (lane.taper != null) for (var p : lane.taper.pieces()) {
   Vector3d expected = ChassisEndTaper.pieceWorldPosition(pos, rot, p.piece());
   lane.maxTaperDrift = Math.max(lane.maxTaperDrift, expected.distance(new Vector3d(p.box().getPose().position())));
  }
  if (lane.terrain == Terrain.WALL) {
   double face = obstacleFace(lane);
   for (BoxPhysicsObject b : lane.allBoxes()) {
    var pose = b.getPose(); var h = b.getHalfExtents();
    for (int i = 0; i < 8; i++) {
     Vector3d corner = new Vector3d((i & 1) == 0 ? -h.x() : h.x(), (i & 2) == 0 ? -h.y() : h.y(), (i & 4) == 0 ? -h.z() : h.z());
     double z = new Quaterniond(pose.orientation()).transform(corner).add(pose.position()).z;
     lane.maxWallPenetration = Math.max(lane.maxWallPenetration, (z - face) * lane.dir);
    }
   }
  }
  // Same push for every lane: capped velocity controller on the reference body.
  Vector3d velocity = lane.bodies.lowerHandle().getLinearVelocity(new Vector3d());
  double along = velocity.z * lane.dir;
  double impulse = Math.max(0, Math.min(MAX_IMPULSE_PER_TICK, MASS_KG * (TARGET_SPEED - along)));
  double referenceMass = lane.reference().getMass();
  lane.bodies.lowerHandle().addLinearAndAngularVelocity(new Vector3d(0, 0, lane.dir * impulse / referenceMass), new Vector3d());
 }

 /**
  * Which surfaces each box touches: every box corner within 6 cm of the collision top below it
  * (or inside a block), with the ramp cell it is over, and a 10 cm cast along the drive
  * direction from each such corner naming any riser face just ahead. Cells are counted from the
  * first ramp block (k=0); the step heights are in the TERRAIN lines.
  */
 private static void logContacts(ServerLevel level, Lane lane, String when) {
  var pose0 = lane.reference().getPose();
  Vector3d vel = lane.bodies.lowerHandle().getLinearVelocity(new Vector3d());
  Vector3d fwd0 = new Quaterniond(pose0.orientation()).transform(new Vector3d(0, 0, 1));
  double along = vel.z * lane.dir;
  StringBuilder sb = new StringBuilder(TAG + "CONTACT " + when + " lane=" + lane.name + String.format(Locale.ROOT,
    " progress=%.3f rise=%.3f pitchDeg=%.2f speed=%.3f push=%.1f",
    lane.progress, new Vector3d(pose0.position()).y - lane.start.y, Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, fwd0.y * lane.dir)))),
    along, Math.max(0, Math.min(MAX_IMPULSE_PER_TICK, MASS_KG * (TARGET_SPEED - along)))));
  var names = new ArrayList<String>(List.of("lower", "upper"));
  if (lane.taper != null) for (var p : lane.taper.pieces()) names.add(p.piece().label());
  var boxes = lane.allBoxes();
  double face = obstacleFace(lane);
  for (int b = 0; b < boxes.size(); b++) {
   var box = boxes.get(b); box.updatePose();
   var pose = box.getPose(); var h = box.getHalfExtents(); var rot = new Quaterniond(pose.orientation());
   for (int i = 0; i < 8; i++) {
    Vector3d c = rot.transform(new Vector3d((i & 1) == 0 ? -h.x() : h.x(), (i & 2) == 0 ? -h.y() : h.y(), (i & 4) == 0 ? -h.z() : h.z())).add(pose.position());
    if (!loaded(level, c.x, c.z)) { sb.append(String.format(Locale.ROOT, " | %s corner%d NOT-IN-LOADED-CHUNK at (%.2f,%.2f,%.2f)", names.get(b), i, c.x, c.y, c.z)); continue; }
    double top = topBelow(level, c.x, c.y + 1.0, c.z);
    double gap = c.y - top;
    if (!(gap < 0.06)) continue;
    double past = (c.z - face) * lane.dir;
    sb.append(String.format(Locale.ROOT, " | %s corner%d past=%.3f cell=%d h=%.3f gap=%.3f", names.get(b), i, past, (int) Math.floor(past), c.y - (FLOOR_Y + 1), gap));
    Vector3d from = new Vector3d(c.x, c.y + 0.005, c.z), to = new Vector3d(from).add(0, 0, 0.1 * lane.dir);
    var hit = level.clip(new ClipContext(new Vec3(from.x, from.y, from.z), new Vec3(to.x, to.y, to.z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
    if (hit.getType() == HitResult.Type.MISS) sb.append(" ahead=clear");
    else {
     double d = hit.getLocation().distanceTo(new Vec3(from.x, from.y, from.z));
     double riserTop = topBelow(level, hit.getLocation().x, from.y + 1.0, hit.getLocation().z + 0.01 * lane.dir) - (FLOOR_Y + 1);
     sb.append(String.format(Locale.ROOT, " ahead=%s@%.3f face=%s riserTop=%.3f", d < 1e-4 ? "INSIDE" : "hit", d, ((BlockHitResult) hit).getDirection(), riserTop));
    }
   }
  }
  LOGGER.info(sb.toString());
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

 private static void logLane(String when, Lane lane) {
  LOGGER.info(TAG + when + " lane=" + lane.name + String.format(Locale.ROOT,
    " progress=%.3f maxRise=%.3f maxPitchDeg=%.2f maxTaperJointDrift=%.4f wallPenetration=%s nonFinite=%s",
    lane.progress, lane.maxRise, lane.maxPitchDeg, lane.maxTaperDrift,
    lane.terrain == Terrain.WALL ? String.format(Locale.ROOT, "%.3f", lane.maxWallPenetration) : "n/a", lane.nonFinite));
 }

 private static Lane lane(String name) { return lanes.stream().filter(l -> l.name.equals(name)).findFirst().orElseThrow(); }

 private static void summarize() {
  for (Lane lane : lanes) logLane("FINAL", lane);
  List<String> failures = new ArrayList<>();
  for (String ramp : new String[]{"gentle-forward", "gentle-reverse", "steep-forward", "steep-reverse"}) {
   Lane t = lane("tapered-" + ramp), p = lane("plain-" + ramp);
   boolean tClimbed = t.maxRise >= CLIMBED_RISE, pClimbed = p.maxRise >= CLIMBED_RISE;
   LOGGER.info(TAG + "COMPARE " + ramp + String.format(Locale.ROOT,
     " plain(climbed=%s rise=%.3f progress=%.3f) tapered(climbed=%s rise=%.3f progress=%.3f)",
     pClimbed, p.maxRise, p.progress, tClimbed, t.maxRise, t.progress));
   if (!tClimbed) failures.add("tapered " + ramp + " did not climb (rise " + t.maxRise + ")");
  }
  Lane pf = lane("plain-flat"), tf = lane("tapered-flat");
  LOGGER.info(TAG + "COMPARE flat" + String.format(Locale.ROOT, " plain(progress=%.3f) tapered(progress=%.3f)", pf.progress, tf.progress));
  if (pf.progress < FLAT_MIN_PROGRESS) failures.add("plain flat lane barely moved (" + pf.progress + ") - drive not working");
  if (tf.progress < FLAT_PROGRESS_RATIO * pf.progress) failures.add("tapered flat progress " + tf.progress + " < " + FLAT_PROGRESS_RATIO + " x plain " + pf.progress);
  for (String name : new String[]{"plain-wall", "tapered-wall"}) {
   Lane w = lane(name);
   LOGGER.info(TAG + "COMPARE wall lane=" + name + String.format(Locale.ROOT, " maxPenetration=%.3f progress=%.3f", w.maxWallPenetration, w.progress));
   if (w.maxWallPenetration > WALL_MAX_PENETRATION) failures.add(name + " passed into the wall by " + w.maxWallPenetration);
  }
  for (Lane l : lanes) {
   if (l.nonFinite) failures.add(l.name + " went non-finite");
   if (l.maxTaperDrift > MAX_TAPER_JOINT_DRIFT) failures.add(l.name + " end box drifted " + l.maxTaperDrift + " from its joint");
  }
  boolean plainStalledSomewhere = false;
  for (String ramp : new String[]{"gentle-forward", "gentle-reverse", "steep-forward", "steep-reverse"})
   plainStalledSomewhere |= lane("plain-" + ramp).maxRise < CLIMBED_RISE;
  LOGGER.info(TAG + "SUMMARY result=" + (failures.isEmpty() ? "PASS" : "FAIL") + " plainBoxStalledOnARamp=" + plainStalledSomewhere
    + (failures.isEmpty() ? "" : " failures=" + failures));
  LOGGER.info(TAG + "COMPLETE");
 }

 private static void cleanup(ServerLevel level) {
  for (Lane lane : lanes) {
   try { ChassisEndTaperBodies.remove(level, lane.taper); } catch (RuntimeException ex) { LOGGER.error(TAG + "cleanup failed for end boxes in " + lane.name, ex); }
   try { if (lane.bodies != null) TwoBodyLifecycle.remove(level, lane.bodies); } catch (RuntimeException ex) { LOGGER.error(TAG + "cleanup failed for " + lane.name, ex); }
  }
 }
}
