package io.github.brooswitminecraft.div;
import org.joml.Vector3d;
/**
 * How fast a wheel's spring gets longer or shorter, for the damper.
 *
 * <p>A spring stands along the body's own up. The damper used to take all motion along that line as
 * the spring's own. That holds while the body stands square to the road. A car that slides sideways
 * leans the way it slides, and a part of the slide then points along the leaning spring. The damper
 * took it for a spring that opens, and took load off all wheels at once: at 13 m/s and 4 degrees of
 * lean about as much as the car weighs. The car sank until the lower edge of its body met the road,
 * and that edge threw it over.
 *
 * <p>Sliding along the road changes no spring. So the sideways slide of the point where the wheel
 * touches, along the road, is left out. Motion along the way the vehicle points stays as it was: on
 * a stepped ramp the body follows the ramp better than any slope measured from a few contacts does.
 */
final class SpringSpeed {
 private SpringSpeed() {}
 /** From this lean on (45 degrees) the slide counts again, and at 60 degrees all of it does. A vehicle
  * that lies on its side points its springs along the road, and then a slide does move them. */
 static final double FULL = .707, NONE = .5;

 /**
  * @param anchor how the spring's upper end moves, in blocks a second
  * @param touch how the body moves where the wheel touches the road
  * @param up the body's own up, along which the spring stands
  * @param forward the way the vehicle points
  * @param across how much the road rises per block to the vehicle's side, along (forward.z, -forward.x)
  * @return the speed at which the spring gets longer
  */
 static double of(Vector3d anchor, Vector3d touch, Vector3d up, Vector3d forward, double across) {
  double along = anchor.dot(up), heading = Math.hypot(forward.x, forward.z);
  if (!(heading > 1e-3) || !Double.isFinite(across)) return along;
  var side = new Vector3d(forward.z / heading, across, -forward.x / heading).normalize();
  double leans = side.dot(up), upright = Math.sqrt(Math.max(0, 1 - leans * leans));
  double share = Math.max(0, Math.min(1, (upright - NONE) / (FULL - NONE)));
  return along - share * touch.dot(side) * leans;
 }
}
