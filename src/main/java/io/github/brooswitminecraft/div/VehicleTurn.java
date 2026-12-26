package io.github.brooswitminecraft.div;
import minecrafttransportsimulator.baseclasses.RotationMatrix;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
/**
 * Writes how a body is turned into the vehicle.
 *
 * <p>Immersive Vehicles reads the angles back out of its matrix with an arc sine of {@code m12}. For a
 * vehicle that points straight up or down that entry is 1, and it only takes the last digit of a
 * rounded product to make it a hair more. The arc sine of that is not a number. The client adds each
 * tick's turn to the last one, so one such tick leaves the vehicle without a turn for good, and
 * Minecraft throws its rotation away. A quad that rears up on a steep ramp until it stands on the
 * flat back of its hull points straight up. The heading and the lean read there are no good either,
 * so that a vehicle would snap round for a moment: all of the turn then goes into the heading.
 */
final class VehicleTurn {
 /** How far from straight up or down, as a part of 1, a nose still counts as pointing there. */
 private static final double STRAIGHT_UP = 1e-6;
 private VehicleTurn() {}
 /** The matrix of this turn, with every entry something a rotation can hold: from -1 to 1. */
 static Matrix3d matrix(Quaterniondc turn) {
  var m = new Matrix3d().set(new Quaterniond(turn).normalize());
  return m.set(within(m.m00()), within(m.m01()), within(m.m02()), within(m.m10()), within(m.m11()), within(m.m12()), within(m.m20()), within(m.m21()), within(m.m22()));
 }
 private static double within(double entry) { return Math.max(-1, Math.min(1, entry)); }
 static void write(Quaterniondc turn, RotationMatrix to) {
  var m = matrix(turn);
  to.m00 = m.m00(); to.m01 = m.m10(); to.m02 = m.m20();
  to.m10 = m.m01(); to.m11 = m.m11(); to.m12 = m.m21();
  to.m20 = m.m02(); to.m21 = m.m12(); to.m22 = m.m22();
  to.convertToAngles();
  if (Math.hypot(m.m20(), m.m22()) < STRAIGHT_UP) {
   // Here heading and lean are one and the same turn, and the entries they are read from are only rounding.
   to.angles.y = Math.toDegrees(Math.atan2(-m.m02(), m.m00()));
   to.angles.z = 0;
  }
 }
}
