package io.github.brooswitminecraft.div;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SteadySuspensionTest {
 private static final double DT = .05, GRAVITY = 11, TRAVEL = .3, RATIO = .7;

 /** A vehicle as DIV sees it: box centre and half extents from its own log, and its wheels (x, z). */
 private record Vehicle(String name, double mass, double centerX, double centerZ, double hx, double hy, double hz, double[][] wheels) {
  double[] x() { double[] out = new double[wheels.length]; for (int i = 0; i < out.length; i++) out[i] = wheels[i][0] - centerX; return out; }
  double[] z() { double[] out = new double[wheels.length]; for (int i = 0; i < out.length; i++) out[i] = wheels[i][1] - centerZ; return out; }
  Vector3d inertia() { return new Vector3d(mass / 3 * (hy * hy + hz * hz), mass / 3 * (hx * hx + hz * hz), mass / 3 * (hx * hx + hy * hy)); }
  double[] springs() {
   double[] out = WheelLoadDistribution.shares(x(), z()).clone();
   for (int i = 0; i < out.length; i++) out[i] *= mass * GRAVITY / (TRAVEL / 2);
   return out;
  }
  double[] dampers() {
   double[] shares = WheelLoadDistribution.shares(x(), z()), out = springs();
   for (int i = 0; i < out.length; i++) out[i] = 2 * Math.sqrt(out[i] * mass * shares[i]) * RATIO;
   return out;
  }
  SteadySuspension.Scale scale() { return SteadySuspension.scale(x(), z(), WheelLoadDistribution.shares(x(), z()), mass, GRAVITY, inertia(), DT); }
 }
 // Measured in game.
 private static final Vehicle TONGUE_TRAILER = new Vehicle("trailer whose box is only its tongue", 1000, 0, 3.75, .5, .25, 1.4375,
  new double[][]{{-1.5625, -.4375}, {-1.5625, .4375}, {1.5625, -.4375}, {1.5625, .4375}});
 private static final double HOOK = 5.0625;
 private static final Vehicle[] ORDINARY = {
  new Vehicle("Trin Springbok", 1360, 0, 1.5, 2.5625, 0.8906, 3.1875, new double[][]{{-1.1249, -0}, {1.1249, 3.0625}, {-1.125, 3.0625}, {1.125, -0}}),
  new Vehicle("OVS quad", 350, 0, 0.625, 0.425, 0.4411, 1.05, new double[][]{{0.35, -0.0625}, {-0.375, 1.25}, {0.375, 1.25}, {-0.375, -0.0625}}),
  new Vehicle("Trin Rodeo", 1340, 0, 1.3281, 2.375, 1.125, 2.4219, new double[][]{{-1.0625, 0}, {1.0625, 3.125}, {-1.0625, 3.125}, {1.0625, 0}}),
  new Vehicle("Belroft tanker trailer", 3500, 0, 0.4963, 1.475, 1.7137, 3.8713, new double[][]{{0.9175, 0.2188}, {-1.3175, 0.2187}, {-0.9175, 0.2188}, {-1.3175, -1.4531}, {-0.9175, -1.4531}, {1.3175, -1.4531}, {0.9175, -1.4531}, {1.3175, 0.2187}}),
  new Vehicle("OVS fire truck", 5735, 0, 2.5781, 1.45, 1.0813, 4.625, new double[][]{{-1.2423, -0.0242}, {0.8699, -0.0242}, {1.2423, -0.0242}, {-1.2, 5.4242}, {1.2, 5.4242}, {-0.8699, -0.0242}}),
  new Vehicle("Belroft Keeper", 1647, 0, 1.1525, 1.105, 0.8563, 2.2775, new double[][]{{0.9563, -0.1505}, {-0.9563, 2.7675}, {0.9563, 2.7675}, {-0.9563, -0.1505}}),
  new Vehicle("Belroft Citadel", 8210, 0, 2.2425, 1.5, 1.5437, 3.2325, new double[][]{{-1.1806, 0.0398}, {0.8006, 0.0398}, {1.1806, 0.0398}, {-1.18, 3.8646}, {1.18, 3.8646}, {-0.8006, 0.0398}}),
  new Vehicle("Belroft Nugget, three wheels", 1047, 0, 1.3844, 0.9078, 0.775, 2.1906, new double[][]{{-0.73, -0.0625}, {0, 2.9381}, {0.73, -0.0625}}),
  new Vehicle("UNU standard trailer", 10000, -0.0625, 3.1172, 1.5625, 1.7361, 7.1953, new double[][]{{-1.0313, -1.3125}, {1.2812, -1.3125}, {-1.2813, -1.3125}, {1.0312, -1.3125}, {0, 5.875}, {-1.0313, 0}, {1.2812, 0}, {-1.2812, -0}, {1.0313, -0}}),
  new Vehicle("UNU Diplomat", 2650, 0, 1.7656, 1.25, 0.6875, 3.0469, new double[][]{{1.0625, 4.5}, {-1.0625, 0}, {1.0625, -0}, {-1.0625, 4.5}}),
  new Vehicle("UNU Burro", 8150, 0.0938, 2.2969, 1.5938, 1.2656, 2.7656, new double[][]{{1.2812, 0}, {-1.0313, 0}, {-1.2812, -0}, {-1.4062, 3.3125}, {1.4062, 3.3125}, {1.0313, -0}}),
  new Vehicle("Trin Juggernaut", 2560, 0, 2.125, 2.4062, 1.1875, 3.9375, new double[][]{{-1.375, -1.5}, {0.9375, -1.5}, {-0.9375, -1.5}, {1.375, 0}, {-1.375, -0}, {0.9375, -0}, {-0.9375, 0}, {1.4, 5.0625}, {-1.4, 5.0625}, {1.375, -1.5}}),
  new Vehicle("Belroft Silver", 450, 0, 0.72, 0.425, 0.3705, 1.145, new double[][]{{0, 2.0978}, {0, -0.0028}})
 };

 @Test void everyVehicleThatDrivesWellKeepsItsSuspensionExactly() {
  for (var v : ORDINARY) assertSame(SteadySuspension.UNCHANGED, v.scale(), v.name);
 }
 @Test void aTrailerThatIsOnlyATongueGetsSofterWheels() {
  var scale = TONGUE_TRAILER.scale();
  assertTrue(scale.damper() < .1 && scale.damper() > .02, scale.toString());
  assertTrue(scale.spring() < .5 && scale.spring() > .1, scale.toString());
 }
 @Test void withoutItThatTrailerIsThrownUpAndWithItItStaysDown() {
  assertTrue(highestNoseAngle(TONGUE_TRAILER, SteadySuspension.UNCHANGED) > .7);
  assertTrue(highestNoseAngle(TONGUE_TRAILER, TONGUE_TRAILER.scale()) < .1);
 }
 @Test void theSoftenedWheelsStillCarryIt() {
  double[] end = drop(TONGUE_TRAILER, TONGUE_TRAILER.scale());
  // Level to within two degrees, and at rest.
  assertTrue(Math.abs(end[1]) < Math.toRadians(2), "angle " + end[1]);
  assertTrue(end[2] < 1e-3, "still moving " + end[2]);
 }
 @Test void responseIsTheLargestEigenvalue() {
  // One wheel under the centre only lifts; a pair apart lengthways also pitches.
  assertEquals(4, SteadySuspension.response(new double[]{0}, new double[]{0}, new double[]{8}, 2, new Vector3d(1, 1, 1)), 1e-9);
  assertEquals(18, SteadySuspension.response(new double[]{0, 0}, new double[]{-3, 3}, new double[]{1, 1}, 1, new Vector3d(1, 1, 1)), 1e-9);
  // A single wheel off to one corner: rate * (1/m + z*z/Ix + x*x/Iz).
  assertEquals(5 * (1 / 2.0 + 9 / 4.0 + 4 / 8.0), SteadySuspension.response(new double[]{2}, new double[]{3}, new double[]{5}, 2, new Vector3d(4, 1, 8)), 1e-9);
 }
 @Test void theDefaultsAreTheOnesInTheSettings() {
  assertEquals(Overrides.defaultTuning().suspensionTravel, SteadySuspension.TRAVEL);
  assertEquals(Overrides.defaultTuning().suspensionDampingRatio, SteadySuspension.RATIO);
 }
 @Test void aBodyWithoutUsableNumbersIsLeftAlone() {
  assertSame(SteadySuspension.UNCHANGED, SteadySuspension.scale(new double[]{1}, new double[]{1}, new double[]{1e9}, new double[]{1e9}, 0, new Vector3d(), DT));
  assertSame(SteadySuspension.UNCHANGED, SteadySuspension.scale(new double[0], new double[0], new double[0], new double[0], 5, new Vector3d(1, 1, 1), DT));
 }

 private static double highestNoseAngle(Vehicle v, SteadySuspension.Scale scale) { return drop(v, scale)[0]; }
 /** Sets the trailer down with its hook on a truck that doesn't move, 20 seconds, the way DIV steps
  * its wheels. Returns the largest angle, the last angle and the last two seconds' motion. */
 private static double[] drop(Vehicle v, SteadySuspension.Scale scale) {
  double[] z = v.z(), spring = v.springs(), damper = v.dampers();
  double pitch = v.inertia().x, hook = HOOK - v.centerZ, height = -.08, angle = 0, rise = 0, turn = 0, most = 0, low = 9, high = -9;
  for (int step = 0; step < 400; step++) {
   double force = -v.mass * GRAVITY, moment = 0;
   for (int i = 0; i < z.length; i++) {
    double compression = TRAVEL / 2 - (height + z[i] * angle);
    if (compression < -TRAVEL / 2) continue;
    double load = Math.min(v.mass * GRAVITY, TireForces.suspension(compression, rise + z[i] * turn, spring[i] * scale.spring(), damper[i] * scale.damper()));
    force += load; moment += load * z[i];
   }
   rise += force / v.mass * DT; turn += moment / pitch * DT;
   double pull = -(rise + hook * turn + .2 * (height + hook * angle) / DT) / (1 / v.mass + hook * hook / pitch);
   rise += pull / v.mass; turn += pull * hook / pitch;
   height += rise * DT; angle += turn * DT;
   most = Math.max(most, Math.abs(angle));
   if (step >= 360) { low = Math.min(low, angle); high = Math.max(high, angle); }
  }
  return new double[]{most, angle, high - low};
 }
}
