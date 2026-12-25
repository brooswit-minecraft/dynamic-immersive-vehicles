package io.github.brooswitminecraft.div;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure geometry/mass checks for {@link ChassisEndTaper}: no Sable runtime, just the split of one
 * box into a central box plus two tilted end boxes.
 */
class ChassisEndTaperTest {
 private static final double EPS = 1e-9;
 /** Lower half of a two-body Mercedes 230 chassis (full box half extents 1.1875 x 0.75 x 2.8125). */
 private static final Vector3d MERC_LOWER = new Vector3d(1.1875, 0.375, 2.8125);

 private static ChassisEndTaper.Plan mercPlan() {
  return ChassisEndTaper.plan(MERC_LOWER, 600, new ChassisEndTaper.Config(1.0, 0.3, 0.3));
 }

 @Test void massIsPreservedExactly() {
  var plan = mercPlan();
  assertEquals(600, ChassisEndTaper.assemblyMass(plan), 1e-9);
  assertTrue(plan.front().massKg() > 0 && plan.rear().massKg() > 0 && plan.centralMassKg() > 0);
 }

 @Test void centerOfMassStaysAtTheTargetCenterEvenWithUnequalRises() {
  var plan = ChassisEndTaper.plan(MERC_LOWER, 600, new ChassisEndTaper.Config(1.2, 0.35, 0.1));
  var com = ChassisEndTaper.assemblyCom(plan);
  assertEquals(0, com.x, 1e-12);
  assertEquals(0, com.y, 1e-12);
  assertEquals(0, com.z, 1e-9);
 }

 @Test void centralBoxKeepsCenterAndHeightAndOnlyShortens() {
  var plan = mercPlan();
  assertEquals(MERC_LOWER.x, plan.centralHalfExtents().x, EPS);
  assertEquals(MERC_LOWER.y, plan.centralHalfExtents().y, EPS);
  assertEquals(MERC_LOWER.z - 1.0, plan.centralHalfExtents().z, EPS);
 }

 @Test void frontBottomFaceRunsFromTaperStartAtFloorToRiseAtTheBumper() {
  var plan = mercPlan();
  var front = plan.front();
  double hy = MERC_LOWER.y, hz = MERC_LOWER.z;
  // Bottom face corners sorted by local z: two at the taper start, two at the bumper.
  var corners = front.bottomFaceCorners();
  for (var c : corners) {
   boolean atStart = Math.abs(c.z - (hz - 1.0)) < 1e-9;
   boolean atEnd = Math.abs(c.z - hz) < 1e-9;
   assertTrue(atStart || atEnd, "bottom corner z " + c.z);
   assertEquals(atStart ? -hy : -hy + 0.3, c.y, 1e-9);
   assertEquals(MERC_LOWER.x, Math.abs(c.x), 1e-9);
  }
  assertEquals(Math.atan2(0.3, 1.0), front.angleRadians(), 1e-12);
 }

 @Test void rearIsTheMirrorImage() {
  var plan = mercPlan();
  double hy = MERC_LOWER.y, hz = MERC_LOWER.z;
  for (var c : plan.rear().bottomFaceCorners()) {
   boolean atStart = Math.abs(c.z + (hz - 1.0)) < 1e-9;
   boolean atEnd = Math.abs(c.z + hz) < 1e-9;
   assertTrue(atStart || atEnd, "bottom corner z " + c.z);
   assertEquals(atStart ? -hy : -hy + 0.3, c.y, 1e-9);
  }
  assertEquals(-plan.front().localCenter().z, plan.rear().localCenter().z, 1e-12);
  assertEquals(-plan.front().angleRadians(), plan.rear().angleRadians(), 1e-12);
 }

