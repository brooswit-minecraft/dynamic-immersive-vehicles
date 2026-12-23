package io.github.brooswitminecraft.div;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

/**
 * QA-ONLY trace for the slow forward seam stall (PR #65 investigation). Never merge.
 *
 * <p>On by default in this QA build ({@code -Ddiv.seamTrace=false} turns it off). For every
 * DIV ground vehicle with throttle applied and moving slower than 2 m/s it writes, every 5 ticks,
 * one {@code [DIV seamTrace] SAMPLE} line to the log of the side that runs physics (the
 * integrated server's latest.log in singleplayer), and one {@code STALL} line whenever the
 * vehicle has moved less than 2 cm along its own forward axis in 20 ticks with throttle on. A
 * {@code SHAPE} line describes each vehicle's collider layout once.
 *
 * <p>"Contact" here is geometric: a collider corner within 8 cm of (or inside) the block
 * collision below it, read with the same COLLIDER clip the wheels use, plus a 10 cm cast along
 * the travel direction from that corner. It is not Rapier's own contact list, which Sable does
 * not expose. Every clip is skipped for a chunk that is not already loaded, so the trace can
 * never make the server load a chunk.
 */
final class SeamContactTrace {
 static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("div.seamTrace", "true"));
 private static final Logger LOGGER = LogUtils.getLogger();
 private static final String TAG = "[DIV seamTrace] ";
 private static final int SAMPLE_EVERY = 5, STALL_WINDOW = 20, MAX_LINES_PER_VEHICLE = 3000;
 private static final double SLOW_SPEED = 2.0, NEAR_GAP = 0.08, STALL_PROGRESS = 0.02;

 /** One collider box with its role ("lower", "single", "upper" or a taper piece label). */
 record NamedBox(String name, BoxPhysicsObject box) {}

 /** One wheel's suspension ray this tick, as PhysicsBridge computed it. */
 record WheelSample(int index, Vector3dc localOffset, double radius, double travel, boolean upperOwned, Vector3dc rayStart,
   boolean hit, Vec3 hitLocation, BlockPos hitBlock, String hitFace, double compression, double loadN, double driveShare) {}

 private static final class State {
  long ticks, throttleTicks; int lines; boolean shapeLogged; boolean stalled;
  final double[] progressRing = new double[STALL_WINDOW]; int ringFilled;
  double progress; Vector3d lastPosition;
 }
 private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

 private SeamContactTrace() {}

 static void forget(UUID id) { STATES.remove(id); }

 /** Cheap per-tick gate: advances the vehicle's own progress record and says whether this tick
  *  gets a SAMPLE or STALL line ("" for neither). */
 static String decide(UUID id, double throttle, Vector3dc position, Vector3dc forward, Vector3dc velocity) {
  if (!ENABLED) return "";
  State s = STATES.computeIfAbsent(id, k -> new State());
  s.ticks++;
  if (s.lastPosition != null) s.progress += new Vector3d(position).sub(s.lastPosition).dot(forward);
  s.lastPosition = new Vector3d(position);
  boolean throttleOn = Math.abs(throttle) > 0.05;
  // The stall window counts only ticks with throttle on, so pressing the throttle from rest is
  // not itself a stall.
  if (!throttleOn) { s.stalled = false; s.ringFilled = 0; return ""; }
  int slot = (int) (s.throttleTicks++ % STALL_WINDOW);
  double past = s.progressRing[slot];
  s.progressRing[slot] = s.progress;
  boolean windowFull = s.ringFilled >= STALL_WINDOW;
  if (s.ringFilled < STALL_WINDOW) s.ringFilled++;
  if (s.lines >= MAX_LINES_PER_VEHICLE) return "";
  double speed = velocity.dot(forward);
  if (windowFull && Math.abs(s.progress - past) < STALL_PROGRESS) {
   if (!s.stalled) { s.stalled = true; return "STALL"; }
  } else if (windowFull && Math.abs(s.progress - past) > 0.2) s.stalled = false;
  if (Math.abs(speed) < SLOW_SPEED && s.ticks % SAMPLE_EVERY == 0) return "SAMPLE";
  return "";
 }

 static boolean needsShape(UUID id) {
  State s = STATES.get(id);
  return s != null && !s.shapeLogged;
 }

 static void shape(UUID id, String key, String text) {
  State s = STATES.computeIfAbsent(id, k -> new State());
  s.shapeLogged = true; s.lines++;
  LOGGER.info(TAG + "SHAPE entity=" + id + " key=" + key + " " + text);
 }

 static void sample(String kind, ServerLevel level, UUID id, String key, Vector3dc position, Quaterniond q, Vector3dc velocity,
   Vector3dc angular, double throttle, double drive, boolean braking, boolean twoBody, List<NamedBox> boxes, List<WheelSample> wheels) {
  State s = STATES.computeIfAbsent(id, k -> new State());
  s.lines++;
  Vector3d forward = q.transform(new Vector3d(0, 0, 1)), up = q.transform(new Vector3d(0, 1, 0));
  double speed = velocity.dot(forward);
  // Travel direction for the "ahead" casts: the vehicle's horizontal forward, flipped when it is
  // moving backwards (or reverse throttle).
  double sign = speed < -0.05 || (Math.abs(speed) <= 0.05 && throttle < 0) ? -1 : 1;
  Vector3d travel = new Vector3d(forward.x, 0, forward.z);
  if (travel.lengthSquared() < 1e-9) travel.set(0, 0, 1); else travel.normalize();
  travel.mul(sign);
  StringBuilder sb = new StringBuilder(TAG).append(kind).append(" entity=").append(id).append(" key=").append(key)
    .append(String.format(Locale.ROOT, " tick=%d pos=(%.3f,%.3f,%.3f) speed=%.3f pitchDeg=%.2f rollDeg=%.2f angVel=(%.3f,%.3f,%.3f) throttle=%.3f drive=%.3f braking=%s twoBody=%s progress=%.3f",
      s.ticks, position.x(), position.y(), position.z(), speed, Math.toDegrees(Math.asin(clamp(forward.y))),
      Math.toDegrees(Math.atan2(-new Vector3d(1, 0, 0).rotate(q).y, up.y)), angular.x(), angular.y(), angular.z(),
      throttle, drive, braking, twoBody, s.progress));
  for (WheelSample w : wheels) {
   sb.append(String.format(Locale.ROOT, " | wheel%d local=(%.3f,%.3f,%.3f) r=%.3f %s", w.index(), w.localOffset().x(), w.localOffset().y(), w.localOffset().z(),
     w.radius(), w.upperOwned() ? "upperOwned" : "lowerOwned"));
   if (!w.hit()) {
    sb.append(String.format(Locale.ROOT, " MISS rayStart=(%.3f,%.3f,%.3f) loadN=0", w.rayStart().x(), w.rayStart().y(), w.rayStart().z()));
    appendMissDetail(sb, level, w, up);
    continue;
   }
   sb.append(String.format(Locale.ROOT, " hit=(%.3f,%.3f,%.3f) block=%s face=%s compression=%.3f/%.3f loadN=%.0f driveShare=%.2f",
     w.hitLocation().x, w.hitLocation().y, w.hitLocation().z, blockName(level, w.hitBlock()), w.hitFace(), w.compression(), w.radius() + w.travel(),
     w.loadN(), w.driveShare()));
   // What the tyre's leading point meets just ahead of its ground contact (a riser the ray
   // cannot see, since it only looks straight down).
   appendAhead(sb, level, new Vec3(w.hitLocation().x, w.hitLocation().y + 0.005, w.hitLocation().z), travel, "tyreAhead");
  }
  for (NamedBox nb : boxes) {
   BoxPhysicsObject box = nb.box();
   if (box == null || !box.isActive()) { sb.append(" | ").append(nb.name()).append(" INACTIVE"); continue; }
   box.updatePose();
   var pose = box.getPose();
   var h = box.getHalfExtents();
   Quaterniond rot = new Quaterniond(pose.orientation());
   double minGap = Double.POSITIVE_INFINITY; int minCorner = -1;
   List<String> near = new ArrayList<>();
   for (int i = 0; i < 8; i++) {
    Vector3d c = rot.transform(new Vector3d((i & 1) == 0 ? -h.x() : h.x(), (i & 2) == 0 ? -h.y() : h.y(), (i & 4) == 0 ? -h.z() : h.z())).add(pose.position());
    if (!loaded(level, c.x, c.z)) continue;
    double top = topBelow(level, c.x, c.y + 1.0, c.z);
    if (!Double.isFinite(top)) continue;
    double gap = c.y - top;
    if (gap < minGap) { minGap = gap; minCorner = i; }
    if (!(gap < NEAR_GAP)) continue;
    StringBuilder cs = new StringBuilder(String.format(Locale.ROOT, "c%d(%.3f,%.3f,%.3f) gap=%.3f under=%s", i, c.x, c.y, c.z, gap,
      blockName(level, BlockPos.containing(c.x, top - 1e-4, c.z))));
    appendAhead(cs, level, new Vec3(c.x, c.y + 0.005, c.z), travel, "ahead");
    near.add(cs.toString());
   }
   sb.append(String.format(Locale.ROOT, " | %s center=(%.3f,%.3f,%.3f) half=(%.3f,%.3f,%.3f) minGap=%s@c%d", nb.name(),
     pose.position().x(), pose.position().y(), pose.position().z(), h.x(), h.y(), h.z(),
     Double.isFinite(minGap) ? String.format(Locale.ROOT, "%.3f", minGap) : "n/a", minCorner));
   for (String n : near) sb.append(" ").append(n);
  }
  LOGGER.info(sb.toString());
 }

 /** For a wheel whose suspension ray found nothing: the ray's reach and direction, whether its
  *  start point already lies inside a collision box (and whose), the real surface straight
  *  below the start and its gap, and the same cast repeated now, so a log can tell "ground out of
  *  reach" from "ground in reach but the query skipped it". */
 private static void appendMissDetail(StringBuilder sb, ServerLevel level, WheelSample w, Vector3d up) {
  Vec3 start = new Vec3(w.rayStart().x(), w.rayStart().y(), w.rayStart().z());
  double reach = w.radius() + w.travel();
  sb.append(String.format(Locale.ROOT, " reach=%.3f rayDir=(%.3f,%.3f,%.3f)", reach, -up.x, -up.y, -up.z));
  if (!loaded(level, start.x, start.z)) { sb.append(" ground=unloaded"); return; }
  BlockPos cell = BlockPos.containing(start);
  boolean inside = false;
  for (var b : level.getBlockState(cell).getCollisionShape(level, cell).toAabbs()) {
   double lx = start.x - cell.getX(), ly = start.y - cell.getY(), lz = start.z - cell.getZ();
   if (lx >= b.minX && lx <= b.maxX && ly >= b.minY && ly <= b.maxY && lz >= b.minZ && lz <= b.maxZ) { inside = true; break; }
  }
  sb.append(" startCell=").append(blockName(level, cell)).append(" startInsideCollision=").append(inside);
  double top = topBelow(level, start.x, start.y + 1.0, start.z);
  if (Double.isFinite(top)) {
   BlockPos under = BlockPos.containing(start.x, top - 1e-4, start.z);
   sb.append(String.format(Locale.ROOT, " surfaceBelowStart=%.3f gap=%.3f block=%s", top, start.y - top, blockName(level, under)));
  } else sb.append(" surfaceBelowStart=none");
  Vec3 end = start.add(-up.x * reach, -up.y * reach, -up.z * reach);
  if (!loaded(level, end.x, end.z)) { sb.append(" recast=unloaded"); return; }
  var hit = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
  if (hit.getType() == HitResult.Type.MISS) sb.append(" recast=MISS");
  else sb.append(String.format(Locale.ROOT, " recast=hit@%.3f inside=%s block=%s", hit.getLocation().distanceTo(start),
    ((BlockHitResult) hit).isInside(), blockName(level, ((BlockHitResult) hit).getBlockPos())));
 }

 private static void appendAhead(StringBuilder sb, ServerLevel level, Vec3 from, Vector3d travel, String label) {
  Vec3 to = from.add(travel.x * 0.1, 0, travel.z * 0.1);
  if (!loaded(level, from.x, from.z) || !loaded(level, to.x, to.z)) { sb.append(' ').append(label).append("=unloaded"); return; }
  var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
  if (hit.getType() == HitResult.Type.MISS) { sb.append(' ').append(label).append("=clear"); return; }
  BlockHitResult bh = (BlockHitResult) hit;
  double d = hit.getLocation().distanceTo(from);
  double riserTop = topBelow(level, hit.getLocation().x + travel.x * 0.01, from.y + 1.0, hit.getLocation().z + travel.z * 0.01);
  sb.append(String.format(Locale.ROOT, " %s=%s@%.3f face=%s block=%s riserTopAbove=%.3f", label, d < 1e-4 ? "INSIDE" : "hit", d, bh.getDirection(),
    blockName(level, bh.getBlockPos()), riserTop - from.y));
 }

 private static String blockName(ServerLevel level, BlockPos pos) {
  if (pos == null || !level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return "?";
  return level.getBlockState(pos).toString().replace("Block{", "").replace("}", "") + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
 }

 private static boolean loaded(ServerLevel level, double x, double z) {
  return Double.isFinite(x) && Double.isFinite(z) && level.getChunkSource().hasChunk(Mth.floor(x) >> 4, Mth.floor(z) >> 4);
 }

 private static double topBelow(ServerLevel level, double x, double fromY, double z) {
  if (!loaded(level, x, z) || !Double.isFinite(fromY)) return Double.NaN;
  var hit = level.clip(new ClipContext(new Vec3(x, fromY, z), new Vec3(x, fromY - 4, z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
  return hit.getType() == HitResult.Type.MISS ? Double.NaN : hit.getLocation().y;
 }

 private static double clamp(double v) { return Math.max(-1, Math.min(1, v)); }
}
