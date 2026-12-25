package io.github.brooswitminecraft.div;
import org.joml.Intersectiond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Whether two turned boxes touch. Pure geometry, for two vehicles that were just uncoupled. */
final class SolidOverlap {
 private SolidOverlap() {}
 /** Contacts only come back with at least this much room between the two, in blocks. */
 static final double ROOM = .05;
 static boolean touching(Vector3dc center, Quaterniondc turn, Vector3dc half, Vector3dc otherCenter, Quaterniondc otherTurn, Vector3dc otherHalf) {
  return Intersectiond.testObOb(
    new Vector3d(center), turn.transform(new Vector3d(1, 0, 0)), turn.transform(new Vector3d(0, 1, 0)), turn.transform(new Vector3d(0, 0, 1)), new Vector3d(half).add(ROOM, ROOM, ROOM),
    new Vector3d(otherCenter), otherTurn.transform(new Vector3d(1, 0, 0)), otherTurn.transform(new Vector3d(0, 1, 0)), otherTurn.transform(new Vector3d(0, 0, 1)), new Vector3d(otherHalf));
 }
}
