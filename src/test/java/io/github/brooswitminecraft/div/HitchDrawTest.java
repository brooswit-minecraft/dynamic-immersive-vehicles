package io.github.brooswitminecraft.div;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HitchDrawTest {
 private static final Vector3d HITCH = new Vector3d(0, .3, -3), HOOK = new Vector3d(0, .1, 4);
 private static final Quaterniond NONE = new Quaterniond();
 private static HitchDraw draw(Vector3d towedAt, Quaterniond towedTurn, boolean holdsTurn) {
  return HitchDraw.between(HITCH, NONE, new Vector3d(100, 70, 50), new Quaterniond().rotateY(.4), HOOK, NONE, towedAt, towedTurn, holdsTurn);
 }
 /** Where a trailer turned like that stands when its hook is at the hitch, moved by {@code off}. */
 private static Vector3d standing(Quaterniond turn, Vector3d off) {
  return new Quaterniond().rotateY(.4).transform(new Vector3d(HITCH)).add(100, 70, 50).sub(turn.transform(new Vector3d(HOOK))).add(off);
 }
 @Test void aHookThatIsAtTheHitchIsHeldRightAway() {
  Quaterniond turn = new Quaterniond().rotateXYZ(.1, .5, -.05);
  assertNull(draw(standing(turn, new Vector3d()), turn, false));
  assertNull(draw(standing(turn, new Vector3d(.03, 0, .03)), turn, false));
 }
 @Test void theJointStartsWithoutAnyGap() {
  Quaterniond turn = new Quaterniond().rotateXYZ(.1, .5, -.05);
  Vector3d at = standing(turn, new Vector3d(.4, -.5, -2.1));
  HitchDraw draw = draw(at, turn, false);
  Vector3d held = turn.transform(draw.point()).add(at);
  Vector3d hitch = new Quaterniond().rotateY(.4).transform(new Vector3d(HITCH)).add(100, 70, 50);
  assertEquals(0, held.distance(hitch), 1e-9);
 }
 @Test void theGapClosesAtAWalkingPaceSoftlyAndCompletely() {
  Quaterniond turn = new Quaterniond().rotateY(.4);
  HitchDraw draw = draw(standing(turn, new Vector3d(0, 0, -2.25)), turn, false);
  Vector3d before = draw.point();
  double pace = 0; int ticks = 0;
  while (!draw.there()) {
   draw.advance(.05);
   Vector3d now = draw.point();
   double next = now.distance(before)/.05;
   assertTrue(next <= HitchDraw.PACE+.21, "pace "+next);
   assertTrue(Math.abs(next-pace) <= .25, "from "+pace+" to "+next);
   assertTrue(now.distance(HOOK) < before.distance(HOOK));
   before = now; pace = next;
   assertTrue(++ticks < 100);
  }
  assertEquals(0, draw.point().distance(HOOK), 0);
  assertTrue(ticks > 45, "ticks "+ticks);
 }
 @Test void aTurnTheHitchHoldsClosesInTheSameTime() {
  Quaterniond turn = new Quaterniond().rotateY(1.2);
  HitchDraw draw = draw(standing(turn, new Vector3d()), turn, true);
  // Q_towing * hitch turn == Q_towed * held turn: nothing to correct at the start.
  assertEquals(1, Math.abs(new Quaterniond(turn).mul(draw.turn()).dot(new Quaterniond().rotateY(.4))), 1e-9);
  int ticks = 0;
  while (!draw.advance(.05)) assertTrue(++ticks < 100);
  assertTrue(ticks > 30, "ticks "+ticks);
  assertEquals(NONE, draw.turn());
 }
 @Test void aTurnTheHitchLeavesFreeIsLeftAlone() {
  Quaterniond turn = new Quaterniond().rotateY(1.2);
  assertNull(draw(standing(turn, new Vector3d()), turn, false));
  assertEquals(NONE, draw(standing(turn, new Vector3d(1, 0, 0)), turn, false).turn());
 }
 @Test void aPoseThatCannotBeUsedLeavesTheJointAsItWas() {
  assertNull(draw(new Vector3d(Double.NaN, 0, 0), NONE, false));
 }
}
