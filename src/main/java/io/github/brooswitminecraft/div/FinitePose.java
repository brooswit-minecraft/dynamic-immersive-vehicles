package io.github.brooswitminecraft.div;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
/** Keeps numbers that aren't numbers (NaN or infinite) out of a vehicle's place, turn and speed. */
final class FinitePose {
 private FinitePose() {}
 static boolean ok(Vector3dc position, Quaterniondc turn, Vector3dc velocity, Vector3dc turning) {
  return position.isFinite() && ok(turn) && velocity.isFinite() && turning.isFinite();
 }
 /** A turn also has to have a direction: all zeroes turn everything into one point. */
 static boolean ok(Quaterniondc turn) {
  double length = turn.lengthSquared();
  return Double.isFinite(length) && length > .5 && length < 2;
 }
 /** The turn itself, or standing level when it can't be used. */
 static Quaterniond orLevel(Quaterniond turn) { return ok(turn) ? turn : new Quaterniond(); }
 /** The speed itself, or none when it can't be used. */
 static Vector3d orZero(Vector3d speed) { return speed.isFinite() ? speed : new Vector3d(); }
}
