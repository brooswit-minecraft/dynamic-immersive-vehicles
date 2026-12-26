package io.github.brooswitminecraft.div;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.entities.instances.APart;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
/**
 * Where an installed part is on its vehicle, in the vehicle's own frame: what a wheel's ray, load
 * share, lean and tapered ends all have to start from.
 *
 * <p>For a part installed right on the vehicle that is {@code APart.localOffset}. For a part on
 * another part (a wheel on an axle or chassis part) that field is wrong as soon as the part it is
 * on is turned: IV works it out with {@code localOffset.reOrigin(partOn.localOrientation)}, which
 * turns the offset the opposite way, and takes only the nearest part's rotation. Its world
 * {@code position} and {@code orientation} go down the whole chain and are right, and they are what
 * IV draws and collides the part with, so this uses those.
 */
final class PartPlace {
 private PartPlace() {}
 static Vector3d onVehicle(APart part) {
  APart top = top(part);
  var offset = new Vector3d(top.localOffset.x, top.localOffset.y, top.localOffset.z);
  if (top == part) return offset;
  var vehicle = vehicleTurn(top);
  return nested(offset, vehicle, new Vector3d(top.position.x, top.position.y, top.position.z),
    new Vector3d(part.position.x, part.position.y, part.position.z));
 }
 /** Where the part belongs on the vehicle before any animation: the same every tick, whatever the
  * suspension is doing. */
 static Vector3d atRest(APart part) { return rest(part).place; }
 /** A part's place, turn and scale on the vehicle at rest. */
 private record Rest(Vector3d place, Quaterniond turn, Vector3d scale) {}
 /** Goes through the same steps as IV's {@code APart.update}, without its animations: the slot's
  * offset and the part's own {@code slotOffset} together, scaled by what the part sits on (so not by
  * the slot's own {@code partScale}, which counts from the next part on), then turned as that is. */
 private static Rest rest(APart part) {
  var slot = part.placementDefinition;
  var on = part.partOn != null ? rest(part.partOn) : new Rest(new Vector3d(), new Quaterniond(), vector(part.entityOn.scale));
  var place = vector(slot.pos);
  if (part.definition.generic.slotOffset != null) place.add(vector(part.definition.generic.slotOffset));
  on.turn.transform(place.mul(on.scale)).add(on.place);
  var turn = new Quaterniond(on.turn);
  if (slot.rot != null) turn.mul(HitchJoint.localJointFrame(slot.rot));
  var scale = new Vector3d(on.scale);
  if (slot.partScale != null) scale.mul(vector(slot.partScale));
  return new Rest(place, turn, scale);
 }
 private static Vector3d vector(Point3D p) { return new Vector3d(p.x, p.y, p.z); }
 /** {@code topOffset} is where the part that sits right on the vehicle is, {@code topPosition} the
  * same point in the world, {@code vehicle} the vehicle's rotation there. */
 static Vector3d nested(Vector3dc topOffset, Quaterniondc vehicle, Vector3dc topPosition, Vector3dc partPosition) {
  return new Quaterniond(vehicle).invert().transform(new Vector3d(partPosition).sub(topPosition)).add(topOffset);
 }
 /** How the part is turned on its vehicle, from the same moment as {@link #onVehicle}. */
 static Quaterniond turnOnVehicle(APart part) {
  return vehicleTurn(top(part)).invert().mul(HitchJoint.localJointFrame(part.orientation));
 }
 private static APart top(APart part) {
  while (part.partOn != null) part = part.partOn;
  return part;
 }
 /**
  * The vehicle's rotation that its parts' positions and orientations were worked out with. Not the
  * vehicle's own current one: DIV writes that after the parts have moved, so it is a tick ahead.
  *
  * <p>A part that was only just installed has its position and orientation, but no local turn until
  * its own first update; until then that turn is the one its slot gives it. Only
  * {@code ticksExisted} tells the two apart: an animation can turn a part back to exactly no turn
  * at all, and that is a real turn.
  */
 private static Quaterniond vehicleTurn(APart top) {
  var turn = HitchJoint.localJointFrame(top.ticksExisted == 0 ? top.placementDefinition.rot : top.localOrientation).normalize();
  return HitchJoint.localJointFrame(top.orientation).mul(turn.invert());
 }
}
