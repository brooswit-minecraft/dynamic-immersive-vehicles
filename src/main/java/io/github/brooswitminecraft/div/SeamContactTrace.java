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
 * QA-ONLY trace for the Mercedes ramp drive (PR #65 investigation, successor with the underside
 * raise). Never merge.
 *
 * <p>On by default in this QA build ({@code -Ddiv.seamTrace=false} turns it off). For every DIV
 * ground vehicle it writes one {@code [DIV seamTrace] SAMPLE} line EVERY tick while the throttle
 * is on, for 100 ticks after it is released, and while the body turns faster than 0.5 rad/s (so a
 * flip is caught to the end), to the log of the side that runs physics (the integrated server's
 * latest.log in singleplayer). A {@code STALL} line marks the vehicle moving less than 2 cm along
 * its own forward axis in 20 ticks with throttle on, and an {@code UNSTABLE} line marks the first
 * tick of an episode with roll over 25 degrees, pitch over 35 degrees or a turn rate over
 * 2 rad/s. A {@code SHAPE} line describes each vehicle's collider layout once.
 *
 * <p>Each SAMPLE has: position, velocity (with its vertical part), yaw/pitch/roll, turn rate in
 * the body's own axes; per wheel the suspension hit, compression, load in newtons and drive
 * share, and the load totals front/rear/left/right with the centre of the load against the
 * vehicle's weight; per collider box (lower, upper, taper pieces) its live pose, its rotation
 * against the lower box, the gap between its bottom face and the block collision under it on a
 * 3 x 7 grid (so the middle of the underside is covered, not only the corners), and every grid
 * point within 8 cm of or inside the ramp, with what lies 10 cm ahead of it. Wheel loads are read
 * before the optional anti-roll and drive-sharing passes; SHAPE says whether those are on.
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
 private static final int STALL_WINDOW = 20, AFTER_THROTTLE_TICKS = 100, MAX_LINES_PER_VEHICLE = 12000;
 private static final double NEAR_GAP = 0.08, STALL_PROGRESS = 0.02, TUMBLE_RATE = 0.5;
 private static final double UNSTABLE_ROLL_DEG = 25, UNSTABLE_PITCH_DEG = 35, UNSTABLE_RATE = 2.0;

 /** One collider box with its role ("lower", "single", "upper" or a taper piece label). */
 record NamedBox(String name, BoxPhysicsObject box) {}

 /** One wheel's suspension ray this tick, as PhysicsBridge computed it. */
 record WheelSample(int index, Vector3dc localOffset, double radius, double travel, boolean upperOwned, Vector3dc rayStart,
   boolean hit, Vec3 hitLocation, BlockPos hitBlock, String hitFace, double compression, double loadN, double driveShare) {}

 private static final class State {
  long ticks, throttleTicks, lastThrottleTick = Long.MIN_VALUE / 2; int lines; boolean shapeLogged; boolean stalled, unstable;
  final double[] progressRing = new double[STALL_WINDOW]; int ringFilled;
  double progress; Vector3d lastPosition;
 }
 private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

 private SeamContactTrace() {}

 static void forget(UUID id) { STATES.remove(id); }

 /** Cheap per-tick gate: advances the vehicle's own progress record and says whether this tick
  *  gets a SAMPLE, STALL or UNSTABLE line ("" for none). */
 static String decide(UUID id, double throttle, Vector3dc position, Quaterniond q, Vector3dc forward, Vector3dc velocity, Vector3dc angular) {
  if (!ENABLED) return "";
  State s = STATES.computeIfAbsent(id, k -> new State());
  s.ticks++;
  if (s.lastPosition != null) s.progress += new Vector3d(position).sub(s.lastPosition).dot(forward);
  s.lastPosition = new Vector3d(position);
  boolean throttleOn = Math.abs(throttle) > 0.05;
  double rate = angular.length();
  double pitch = Math.abs(pitchDeg(q)), roll = Math.abs(rollDeg(q));
  String event = "";
  boolean unstableNow = roll > UNSTABLE_ROLL_DEG || pitch > UNSTABLE_PITCH_DEG || rate > UNSTABLE_RATE;
  if (unstableNow && !s.unstable) { s.unstable = true; event = "UNSTABLE"; }
  else if (!unstableNow && roll < UNSTABLE_ROLL_DEG * 0.5 && pitch < UNSTABLE_PITCH_DEG * 0.5 && rate < UNSTABLE_RATE * 0.25) s.unstable = false;
  if (throttleOn) {
   s.lastThrottleTick = s.ticks;
   // The stall window counts only ticks with throttle on, so pressing the throttle from rest is
   // not itself a stall.
   int slot = (int) (s.throttleTicks++ % STALL_WINDOW);
   double past = s.progressRing[slot];
   s.progressRing[slot] = s.progress;
   boolean windowFull = s.ringFilled >= STALL_WINDOW;
   if (s.ringFilled < STALL_WINDOW) s.ringFilled++;
   if (windowFull && Math.abs(s.progress - past) < STALL_PROGRESS) {
    if (!s.stalled) { s.stalled = true; if (event.isEmpty()) event = "STALL"; }
   } else if (windowFull && Math.abs(s.progress - past) > 0.2) s.stalled = false;
  } else { s.stalled = false; s.ringFilled = 0; }
  if (s.lines >= MAX_LINES_PER_VEHICLE) return "";
  if (!event.isEmpty()) return event;
  if (throttleOn || s.ticks - s.lastThrottleTick <= AFTER_THROTTLE_TICKS || rate > TUMBLE_RATE || s.unstable) return "SAMPLE";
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
   Vector3dc angular, double throttle, double drive, boolean braking, boolean twoBody, List<NamedBox> boxes, List<WheelSample> wheels,
   double massKg, double gravity) {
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
    .append(String.format(Locale.ROOT, " tick=%d pos=(%.3f,%.3f,%.3f) vel=(%.3f,%.3f,%.3f) speed=%.3f vertSpeed=%.3f yawDeg=%.2f pitchDeg=%.2f rollDeg=%.2f angVel=(%.3f,%.3f,%.3f) angVelBody(pitch=%.3f,yaw=%.3f,roll=%.3f) throttle=%.3f drive=%.3f braking=%s twoBody=%s progress=%.3f",
      s.ticks, position.x(), position.y(), position.z(), velocity.x(), velocity.y(), velocity.z(), speed, velocity.y(),
      Math.toDegrees(Math.atan2(forward.x, forward.z)), pitchDeg(q), rollDeg(q), angular.x(), angular.y(), angular.z(),
      bodyAngular(q, angular).x, bodyAngular(q, angular).y, bodyAngular(q, angular).z, throttle, drive, braking, twoBody, s.progress));
  // Load totals: where the wheels are holding the car up, against its weight.
  double total = 0, front = 0, rear = 0, left = 0, right = 0, copX = 0, copZ = 0, minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
  for (WheelSample w : wheels) { minZ = Math.min(minZ, w.localOffset().z()); maxZ = Math.max(maxZ, w.localOffset().z()); }
  double midZ = (minZ + maxZ) / 2;
  int grounded = 0;
  for (WheelSample w : wheels) {
   if (!w.hit()) continue;
   grounded++;
   double n = w.loadN(); total += n; copX += n * w.localOffset().x(); copZ += n * w.localOffset().z();
   if (w.localOffset().z() > midZ) front += n; else rear += n;
   if (w.localOffset().x() > 0) left += n; else right += n;
  }
  double weight = massKg * gravity;
  sb.append(String.format(Locale.ROOT, " | loads grounded=%d/%d total=%.0f weight=%.0f ratio=%.2f front=%.0f rear=%.0f left(+x)=%.0f right(-x)=%.0f loadCentreLocal=%s",
    grounded, wheels.size(), total, weight, weight > 0 ? total / weight : 0, front, rear, left, right,
    total > 1e-6 ? String.format(Locale.ROOT, "(%.3f,%.3f)", copX / total, copZ / total) : "none"));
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
  Quaterniond lowerRot = null; Vector3d lowerPos = null;
  for (NamedBox nb : boxes) {
   BoxPhysicsObject box = nb.box();
   if (box == null || !box.isActive()) { sb.append(" | ").append(nb.name()).append(" INACTIVE"); continue; }
   box.updatePose();
   var pose = box.getPose();
   var h = box.getHalfExtents();
   Quaterniond rot = new Quaterniond(pose.orientation());
   Vector3d pos = new Vector3d(pose.position().x(), pose.position().y(), pose.position().z());
   String rel = "";
   if (lowerRot == null) { lowerRot = rot; lowerPos = pos; }
   else {
    // Rotation and offset against the first (lower or single) box: a fixed joint keeps these
    // constant, so drift here means the joint is giving way.
    Quaterniond d = new Quaterniond(lowerRot).conjugate().mul(rot);
    double angle = Math.toDegrees(2 * Math.acos(clamp(Math.abs(d.w))));
    Vector3d off = new Quaterniond(lowerRot).conjugate().transform(new Vector3d(pos).sub(lowerPos));
    rel = String.format(Locale.ROOT, " relToLower(angleDeg=%.2f offsetLocal=(%.4f,%.4f,%.4f))", angle, off.x, off.y, off.z);
   }
   double minGap = Double.POSITIVE_INFINITY; String minAt = "-";
   int touching = 0, sampled = 0;
   List<String> near = new ArrayList<>();
   for (int ix = -1; ix <= 1; ix++) for (int iz = -3; iz <= 3; iz++) {
    double lx = ix * h.x(), lz = iz / 3.0 * h.z();
    Vector3d c = rot.transform(new Vector3d(lx, -h.y(), lz)).add(pos);
    if (!loaded(level, c.x, c.z)) continue;
    double top = topBelow(level, c.x, c.y + 1.0, c.z);
    if (!Double.isFinite(top)) continue;
    sampled++;
    double gap = c.y - top;
    String at = String.format(Locale.ROOT, "(%.2f,%.2f)", lx, lz);
    if (gap < minGap) { minGap = gap; minAt = at; }
    if (!(gap < NEAR_GAP)) continue;
    touching++;
    StringBuilder cs = new StringBuilder(String.format(Locale.ROOT, "pt%s w(%.3f,%.3f,%.3f) gap=%.3f under=%s", at, c.x, c.y, c.z, gap,
      blockName(level, BlockPos.containing(c.x, top - 1e-4, c.z))));
    appendAhead(cs, level, new Vec3(c.x, c.y + 0.005, c.z), travel, "ahead");
    near.add(cs.toString());
   }
   sb.append(String.format(Locale.ROOT, " | %s center=(%.3f,%.3f,%.3f) half=(%.3f,%.3f,%.3f)%s bottomGrid sampled=%d touching=%d minGap=%s@%s", nb.name(),
     pos.x, pos.y, pos.z, h.x(), h.y(), h.z(), rel, sampled, touching,
     Double.isFinite(minGap) ? String.format(Locale.ROOT, "%.3f", minGap) : "n/a", minAt));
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

 private static double pitchDeg(Quaterniond q) { return Math.toDegrees(Math.asin(clamp(q.transform(new Vector3d(0, 0, 1)).y))); }

 private static double rollDeg(Quaterniond q) {
  Vector3d up = q.transform(new Vector3d(0, 1, 0)), right = q.transform(new Vector3d(1, 0, 0));
  return Math.toDegrees(Math.atan2(-right.y, up.y));
 }

 /** World angular velocity in the body's own axes: x = pitch rate, y = yaw rate, z = roll rate. */
 private static Vector3d bodyAngular(Quaterniond q, Vector3dc angular) {
  return new Quaterniond(q).conjugate().transform(new Vector3d(angular));
 }
}