 @Test void everyPieceStaysInsideTheOriginalBoxAndReachesItsTop() {
  var plan = ChassisEndTaper.plan(MERC_LOWER, 600, new ChassisEndTaper.Config(1.375, 0.3, 0.2));
  for (var piece : plan.pieces()) {
   double maxY = Double.NEGATIVE_INFINITY;
   for (var c : piece.corners()) {
    assertTrue(Math.abs(c.x) <= MERC_LOWER.x + 1e-9, "x " + c.x);
    assertTrue(Math.abs(c.y) <= MERC_LOWER.y + 1e-9, "y " + c.y);
    assertTrue(Math.abs(c.z) <= MERC_LOWER.z + 1e-9, "z " + c.z);
    maxY = Math.max(maxY, c.y);
   }
   assertEquals(MERC_LOWER.y, maxY, 1e-9, piece.label() + " top must meet the box top");
   assertEquals(0, piece.localCenter().y, 1e-12);
  }
 }

 @Test void centralUndersideIsNotRaised() {
  // The taper must be a slope at the ends, not a raised box: the central box's bottom stays at -hy.
  var plan = mercPlan();
  assertEquals(-MERC_LOWER.y, -plan.centralHalfExtents().y, EPS);
 }

 @Test void zeroRiseEndIsAnUntiltedBlock() {
  var plan = ChassisEndTaper.plan(MERC_LOWER, 600, new ChassisEndTaper.Config(1.0, 0.3, 0));
  assertEquals(0, plan.rear().angleRadians(), 0);
  assertEquals(MERC_LOWER.y, plan.rear().halfExtents().y, 1e-12);
  assertEquals(0.5, plan.rear().halfExtents().z, 1e-12);
  assertEquals(-(MERC_LOWER.z - 0.5), plan.rear().localCenter().z, 1e-12);
 }

 @Test void jointFramesReproduceThePiecePoseFromAnyTargetPose() {
  var plan = mercPlan();
  var targetPos = new Vector3d(10, 64, -3);
  var targetRot = new Quaterniond().rotateY(0.7).rotateX(0.1);
  for (var piece : plan.pieces()) {
   var frames = ChassisEndTaper.jointFrames(piece);
   // Frame on the target body, mapped to world.
   var worldAnchorA = targetRot.transform(new Vector3d(frames.anchorOnTarget())).add(targetPos);
   var worldFrameA = new Quaterniond(targetRot).mul(frames.orientationOnTarget());
   // Frame on the piece body, mapped to world using the piece's planned world pose.
   var piecePos = ChassisEndTaper.pieceWorldPosition(targetPos, targetRot, piece);
   var pieceRot = ChassisEndTaper.pieceWorldOrientation(targetRot, piece);
   var worldAnchorB = pieceRot.transform(new Vector3d(frames.anchorOnPiece())).add(piecePos);
   var worldFrameB = new Quaterniond(pieceRot).mul(frames.orientationOnPiece());
   assertTrue(worldAnchorA.distance(worldAnchorB) < 1e-9);
   assertTrue(Math.abs(Math.abs(worldFrameA.dot(worldFrameB)) - 1) < 1e-12);
  }
 }

 @Test void inertiaIsReportedHonestlyAndStaysClose() {
  var plan = mercPlan();
  Matrix3d tapered = ChassisEndTaper.assemblyInertiaAboutCom(plan);
  Matrix3d plain = ChassisEndTaper.solidBoxInertia(600, MERC_LOWER);
  // Moving mass off the far bottom corners lowers pitch inertia a little, never raises it a lot.
  assertTrue(tapered.m00() > 0.8 * plain.m00() && tapered.m00() < 1.05 * plain.m00(), tapered.m00() + " vs " + plain.m00());
  assertTrue(tapered.m11() > 0.8 * plain.m11() && tapered.m11() < 1.05 * plain.m11());
  assertTrue(ChassisEndTaper.describe(plan).contains("totalMassKg="));
 }

 @Test void rejectsTaperLongerThanTheBox() {
  var ex = assertThrows(IllegalArgumentException.class,
    () -> ChassisEndTaper.plan(MERC_LOWER, 600, new ChassisEndTaper.Config(2.8, 0.3, 0.3)));
  assertTrue(ex.getMessage().contains("central box"));
 }

 @Test void rejectsRiseTallerThanTheBox() {
  assertThrows(IllegalArgumentException.class,
    () -> ChassisEndTaper.plan(MERC_LOWER, 600, new ChassisEndTaper.Config(1.0, 0.7, 0.3)));
 }

