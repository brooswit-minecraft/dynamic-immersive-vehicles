package io.github.brooswitminecraft.div;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The tire's rays against Minecraft's own blocks. The ground's top is y = 0 and the wheel rolls along z. */
class TireRaysTest {
 private static final double R = .4, SEARCH = 1.4;
 private static final Vector3d UP = new Vector3d(0, 1, 0), NORTH_TO_SOUTH = new Vector3d(0, 0, 1);

 private static final class Course implements BlockGetter {
  final Map<BlockPos, BlockState> blocks = new HashMap<>();
  Course ground(int fromZ, int toZ, Block block) {
   for (int x = -3; x <= 3; x++) for (int z = fromZ; z <= toZ; z++) blocks.put(new BlockPos(x, -1, z), block.defaultBlockState());
   return this;
  }
  Course row(int z, int height, Block block) {
   for (int x = -3; x <= 3; x++) for (int y = 0; y < height; y++) blocks.put(new BlockPos(x, y, z), block.defaultBlockState());
   return this;
  }
  @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
  @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
  @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
  @Override public int getHeight() { return 64; }
  @Override public int getMinBuildHeight() { return -32; }
 }
 private static TireRays.Contact at(Course course, double z, double height, Vector3d rolls, double hanging) {
  return TireRays.find(course, new Vector3d(.5, height, z), UP, rolls, R, hanging, SEARCH);
 }
 private static TireRays.Contact at(Course course, double z) { return at(course, z, .55, NORTH_TO_SOUTH, .9); }

 @Test void levelGroundIsWhereTheAxleFindsIt() {
  var course = new Course().ground(-5, 5, Blocks.STONE);
  for (double z = -1; z <= 1; z += .07) {
   var contact = at(course, z);
   assertEquals(-1, contact.stand().at());
   assertEquals(.55, contact.stand().distance(), 1e-9);
   assertEquals(new BlockPos(0, -1, (int) Math.floor(z)), contact.hit().getBlockPos());
  }
 }
 /** A loaded wheel stands .15 in front of a wall of any height. Its anchor is lower than the wall. */
 @Test void aWallIsNeverClimbedFromInside() {
  for (int height = 1; height <= 3; height++) {
   var course = new Course().ground(-5, 5, Blocks.STONE).row(1, height, Blocks.STONE);
   for (double gap = .01; gap < R; gap += .03) for (int way : new int[]{1, -1}) {
    var contact = at(course, 1 - gap, .55, new Vector3d(0, 0, way), .9);
    assertEquals(-1, contact.stand().at(), "a wall " + height + " high, " + gap + " away");
    assertEquals(.55, contact.stand().distance(), 1e-9);
   }
  }
 }
 @Test void aSlabIsClimbedAndItsMaterialCounts() {
  var course = new Course().ground(-5, 5, Blocks.ICE).row(1, 1, Blocks.STONE_SLAB);
  var contact = at(course, .8, .75, NORTH_TO_SOUTH, .9);
  assertTrue(contact.stand().at() >= 0);
  assertTrue(contact.stand().distance() < .75 - .2, "it stands well above the ice");
  assertEquals(new BlockPos(0, 0, 1), contact.hit().getBlockPos());
  var anchor = new Vector3d(.5, .75, .8);
  var acts = contact.acts(anchor, UP);
  assertEquals(anchor.z, acts.z, 1e-12, "the force still acts under the axle");
  assertEquals(anchor.y - contact.stand().distance(), acts.y, 1e-12);
 }
 @Test void iceNextToLevelStoneChangesUnderTheAxle() {
  var course = new Course().ground(-5, 0, Blocks.ICE).ground(1, 5, Blocks.STONE);
  assertEquals(0, at(course, .95).hit().getBlockPos().getZ(), "still on the ice, its rim over the stone");
  assertEquals(1, at(course, 1.05).hit().getBlockPos().getZ());
 }
 @Test void overAnEdgeTheForceStaysUnderTheAxle() {
  var course = new Course().ground(-5, 0, Blocks.STONE);
  var contact = at(course, 1.1);
  assertTrue(contact.stand().at() >= 0);
  assertEquals(0, contact.hit().getBlockPos().getZ());
  assertEquals(1.1, contact.acts(new Vector3d(.5, .55, 1.1), UP).z, 1e-12);
  assertNull(at(course, 3));
 }
 /** Straight ahead there is only ground; the slab is off to the side that the wheel is turned to. */
 @Test void aSteeredWheelClimbsWhatItRollsToward() {
  var course = new Course().ground(-5, 5, Blocks.STONE);
  for (int z = -3; z <= 3; z++) course.blocks.put(new BlockPos(1, 0, z), Blocks.STONE_SLAB.defaultBlockState());
  var anchor = new Vector3d(.8, .75, .5);
  assertEquals(-1, TireRays.find(course, anchor, UP, NORTH_TO_SOUTH, R, .9, SEARCH).stand().at());
  double turned = Math.toRadians(40);
  var forward = new Vector3d(Math.sin(turned), 0, Math.cos(turned));
  assertTrue(TireRays.find(course, anchor, UP, forward, R, .9, SEARCH).stand().at() > 2, "ahead");
  int behind = TireRays.find(course, anchor, UP, forward.negate(new Vector3d()), R, .9, SEARCH).stand().at();
  assertTrue(behind >= 0 && behind < 3, "in reverse it is behind");
 }
}
