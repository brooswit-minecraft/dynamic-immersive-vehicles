package io.github.brooswitminecraft.div;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class StandstillTest {
 private static final double DT = .05;
 private static final Vector3d UP = new Vector3d(0, 1, 0), GROUND = new Vector3d(0, -1, 0);
 private static final Quaterniond LEVEL = new Quaterniond();
 private final Standstill standstill = new Standstill();
 private Vector3d at(double x, double y, double z) { return standstill.drift(new Vector3d(x, y, z), LEVEL, GROUND, UP, true, DT).velocity(); }

 @Test void itPullsBackToWhereItStopped() {
  assertEquals(new Vector3d(), at(5, 60, 7));
  Vector3d away = at(5, 60, 7.005);
  assertEquals(.005 * Standstill.RETURN / DT, away.z, 1e-9, "as if it still moved away");
  assertEquals(0, at(5, 60, 7).length(), 1e-9);
  assertTrue(at(4.996, 60, 7).x < 0, "sideways too");
 }
 @Test void drivingAndRollingToAStopIsNotStanding() {
  double z = 0;
  for (double step : new double[]{1, .5, .1, .02}) assertEquals(new Vector3d(), at(0, 60, z += step));
  assertEquals(.005 * Standstill.RETURN / DT, at(0, 60, z + .005).z, 1e-9, "from the first slow tick on");
 }
 @Test void withoutBrakesOrGroundItHoldsNothing() {
  at(0, 60, 0);
  assertEquals(new Vector3d(), standstill.drift(new Vector3d(0, 60, .005), LEVEL, GROUND, UP, false, DT).velocity());
  assertEquals(new Vector3d(), at(0, 60, .009), "a new spot when the brakes come back on");
  assertEquals(new Vector3d(), standstill.drift(new Vector3d(0, 60, .01), LEVEL, null, UP, true, DT).velocity());
  assertEquals(new Vector3d(), at(0, 60, .015));
  assertEquals(new Vector3d(), standstill.drift(new Vector3d(0, Double.NaN, 0), LEVEL, GROUND, UP, true, DT).velocity());
 }
 @Test void somethingThatPushesItAwayTakesTheSpotAlong() {
  at(0, 60, 0);
  Vector3d away = null;
  for (int i = 1; i <= 100; i++) away = at(0, 60, i * .008);
  assertEquals(Standstill.MOST * Standstill.RETURN / DT, away.z, 1e-9);
  assertTrue(Standstill.MOST * Standstill.RETURN < Standstill.SLOW, "its way back is slow enough to go on standing");
  assertEquals(0, at(0, 60, .8 - Standstill.MOST).z, .01, "only the last bit of it is made good");
 }
 @Test void aBodyThatRocksOnItsSpringsStands() {
  at(0, 60, 0);
  for (double nose : new double[]{.004, .008, .004, 0}) {
   Quaterniond q = new Quaterniond().rotateX(nose);
   // It turns about the point on the ground.
   Vector3d middle = new Vector3d(0, 59, 0).sub(q.transform(new Vector3d(GROUND)));
   assertEquals(0, standstill.drift(middle, q, q.transform(new Vector3d(GROUND)), UP, true, DT).velocity().length(), 1e-9);
  }
 }
 @Test void sinkingIntoItsSpringsIsNotRollingAway() {
  Vector3d up = new Vector3d(0, 1, -.25).normalize();
  standstill.drift(new Vector3d(0, 60, 0), LEVEL, GROUND, up, true, DT);
  assertEquals(0, standstill.drift(new Vector3d(0, 60, 0).fma(-.008, up), LEVEL, GROUND, up, true, DT).velocity().length(), 1e-9);
 }

 private Standstill.Drift facing(double yaw) {
  Quaterniond q = new Quaterniond().rotateY(yaw);
  // It turns about the point on the ground, two blocks behind its middle.
  Vector3d back = new Vector3d(0, -1, -2), arm = q.transform(new Vector3d(back));
  return standstill.drift(new Vector3d(0, 60, 0).add(back).sub(arm), q, arm, UP, true, DT);
 }
 @Test void itTurnsBackToWhereItFaced() {
  facing(0);
  var away = facing(.006);
  assertEquals(.006 * Standstill.RETURN / DT, away.angular().y, 1e-9);
  assertEquals(0, new Vector3d(away.angular()).cross(new Quaterniond().rotateY(.006).transform(new Vector3d(0, -1, -2))).add(away.velocity()).length(), 1e-9,
    "the wheels on the spot stay there");
  assertTrue(facing(-.002).angular().y < 0);
 }
 @Test void turningIsNotStandingAndAPushThatTurnsItTakesTheHeadingAlong() {
  facing(0);
  assertEquals(0, facing(.02).angular().length(), "faster than standing: a new heading");
  assertEquals(.005 * Standstill.RETURN / DT, facing(.025).angular().y, 1e-9);
  Standstill.Drift away = null;
  for (int i = 1; i <= 100; i++) away = facing(.02 + i * .008);
  assertEquals(Standstill.MOST * Standstill.RETURN / DT, away.angular().y, 1e-9);
 }
}