 @Test void rejectsEndBoxesThatWouldTouch() {
  // Short box, long taper, big rise: the leaning end boxes would cross the middle.
  assertThrows(IllegalArgumentException.class,
    () -> ChassisEndTaper.plan(new Vector3d(1, 0.5, 0.6), 100, new ChassisEndTaper.Config(0.55, 0.8, 0.8)));
 }

 @Test void configRejectsNonsense() {
  assertThrows(IllegalArgumentException.class, () -> new ChassisEndTaper.Config(0, 0.3, 0.3));
  assertThrows(IllegalArgumentException.class, () -> new ChassisEndTaper.Config(1, -0.1, 0.3));
  assertThrows(IllegalArgumentException.class, () -> new ChassisEndTaper.Config(1, 0, 0));
  assertThrows(IllegalArgumentException.class, () -> new ChassisEndTaper.Config(Double.NaN, 0.3, 0.3));
 }
 // Underside raise: lifts the whole tapered underside, keeps every piece centred and the COM put.

 private static ChassisEndTaper.Plan raisedPlan(double raise) {
  return ChassisEndTaper.plan(MERC_LOWER, 600, new ChassisEndTaper.Config(1.0, 0.3, 0.3, raise));
 }

 @Test void undersideRaiseLiftsTheCentralBottomAndKeepsItsCenter() {
  var plan = raisedPlan(0.06);
  assertEquals(MERC_LOWER.y - 0.06, plan.centralHalfExtents().y, EPS);
  assertEquals(-MERC_LOWER.y + 0.06, ChassisEndTaper.undersideY(plan), EPS);
  assertEquals(MERC_LOWER.x, plan.centralHalfExtents().x, EPS);
  assertEquals(MERC_LOWER.z - 1.0, plan.centralHalfExtents().z, EPS);
 }

 @Test void undersideRaiseLiftsBothEndBoxesSoNoEdgeHangsBelowTheMiddle() {
  var plan = raisedPlan(0.06);
  double bottom = -MERC_LOWER.y + 0.06, hz = MERC_LOWER.z;
  for (var piece : plan.pieces()) {
   for (var c : piece.bottomFaceCorners()) {
    boolean atJunction = Math.abs(Math.abs(c.z) - (hz - 1.0)) < 1e-9;
    boolean atEnd = Math.abs(Math.abs(c.z) - hz) < 1e-9;
    assertTrue(atJunction || atEnd, "bottom corner z " + c.z);
    assertEquals(atJunction ? bottom : bottom + 0.3, c.y, 1e-9);
   }
   for (var c : piece.corners()) assertTrue(c.y >= bottom - 1e-9 && c.y <= MERC_LOWER.y - 0.06 + 1e-9, "corner y " + c.y);
   assertEquals(0, piece.localCenter().y, 1e-12);
  }
 }

 @Test void undersideRaiseKeepsMassAndCenterOfMass() {
  var plan = raisedPlan(0.12);
  assertEquals(600, ChassisEndTaper.assemblyMass(plan), 1e-9);
  var com = ChassisEndTaper.assemblyCom(plan);
  assertEquals(0, com.y, 1e-12);
  assertEquals(0, com.z, 1e-9);
 }

 @Test void zeroUndersideRaiseIsExactlyTheOldPlan() {
  var old = mercPlan();
  var zero = raisedPlan(0);
  assertEquals(old.centralHalfExtents(), zero.centralHalfExtents());
  assertEquals(old.front().localCenter(), zero.front().localCenter());
  assertEquals(old.front().halfExtents(), zero.front().halfExtents());
  assertEquals(old.centralMassKg(), zero.centralMassKg(), 0);
 }

 @Test void tooLargeOrNegativeUndersideRaiseIsRejected() {
  assertThrows(IllegalArgumentException.class, () -> raisedPlan(0.25 * 0.75 + 0.001));
  assertDoesNotThrow(() -> raisedPlan(0.18));
  assertThrows(IllegalArgumentException.class, () -> new ChassisEndTaper.Config(1.0, 0.3, 0.3, -0.01));
  assertThrows(IllegalArgumentException.class, () -> new ChassisEndTaper.Config(1.0, 0.3, 0.3, Double.NaN));
 }

