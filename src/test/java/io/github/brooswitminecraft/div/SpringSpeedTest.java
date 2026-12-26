package io.github.brooswitminecraft.div;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpringSpeedTest {
 private static final Vector3d AHEAD = new Vector3d(0, 0, 1);
 private static Vector3d up(double rollDegrees) { return new Quaterniond().rotateZ(Math.toRadians(rollDegrees)).transform(new Vector3d(0, 1, 0)); }
 private static double at(Vector3d speed, Vector3d up, double across) { return SpringSpeed.of(speed, speed, up, AHEAD, across); }

 @Test void aLeaningCarThatSlidesSidewaysKeepsItsSprings() {
  // The Mercury in the drive: 13.5 m/s to the side, 4.5 degrees over towards that side.
  var up = up(-4.5); var slide = new Vector3d(13.5, 0, 0);
  assertTrue(slide.dot(up) > 1, "what the damper used to see");
  assertEquals(0, at(slide, up, 0), 1e-9);
  assertEquals(0, at(new Vector3d(slide).negate(), up, 0), 1e-9, "to the other side");
 }
 @Test void theCarStaysUpOnItsSpringsWhileItSlides() {
  // One spring that carries a share of the car, damped as in the game, over two seconds of sliding.
  double give = .15, gravity = 11, spring = gravity / give, damper = 2 * .7 * Math.sqrt(spring), dt = .025;
  var up = up(-4.5);
  double[] sunk = new double[2];
  for (int now = 0; now < 2; now++) {
   double compression = give, rise = 0;
   for (int i = 0; i < 80; i++) {
    var speed = new Vector3d(13.5, rise, 0);
    double seen = now == 1 ? at(speed, up, 0) : speed.dot(up);
    rise += (TireForces.suspension(compression, seen, spring, damper) * up.y - gravity) * dt;
    compression -= rise * dt;
   }
   sunk[now] = compression - give;
  }
  assertTrue(sunk[0] > .1, "it used to sink by more than a tenth of a block: " + sunk[0]);
  assertEquals(0, sunk[1], .005);
 }
 @Test void drivingStraightIsAsBefore() {
  for (double pitch : new double[]{-20, -3, 0, 3, 27}) {
   var turn = new Quaterniond().rotateX(Math.toRadians(pitch));
   Vector3d up = turn.transform(new Vector3d(0, 1, 0)), forward = turn.transform(new Vector3d(AHEAD)), speed = new Vector3d(0, -1.5, 17);
   assertEquals(speed.dot(up), SpringSpeed.of(speed, speed, up, forward, 0), 1e-12);
  }
 }
 @Test void aBodyThatGoesUpOrDownIsDampedAsBefore() {
  for (double roll : new double[]{-30, -4, 0, 4, 30}) {
   var speed = new Vector3d(0, -2, 0);
   assertEquals(speed.dot(up(roll)), at(speed, up(roll), 0), 1e-12);
  }
 }
 @Test void aRollingBodyStillWorksItsSprings() {
  // Level, rolling: one side's anchor goes down and the other one's up.
  var speed = new Vector3d(.4, -.8, 0);
  assertEquals(-.8, SpringSpeed.of(speed, new Vector3d(-.2, -.8, 0), up(0), AHEAD, 0), 1e-12);
 }
 @Test void aRoadThatFallsToTheSideCountsAsTheRoad() {
  // Square to a road that rises by .3 to the side: sliding down it changes nothing, falling flat does.
  double across = .3, tilt = Math.toDegrees(Math.atan(across));
  var side = new Vector3d(1, across, 0).normalize();
  assertEquals(0, at(new Vector3d(side).mul(-6), up(tilt), across), 1e-9);
  assertEquals(0, at(new Vector3d(side).mul(-6), up(tilt - 5), across), 1e-9, "leaning on it");
  assertTrue(at(new Vector3d(6, 0, 0), up(tilt), across) < -1, "into the slope the springs do close");
 }
 @Test void oneThatLiesOnItsSideFeelsWhatItSlidesInto() {
  var slide = new Vector3d(5, 0, 0);
  assertEquals(slide.dot(up(-90)), at(slide, up(-90), 0), 1e-9);
  assertEquals(slide.dot(up(-61)), at(slide, up(-61), 0), 1e-9);
  assertEquals(0, at(slide, up(-44), 0), 1e-9, "a bike in a hard turn is not lying down");
 }
 @Test void itTurnsWithTheVehicle() {
  var turn = new Quaterniond().rotateY(1.1).rotateZ(Math.toRadians(-4));
  Vector3d up = turn.transform(new Vector3d(0, 1, 0)), forward = turn.transform(new Vector3d(AHEAD)), slide = turn.transform(new Vector3d(1, 0, 0));
  slide.y = 0; slide.mul(9);
  assertEquals(0, SpringSpeed.of(slide, slide, up, forward, 0), 1e-9);
 }
 @Test void withoutARoadOrAHeadingNothingChanges() {
  var speed = new Vector3d(5, 1, 2);
  assertEquals(speed.dot(up(-5)), at(speed, up(-5), Double.NaN), 1e-12);
  assertEquals(speed.dot(up(-5)), SpringSpeed.of(speed, speed, up(-5), new Vector3d(0, 1, 0), 0), 1e-12);
 }
}
