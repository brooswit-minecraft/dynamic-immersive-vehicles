package io.github.brooswitminecraft.div;
import minecrafttransportsimulator.baseclasses.RotationMatrix;
import org.joml.Quaterniond;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import java.util.Arrays;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
class VehicleTurnTest {
 /** What a rounded turn looks like: its length is off by a last digit or a few more. */
 private static final double[] SIZES = {1, 1 + 1e-15, 1 + 1e-12, 1 + 1e-8, 1 + 1e-7, 1 - 1e-7};
 private static final double[] NOSE_UP = {-90, -90 + 1e-9, -90 + 1e-7, -90 + 1e-5, -89.9, -60, 0, 60, 89.9, 90 - 1e-5, 90 - 1e-7, 90 - 1e-9, 90};
 private interface Look { void at(Quaterniond turn, String what); }
 private static void everyTurn(Look look) { for (double pitch : NOSE_UP) everyTurn(pitch, look); }
 private static void everyTurn(double pitch, Look look) {
  for (int yaw = -180; yaw < 180; yaw += 15) for (int roll = -180; roll < 180; roll += 15) for (double size : SIZES) {
   var turn = new Quaterniond().rotateY(Math.toRadians(yaw)).rotateX(Math.toRadians(pitch)).rotateZ(Math.toRadians(roll));
   turn.set(turn.x * size, turn.y * size, turn.z * size, turn.w * size);
   look.at(turn, "yaw " + yaw + " pitch " + pitch + " roll " + roll + " size " + size);
  }
 }
 @Test void aVehicleThatPointsStraightUpKeepsAnglesThatAreNumbers() {
  everyTurn((turn, what) -> {
   var written = new RotationMatrix();
   VehicleTurn.write(turn, written);
   assertTrue(Double.isFinite(written.angles.x) && Double.isFinite(written.angles.y) && Double.isFinite(written.angles.z), what + " gives " + written.angles);
  });
 }
 /** One test for each pitch, so that a failure says at which. */
 @TestFactory Stream<DynamicTest> theAnglesTurnBackIntoTheSameTurn() {
  return Arrays.stream(NOSE_UP).mapToObj(pitch -> DynamicTest.dynamicTest("nose at " + pitch, () -> everyTurn(pitch, (turn, what) -> {
   var written = new RotationMatrix();
   VehicleTurn.write(turn, written);
   var again = new RotationMatrix(); again.angles.set(written.angles); again.updateToAngles();
   assertEquals(written.m12, again.m12, 1e-5, what);
   assertEquals(written.m11, again.m11, 1e-3, what);
   assertEquals(written.m22, again.m22, 1e-3, what);
   assertEquals(written.m00, again.m00, 1e-3, what);
   assertEquals(written.m20, again.m20, 1e-3, what);
  })));
 }
 @Test void theMatrixIsTheTurnItself() {
  everyTurn((turn, what) -> {
   var m = VehicleTurn.matrix(turn); var plain = new org.joml.Matrix3d().set(new Quaterniond(turn).normalize());
   assertTrue(m.equals(plain, 1e-9), what);
   for (int c = 0; c < 3; c++) for (int r = 0; r < 3; r++) assertTrue(Math.abs(m.get(c, r)) <= 1, what);
  });
 }
}
