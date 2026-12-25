package io.github.brooswitminecraft.div;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.baseclasses.RotationMatrix;
import minecrafttransportsimulator.entities.instances.APart;
import minecrafttransportsimulator.entities.instances.PartGroundDevice;
import minecrafttransportsimulator.jsondefs.JSONPart;
import minecrafttransportsimulator.jsondefs.JSONPartDefinition;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PartPlaceTest {
 private static final Vector3d VEHICLE_AT = new Vector3d(3104.25, 71.5, -2210.75);
 private static final Quaterniond VEHICLE = new Quaterniond().rotateY(Math.toRadians(130)).rotateX(Math.toRadians(-14)).rotateZ(Math.toRadians(6));
 private static Vector3d world(Vector3d onVehicle) { return VEHICLE.transform(new Vector3d(onVehicle)).add(VEHICLE_AT); }
 private static void at(Vector3d expected, Vector3d actual) { assertEquals(0, expected.distance(actual), 1e-6, () -> "expected " + expected + " got " + actual); }
 private static Vector3d nested(Vector3d top, Vector3d part) { return PartPlace.nested(top, VEHICLE, world(top), world(part)); }

 @Test void aPartRightOnTheVehicleKeepsItsPlace() {
  var axle = new Vector3d(0, -.25, 2.0625);
  at(axle, nested(axle, axle));
 }
 @Test void aWheelOnATurnedAxleIsWhereTheAxleReallyPutsIt() {
  // The axle is turned a quarter to the left; the wheel is 1.1 out along the axle's own length.
  var axle = new Vector3d(0, -.25, 2.0625);
  var turned = new Quaterniond().rotateY(Math.toRadians(90));
  var wheel = turned.transform(new Vector3d(0, 0, 1.1)).add(axle);
  at(new Vector3d(1.1, -.25, 2.0625), nested(axle, wheel));
 }
 @Test void aWheelTwoPartsDeepGoesDownTheWholeChain() {
  var frame = new Vector3d(0, .5, -1);
  var frameTurn = new Quaterniond().rotateY(Math.PI);
  var axle = frameTurn.transform(new Vector3d(0, -.3, -3)).add(frame);
  var axleTurn = new Quaterniond(frameTurn).rotateY(Math.toRadians(-90));
  var wheel = axleTurn.transform(new Vector3d(0, 0, .9)).add(axle);
  at(new Vector3d(.9, .2, 2), nested(frame, wheel));
 }
 @Test void theFourWheelsOfSuchACarHoldItUpLikeAnyOther() {
  // What the roll help and the load shares are given: with every wheel at the same z there is
  // nothing ahead of the center of mass and nothing behind it, and so no support at all.
  double[] x = new double[4], y = new double[4], z = new double[4];
  for (int i = 0; i < 4; i++) {
   var axle = new Vector3d(0, -.6, i < 2 ? 2 : -2);
   var place = nested(axle, new Quaterniond().rotateY(Math.toRadians(90)).transform(new Vector3d(0, 0, i % 2 == 0 ? .8 : -.8)).add(axle));
   x[i] = place.x; y[i] = place.y - .4; z[i] = place.z;
  }
  var support = RollStability.support(x, y, z, .9, -.5);
  assertEquals(.8, support.margin(), 1e-6);
  assertEquals(1, support.height(), 1e-6);
  assertFalse(support.inline());
  assertSame(RollStability.Support.NONE, RollStability.support(x, y, new double[4], .9, -.5));
  for (double share : WheelLoadDistribution.shares(x, z)) assertEquals(.25, share, 1e-6);
 }

 // From here on real IV parts, through the methods the physics itself calls.
 private static final Vector3d AXLE = new Vector3d(0, -.25, 2.0625), WHEEL_ON_AXLE = new Vector3d(0, 0, 1.1);
 private static final Quaterniond NONE = new Quaterniond();
 private static Quaterniond yaw(double degrees) { return new Quaterniond().rotateY(Math.toRadians(degrees)); }

 /** A part as IV leaves it after {@code ticks} updates: {@code slot} is what its slot says,
  * {@code turn} what its last update made of that and its animations. */
 private static APart part(APart on, long ticks, Vector3d at, Quaterniond slot, Quaterniond turn) throws ReflectiveOperationException {
  var part = bare(PartGroundDevice.class);
  boolean updated = ticks > 0;
  var parentTurn = on == null ? VEHICLE : quaternion(on.orientation);
  var parentAt = on == null ? VEHICLE_AT : new Vector3d(on.position.x, on.position.y, on.position.z);
  var place = parentTurn.transform(new Vector3d(at)).add(parentAt);
  var definition = new JSONPartDefinition();
  definition.rot = matrix(slot);
  set(part, "partOn", on);
  set(part, "placementDefinition", definition);
  set(part, "ticksExisted", ticks);
  set(part, "localOffset", new Point3D(at.x, at.y, at.z));
  set(part, "position", new Point3D(place.x, place.y, place.z));
  set(part, "localOrientation", matrix(updated ? turn : NONE));
  set(part, "orientation", matrix(new Quaterniond(parentTurn).mul(updated ? turn : slot)));
  return part;
 }
 /** An instance with nothing set: IV's own constructors need a world and a loaded pack, and
  * everything read here is set by the test. */
 private static <T> T bare(Class<T> type) throws ReflectiveOperationException {
  var unsafeClass = Class.forName("sun.misc.Unsafe");
  var unsafe = unsafeClass.getDeclaredField("theUnsafe");
  unsafe.setAccessible(true);
  return type.cast(unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe.get(null), type));
 }
 private static void set(APart part, String name, Object value) throws ReflectiveOperationException {
  var field = APart.class.getField(name);
  field.setAccessible(true);
  field.set(part, value);
 }
 private static RotationMatrix matrix(Quaterniond q) {
  var m = new Matrix3d().set(q);
  var rot = new RotationMatrix();
  rot.m00 = m.m00; rot.m10 = m.m01; rot.m20 = m.m02;
  rot.m01 = m.m10; rot.m11 = m.m11; rot.m21 = m.m12;
  rot.m02 = m.m20; rot.m12 = m.m21; rot.m22 = m.m22;
  return rot;
 }
 private static Quaterniond quaternion(RotationMatrix rot) { return HitchJoint.localJointFrame(rot); }
 private static void turned(Quaterniond expected, Quaterniond actual) { assertEquals(1, Math.abs(expected.dot(actual)), 1e-9, () -> "expected " + expected + " got " + actual); }

 @Test void aPartThatHasNotUpdatedYetIsTurnedAsItsSlotSays() throws Exception {
  var axle = part(null, 0, AXLE, yaw(90), null);
  var wheel = part(axle, 0, WHEEL_ON_AXLE, NONE, null);
  at(new Vector3d(1.1, -.25, 2.0625), PartPlace.onVehicle(wheel));
  turned(yaw(90), PartPlace.turnOnVehicle(wheel));
 }
 @Test void anAnimationThatTurnsAPartBackToNoTurnAtAllIsNotAPartThatHasNotUpdated() throws Exception {
  // The slot turns it a quarter one way and its animation a quarter back: no turn at all is right.
  var axle = part(null, 200, AXLE, yaw(90), yaw(90).mul(yaw(-90)));
  var wheel = part(axle, 200, WHEEL_ON_AXLE, NONE, NONE);
  at(new Vector3d(0, -.25, 3.1625), PartPlace.onVehicle(wheel));
  turned(NONE, PartPlace.turnOnVehicle(wheel));
 }
 @Test void anUpdatedPartIsWhereItsAnimationTurnsItAndNotItsSlot() throws Exception {
  var axle = part(null, 1, AXLE, yaw(90), yaw(90).mul(yaw(-30)));
  var wheel = part(axle, 1, WHEEL_ON_AXLE, NONE, yaw(20));
  at(new Vector3d(1.1 * Math.sin(Math.toRadians(60)), -.25, 2.0625 + 1.1 * Math.cos(Math.toRadians(60))), PartPlace.onVehicle(wheel));
  turned(yaw(80), PartPlace.turnOnVehicle(wheel));
 }
 @Test void aCouplingOnATurningPartDoesNotTiltWithTheVehiclesNextTick() throws Exception {
  // The coupling plate swings on its arm while the truck yaws and rolls. The truck's own rotation is
  // written after its parts have moved, so measuring them against it is off by that one tick.
  var arm = part(null, 40, new Vector3d(0, .4, -2.5), yaw(180), yaw(180).mul(yaw(12)));
  var plate = part(arm, 40, new Vector3d(0, .1, .6), NONE, new Quaterniond().rotateX(Math.toRadians(-9)));
  var expected = yaw(192).rotateX(Math.toRadians(-9));
  turned(expected, PartPlace.turnOnVehicle(plate));
  at(yaw(192).transform(new Vector3d(0, .1, .6)).add(0, .4, -2.5), PartPlace.onVehicle(plate));
  var nextTick = matrix(new Quaterniond(VEHICLE).rotateY(Math.toRadians(4)).rotateZ(Math.toRadians(3)));
  var mixed = HitchJoint.vehicleRootLocalOrientation(nextTick, plate.orientation);
  assertTrue(Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(expected.dot(mixed))))) > 4.5, "the two moments do differ");
 }

 // Where a part belongs at rest, which the tapered chassis ends start from.
 private static Point3D point(Vector3d v) { return v == null ? null : new Point3D(v.x, v.y, v.z); }
 /** A part in a slot at {@code pos}, turned by {@code rot} and scaled by {@code partScale}, that has
  * its own {@code slotOffset}; null is what a pack leaves out. {@code on} is the part it sits on, or
  * null for one right on a vehicle of the ordinary size. */
 private static APart slotted(APart on, Vector3d pos, Quaterniond rot, Vector3d partScale, Vector3d slotOffset) throws ReflectiveOperationException {
  var vehicle = bare(PartGroundDevice.class);
  set(vehicle, "scale", new Point3D(1, 1, 1));
  var part = bare(PartGroundDevice.class);
  var slot = new JSONPartDefinition();
  slot.pos = point(pos);
  slot.rot = rot == null ? null : matrix(rot);
  slot.partScale = point(partScale);
  var definition = bare(JSONPart.class);
  definition.generic = bare(JSONPart.JSONPartGeneric.class);
  definition.generic.slotOffset = point(slotOffset);
  set(part, "partOn", on);
  set(part, "entityOn", on == null ? vehicle : on);
  set(part, "placementDefinition", slot);
  set(part, "definition", definition);
  return part;
 }
 private static Vector3d v(double x, double y, double z) { return new Vector3d(x, y, z); }

 @Test void aPartsOwnOffsetFromItsSlotCounts() throws Exception {
  at(v(.8, -.3, 2), PartPlace.atRest(slotted(null, v(.8, -.3, 2), null, null, null)));
  at(v(.8, -.2, 3), PartPlace.atRest(slotted(null, v(.8, -.3, 2), null, null, v(0, .1, 1))));
 }
 @Test void aScaledAxleSpreadsItsWheelsButDoesNotMoveItself() throws Exception {
  var axle = slotted(null, v(0, -.3, 2), null, v(2, 2, 2), null);
  at(v(0, -.3, 2), PartPlace.atRest(axle));
  at(v(0, -.3, 4), PartPlace.atRest(slotted(axle, v(0, 0, 1), null, null, null)));
 }
 @Test void aSlotsScaleCountsFromTheNextPartOnAndAddsUpDownTheChain() throws Exception {
  var frame = slotted(null, v(0, 0, 1), null, v(2, 1, 3), null);
  var axle = slotted(frame, v(.5, .2, 1), null, v(1, 4, .5), null);
  at(v(1, .2, 4), PartPlace.atRest(axle));
  // 2, 1 and 3 times 1, 4 and .5: what the wheel's place on the axle is measured in.
  at(v(2, 4.2, 5.5), PartPlace.atRest(slotted(axle, v(.5, 1, 1), null, v(9, 9, 9), null)));
 }
 @Test void offsetsTurnsAndScalesGoTogetherAsImmersiveVehiclesPutsThem() throws Exception {
  // Along the axle's own length, turned a quarter to the left: its z is the vehicle's x.
  var axle = slotted(null, v(0, -.25, 2), yaw(90), v(1, 1, 2), v(0, 0, .5));
  at(v(0, -.25, 2.5), PartPlace.atRest(axle));
  var wheel = slotted(axle, v(.2, 0, .5), yaw(-90), null, v(0, .1, .1));
  // (.2, .1, .6) scaled to (.2, .1, 1.2), then turned.
  at(v(1.2, -.15, 2.3), PartPlace.atRest(wheel));
  // The brake on that wheel is back in the vehicle's own direction and keeps the axle's scale.
  at(v(1.2, -.15, 3.3), PartPlace.atRest(slotted(wheel, v(0, 0, .5), null, null, null)));
 }
 @Test void restIsWhereAnUnanimatedPartReallyIs() throws Exception {
  // The same axle and wheel as IV leaves them in the world: what it draws and what the wheel's own
  // ray uses agree with what the chassis ends are built from.
  var axle = slotted(null, v(0, -.25, 2), yaw(90), v(1, 1, 2), v(0, 0, .5));
  var wheel = slotted(axle, v(.2, 0, .5), yaw(-90), null, v(0, .1, .1));
  var liveAxle = part(null, 60, v(0, -.25, 2.5), yaw(90), yaw(90));
  var liveWheel = part(liveAxle, 60, v(.2, .1, 1.2), yaw(-90), yaw(-90));
  at(PartPlace.onVehicle(liveAxle), PartPlace.atRest(axle));
  at(PartPlace.onVehicle(liveWheel), PartPlace.atRest(wheel));
 }
 @Test void theUndersideIsRaisedForWhereTheWheelsReallyAre() throws Exception {
  // A slot at 1 with an offset of 1 is a wheel at 2: a chassis end measured from 1 would think the
  // hull reaches a block further past its wheels than it does.
  double[] z = new double[4], bottom = new double[4], radius = {.4, .4, .4, .4};
  for (int i = 0; i < 4; i++) {
   double end = i < 2 ? 1 : -1;
   var place = PartPlace.atRest(slotted(null, v(i % 2 == 0 ? .8 : -.8, 0, end), null, null, v(0, 0, end)));
   z[i] = place.z; bottom[i] = place.y - .4;
  }
  assertArrayEquals(new double[]{2, 2, -2, -2}, z, 1e-9);
  var right = ChassisEndTaper.derive(-3, 3, 0, 1, z, bottom, radius);
  assertEquals(ChassisEndTaper.derive(-3, 3, 0, 1, new double[]{2, 2, -2, -2}, bottom, radius), right);
  assertNotEquals(ChassisEndTaper.derive(-3, 3, 0, 1, new double[]{1, 1, -1, -1}, bottom, radius), right);
 }
}
