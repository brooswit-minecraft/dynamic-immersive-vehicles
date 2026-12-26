package io.github.brooswitminecraft.div;
import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
class AxleLevelTest {
 private static final double TRAVEL = .3, MASS = 350, GRAVITY = 11;
 private static final double[] X = {.4, -.4, .4, -.4}, QUAD = {.66, .66, -.65, -.65};
 private static double[] shares(double[] x, double[] z) { return WheelLoadDistribution.shares(x, z); }
 private static double stiffness(double[] x, double[] z, double high) {
  double[] ones = new double[z.length], height = new double[z.length];
  Arrays.fill(ones, 1); Arrays.fill(height, high);
  return AxleLevel.stiffness(x, z, shares(x, z), ones, height, TRAVEL);
 }
 private static double[] rate(double[] x, double[] z) { return Arrays.stream(shares(x, z)).map(share -> MASS * share * GRAVITY / (TRAVEL / 2)).toArray(); }
 private static double[] box(double front, double rear) { return new double[]{front, front, rear, rear}; }
 @Test void onlyAShortTallVehicleGetsAny() {
  assertEquals(1, stiffness(X, QUAD, .84), 0);
  // A small car, a pickup, a van and a bus.
  for (double[] is : new double[][]{{1.1, -1.1, .75}, {1.6, -1.6, 1}, {1.5, -1.5, 1.2}, {2.5, -3, 1.6}})
   assertEquals(0, stiffness(new double[]{.8, -.8, .8, -.8}, box(is[0], is[1]), is[2]), 0, Arrays.toString(is));
 }
 @Test void itGrowsGraduallyWithTheHeight() {
  double before = 0;
  for (double high = .3; high < 1.5; high += .01) {
   double now = stiffness(X, QUAD, high);
   assertTrue(now >= before && now - before < .06, high + ": " + before + " to " + now);
   before = now;
  }
  assertEquals(1, before, 0);
 }
 @Test void bikesAndOtherShapesKeepTheirSprings() {
  assertEquals(0, stiffness(new double[]{0, 0}, new double[]{.7, -.7}, .9), 0, "bike");
  assertEquals(0, stiffness(new double[]{.4, -.4}, new double[]{0, 0}, .9), 0, "one axle");
  assertEquals(0, stiffness(new double[]{.4, -.4, .4, -.4, .4, -.4}, new double[]{.6, .6, 0, 0, -.6, -.6}, .9), 0, "three axles");
  assertEquals(0, stiffness(X, box(1.2, .2), .9), 0, "nothing behind its middle");
  assertEquals(0, stiffness(X, QUAD, Double.NaN), 0);
  assertTrue(stiffness(new double[]{0, .4, -.4}, new double[]{.8, -.4, -.4}, .84) > 0, "trike");
 }
 @Test void loadMovesToTheAxleThatIsDownAndNoneIsLost() {
  double[] load = {300, 250, 1700, 1600};
  double[] next = AxleLevel.level(QUAD, new int[]{0, 1, 2, 3}, new double[]{.1, .1, .15, .15}, load, rate(X, QUAD), 1);
  assertEquals(Arrays.stream(load).sum(), Arrays.stream(next).sum(), 1e-9);
  assertTrue(next[0] < load[0] && next[1] < load[1] && next[2] > load[2] && next[3] > load[3]);
  assertEquals(load[0] / load[1], next[0] / next[1], 1e-9, "left and right share as they did");
  // As much turning again as the springs do themselves.
  double lean = .05 / 1.31, springs = 0, moved = next[2] + next[3] - load[2] - load[3];
  double[] rate = rate(X, QUAD);
  for (int i = 0; i < 4; i++) springs += rate[i] * QUAD[i] * QUAD[i] * lean;
  assertEquals(Math.min(springs / 1.31, 550), moved, 1e-6);
 }
 @Test void neverMoreThanTheOtherAxleCarries() {
  double[] next = AxleLevel.level(QUAD, new int[]{0, 1, 2, 3}, new double[]{0, 0, .3, .3}, new double[]{30, 0, 1900, 1900}, rate(X, QUAD), 1);
  assertArrayEquals(new double[]{0, 0, 1915, 1915}, next, 1e-9);
  next = AxleLevel.level(QUAD, new int[]{0, 1, 2}, new double[]{.3, .3, 0}, new double[]{0, 0, 40}, rate(X, QUAD), 1);
  assertArrayEquals(new double[]{20, 20, 0}, next, 1e-9);
 }
 @Test void levelLoadsAndWheeliesStayExactlyAsTheyAre() {
  double[] load = {900, 800, 1000, 1100}, rate = rate(X, QUAD);
  assertArrayEquals(load, AxleLevel.level(QUAD, new int[]{0, 1, 2, 3}, new double[]{.2, .1, .15, .15}, load, rate, 1), 1e-9, "a side slope");
  double[] rear = {1900, 1900};
  assertSame(rear, AxleLevel.level(QUAD, new int[]{2, 3}, new double[]{.3, .3}, rear, rate, 1), "a wheelie");
  assertSame(rear, AxleLevel.level(QUAD, new int[]{0, 1}, new double[]{.3, .3}, rear, rate, 1), "on its nose");
  assertSame(load, AxleLevel.level(QUAD, new int[]{0, 1, 2, 3}, new double[]{0, 0, .3, .3}, load, rate, 0), "a car");
  assertEquals(0, AxleLevel.level(QUAD, new int[0], new double[0], new double[0], rate, 1).length, "in the air");
 }
}
