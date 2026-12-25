package io.github.brooswitminecraft.div;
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
}
