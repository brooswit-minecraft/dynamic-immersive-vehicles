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
  BlockHitResult under = down(level, anchor, up, search);
  double below = under.getType() == HitResult.Type.MISS ? Double.NaN : distance(under, anchor);
  var rim = new BlockHitResult[WheelRim.REACH.length];
  var stand = WheelRim.stand(radius, below, hanging, (i, farthest) -> {
   Vector3d from = WheelRim.from(anchor, rolls, radius, i);
   rim[i] = down(level, from, up, Math.min(search, farthest));
   return WheelRim.reading(rim[i].getType() != HitResult.Type.MISS, rim[i].isInside(), rim[i].getDirection() == Direction.UP, distance(rim[i], from));
  });
  return stand == null ? null : new Contact(stand, stand.on(under, rim));
 }

 private static BlockHitResult down(BlockGetter level, Vector3dc from, Vector3dc up, double length) {
  Vector3d to = new Vector3d(from).fma(-length, up);
  return level.clip(new ClipContext(new Vec3(from.x(), from.y(), from.z()), new Vec3(to.x, to.y, to.z),
    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (Entity) null));
 }
 private static double distance(BlockHitResult hit, Vector3dc from) {
  return hit.getLocation().distanceTo(new Vec3(from.x(), from.y(), from.z()));
 }
}
