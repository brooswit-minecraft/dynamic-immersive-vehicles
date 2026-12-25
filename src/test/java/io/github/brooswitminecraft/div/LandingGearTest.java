package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LandingGearTest {
 private static final double EPS = 1e-9;
 /** A taildragger's own numbers: main wheels ahead of the middle, a skid far back and higher up. */
 private static final double[] TAIL_Z = {0.78, 0.78, -6.06}, TAIL_Y = {-2.82, -2.82, -1.55};

 @Test void taildraggerHullClearsTheGroundLineAtBothEnds() {
  double under = LandingGear.underside(TAIL_Z, TAIL_Y, -6.69, 2.69, -2.69, 0.56, 0.2);
  double slope = (-2.82 + 1.55) / (0.78 + 6.06);
  for (double end : new double[] {-6.69, 2.69})
   assertTrue(under >= -2.82 + slope * (end - 0.78) + 0.2 - EPS, "end " + end);
 }

 @Test void levelGearRaisesTheHullOnlyAsFarAsNeeded() {
  double[] z = {3, -1, -1}, y = {-1.5, -1.5, -1.5};
  assertEquals(-1.3, LandingGear.underside(z, y, -5, 4, -1.6, 1, 0.2), EPS);
  assertEquals(-0.9, LandingGear.underside(z, y, -5, 4, -0.9, 1, 0.2), EPS, "a hull that already clears keeps its shape");
 }

 @Test void noGearLeavesTheHullAlone() {
  assertEquals(-2, LandingGear.underside(new double[0], new double[0], -5, 4, -2, 1, 0.2), EPS);
 }

 @Test void skidsAtOnePlaceAlongTheHullCountAsLevel() {
  assertEquals(-0.8, LandingGear.underside(new double[] {0.1, 0}, new double[] {-1, -0.9}, -5, 4, -2, 1, 0.2), EPS);
 }

 @Test void theHullNeverLosesMoreThanItsShare() {
  double under = LandingGear.underside(new double[] {1, -1}, new double[] {5, 5}, -5, 4, -2, 2, 0.2);
  assertEquals(2 - LandingGear.MIN_HULL_SHARE * 4, under, EPS);
  assertEquals(-2, LandingGear.underside(new double[] {Double.NaN, 1}, new double[] {0, 0}, -5, 4, -2, 2, 0.2), 4.0);
 }

 @Test void noseWheelTurnsWithTheRudderAndTailWheelAgainstIt() {
  assertArrayEquals(new double[] {1, 1, 1}, LandingGear.steerSigns(new double[] {3, -1, -1}, new boolean[] {true, false, false}), EPS);
  assertArrayEquals(new double[] {1, 1, -1}, LandingGear.steerSigns(new double[] {1, 1, -6}, new boolean[] {false, false, true}), EPS);
  assertEquals(0, LandingGear.steerSigns(new double[0], new boolean[0]).length);
 }
}
