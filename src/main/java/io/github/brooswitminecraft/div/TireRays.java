package io.github.brooswitminecraft.div;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Looks for what a tire stands on: straight under the axle, and at {@link WheelRim}'s places around it. */
final class TireRays {
 private TireRays() {}
 /** How far above the wheel's anchor something may reach and still be ground the wheel has sunk into
  * or rolls up on: a whole block that stands on the ground of a loaded wheel. More is a wall. */
 static final double WALL = .5;

 /**
  * @param stand how far below the anchor the tire's lowest point is, and where on the tire it is held
  * @param hit the block that holds it. Its material and face count for grip. Its place is on the
  *   tire's rim, not under the axle, so it is not where the wheel's forces act
  */
 record Contact(WheelRim.Stand stand, BlockHitResult hit) {
  /** Where the wheel's forces act: straight below its anchor, wherever on the tire it is held. */
  Vector3d acts(Vector3dc anchor, Vector3dc up) { return new Vector3d(anchor).fma(-stand.distance(), up); }
 }

 /**
  * @param rolls the way the wheel itself points, steering included
  * @param hanging how far below the anchor the tire's lowest point is with its spring let out
  * @param search how far below the anchor to look
  * @return null when neither the axle nor the tire has ground in reach
  */
 static Contact find(BlockGetter level, Vector3dc anchor, Vector3dc up, Vector3dc rolls, double radius, double hanging, double search) {
  BlockHitResult seen = down(level, anchor, up, search), under = wall(level, seen, anchor) ? foot(level, seen, anchor, up, search) : seen;
  double below = under == null || under.getType() == HitResult.Type.MISS ? Double.NaN
    : under == seen ? distance(under, anchor) : below(under, anchor, up);
  var rim = new BlockHitResult[WheelRim.REACH.length];
  var stand = WheelRim.stand(radius, below, hanging, (i, farthest) -> {
   Vector3d from = WheelRim.from(anchor, rolls, radius, i);
   double length = Math.min(search, farthest);
   rim[i] = down(level, from, up, length);
   // A loaded, low wheel can have its rim ray begin INSIDE the next half-slab even though that
   // step is within the existing permitted rise. Starting inside alone does not distinguish it
   // from a wall. Only when the axle has known ground, look from just above the highest permitted
   // step, not above an arbitrary wall. Keep the usual top-face, rise and tire-shape checks.
   double lift = WheelRim.STEP - below + EDGE;
   if (rim[i].isInside() && Double.isFinite(below) && below >= 0 && lift > EDGE) {
    BlockHitResult top = down(level, new Vector3d(from).fma(lift, up), up, length + lift);
    double reading = WheelRim.reading(top.getType() != HitResult.Type.MISS, top.isInside(),
      top.getDirection() == Direction.UP, below(top, from, up));
    // Never put the effective contact above the suspension anchor or replace the real support
    // block with a non-top/inside hit. WheelRim still applies its exact STEP limit.
    if (Double.isFinite(reading) && reading + WheelRim.drop(radius, WheelRim.REACH[i]) >= 0) {
     rim[i] = top;
     return reading;
    }
   }
   return WheelRim.reading(rim[i].getType() != HitResult.Type.MISS, rim[i].isInside(), rim[i].getDirection() == Direction.UP, distance(rim[i], from));
  });
  return stand == null ? null : new Contact(stand, stand.on(under, rim));
 }

 /** Whether the look under the axle met a wall and not the ground: it began inside one, or a leaning
  * vehicle's wheel looks into the side of one. The riser of a step stays ground, as does a block
  * that the wheel has sunk into. */
 private static boolean wall(BlockGetter level, BlockHitResult hit, Vector3dc anchor) {
  if (hit.getType() == HitResult.Type.MISS || !hit.isInside() && hit.getDirection().getAxis().isVertical()) return false;
  Vec3 at = hit.getLocation();
  double x = at.x, z = at.z;
  if (!hit.isInside()) { // just behind the side it met
   x -= hit.getDirection().getStepX() * EDGE;
   z -= hit.getDirection().getStepZ() * EDGE;
  }
  return down(level, new Vector3d(x, anchor.y() + WALL, z), WORLD_UP, WALL).isInside();
 }
 /** The ground in front of the wall that a leaning vehicle's wheel looks into, or null: none in
  * reach, or the wheel is inside the wall and can't tell where its front is. */
 private static BlockHitResult foot(BlockGetter level, BlockHitResult wall, Vector3dc anchor, Vector3dc up, double search) {
  if (wall.isInside()) return null;
  Vec3 at = wall.getLocation();
  Vector3d front = new Vector3d(at.x + wall.getDirection().getStepX() * EDGE, at.y, at.z + wall.getDirection().getStepZ() * EDGE);
  BlockHitResult ground = down(level, front, WORLD_UP, search);
  return ground.getType() == HitResult.Type.MISS || ground.isInside() || below(ground, anchor, up) > search ? null : ground;
 }
 private static final double EDGE = .01;
 private static final Vector3dc WORLD_UP = new Vector3d(0, 1, 0);

 private static BlockHitResult down(BlockGetter level, Vector3dc from, Vector3dc up, double length) {
  Vector3d to = new Vector3d(from).fma(-length, up);
  return level.clip(new ClipContext(new Vec3(from.x(), from.y(), from.z()), new Vec3(to.x, to.y, to.z),
    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (Entity) null));
 }
 /** How far below the anchor it is along the vehicle's own up, when it isn't straight below it. */
 private static double below(BlockHitResult hit, Vector3dc anchor, Vector3dc up) {
  Vec3 at = hit.getLocation();
  return (anchor.x() - at.x) * up.x() + (anchor.y() - at.y) * up.y() + (anchor.z() - at.z) * up.z();
 }
 private static double distance(BlockHitResult hit, Vector3dc from) {
  return hit.getLocation().distanceTo(new Vec3(from.x(), from.y(), from.z()));
 }
}