 // --- Ends worked out from the vehicle itself.

 private static double[] d(double... v) { return v; }

 /** A low car, 6 long: nose 1.4 past the front axle, underside .34 off the ground. */
 private static ChassisEndTaper.Config lowCar(double clearance) {
  return ChassisEndTaper.derive(-3, 3, clearance, .8, d(1.6, 1.6, -1.8, -1.8), d(0, 0, 0, 0), d(.35, .35, .35, .35));
 }
 @Test void aLowLongNoseIsRaisedAsFarAsItsBoxAllows() {
  var c = lowCar(.34);
  assertEquals(1.4, c.length(), EPS, "starts at the axle that reaches furthest");
  assertEquals(ChassisEndTaper.DERIVED_MAX_RISE_FRACTION * .8, c.frontRise(), EPS);
  assertEquals(ChassisEndTaper.DERIVED_MAX_RISE_FRACTION * .8, c.rearRise(), EPS);
  assertEquals(0, c.undersideRaise(), "the middle stays where it is");
  ChassisEndTaper.plan(new Vector3d(1.25, .4, 3), 1000, c); // fits the box it was worked out for
 }
 @Test void aNoseThatClearsTheSlopeStaysSquare() {
  assertNull(lowCar(1.1));
  var c = lowCar(.95); // needs 1.025 in front, .925 behind
  assertEquals(.075, c.frontRise(), EPS);
  assertEquals(0, c.rearRise());
 }
 @Test void wheelsAtTheVeryEndsNeedNothing() {
  assertNull(ChassisEndTaper.derive(-1, 1, .2, .4, d(1.1, -1), d(0, 0), d(.4, .4)), "a bike's hull ends inside its wheels");
 }
 @Test void theHullUnderAWheelsOwnLeadingEdgeStillClearsASlab() {
  var c = ChassisEndTaper.derive(-.5, 1.6, .36, .44, d(1.25, 1.25, 0, 0), d(0, 0, 0, 0), d(.375, .375, .375, .375));
  assertEquals(.14, c.frontRise(), EPS);
  assertTrue(c.length() >= c.frontRise(), "never steeper than 45 degrees");
 }
 @Test void aSingleAxleOrNoWheelsDerivesNothing() {
  assertNull(ChassisEndTaper.derive(-2, 2, .3, .5, d(0, 0), d(0, 0), d(.4, .4)));
  assertNull(ChassisEndTaper.derive(-2, 2, .3, .5, d(), d(), d()));
  assertNull(ChassisEndTaper.derive(-2, 2, .3, .5, d(1), d(0), d(.4)));
 }
 @Test void everyDerivedTaperFitsItsBox() {
  for (double half : d(.8, 1.05, 2.2, 3, 6)) for (double height : d(.3, .44, .8, 1.8)) for (double clearance : d(-.2, 0, .1, .4, .9))
   for (double over : d(.05, .3, .5, .9)) {
    double axle = half * (1 - over * .7);
    var c = ChassisEndTaper.derive(-half, half, clearance, height, d(axle, -axle), d(0, 0), d(.4, .4));
    if (c != null) ChassisEndTaper.plan(new Vector3d(.5, height / 2, half), 400, c);
   }
 }
 @Test void onlyARealDifferenceCountsAsOne() {
  var c = lowCar(.34);
  assertFalse(ChassisEndTaper.differs(null, null));
  assertTrue(ChassisEndTaper.differs(c, null));
  assertTrue(ChassisEndTaper.differs(null, c));
  assertFalse(ChassisEndTaper.differs(c, new ChassisEndTaper.Config(c.length() + .01, c.frontRise(), c.rearRise())));
  assertTrue(ChassisEndTaper.differs(c, new ChassisEndTaper.Config(c.length(), c.frontRise() - .1, c.rearRise())));
 }
}
