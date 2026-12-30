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
  assertThrows(IllegalArgumentException.class, () -> raisedPlan(ChassisEndTaper.MAX_UNDERSIDE_RAISE_FRACTION * 0.75 + 0.001));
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
 @Test void aLowLongNoseIsRaisedAsFarAsAWallAllows() {
  var c = lowCar(.34);
  assertEquals(1.2, c.frontLength(), EPS, "nearly equal overhangs share the shorter one");
  assertEquals(1.2, c.rearLength(), EPS);
  assertTrue(c.undersideRaise() > 0);
  double most = 1 - .15 - .34; // its box has room for .68, but then a full block's edge would meet the slope
  assertEquals(most, c.frontRise(), EPS);
  assertEquals(most, c.rearRise(), EPS);
  ChassisEndTaper.plan(new Vector3d(1.25, .4, 3), 1000, c); // fits the box it was worked out for
 }
 @Test void aLowerNoseIsRaisedAsFarAsItsBoxAllows() {
  var c = lowCar(.15);
  assertEquals(ChassisEndTaper.DERIVED_MAX_RISE_FRACTION * .8, c.frontRise(), EPS, "of the whole box: the raise takes nothing away");
  assertTrue(c.undersideRaise() > 0);
 }
 @Test void aFullBlockIsAWallForEveryDerivedEnd() {
  // Its edge must not meet the last part of a slope, which would lift the vehicle onto the block. The
  // official Mustang's nose ended a few centimeters above it and climbed a wall it used to stop at.
  int raised = 0;
  for (double clearance = .1; clearance < 1.3; clearance += .05) for (double height : d(.3, .5, .8, 1.2, 2)) for (double overhang : d(.4, .8, 1.4, 2.2)) {
   double axle = 3 - overhang;
   var c = ChassisEndTaper.derive(-3, 3, clearance, height, d(axle, axle, -2, -2), d(0, 0, 0, 0), d(.35, .35, .35, .35));
   if (c == null) continue;
   for (double rise : d(c.frontRise(), c.rearRise())) if (rise > 0) {
    raised++;
    assertTrue(Math.abs(clearance + rise - ChassisEndTaper.DERIVED_WALL) > ChassisEndTaper.DERIVED_SPRING_GIVE - 1e-9,
     clearance + " off the ground, " + height + " high, " + overhang + " past the axle: the slope ends at " + (clearance + rise));
   }
  }
  assertTrue(raised > 100, "" + raised);
 }
 @Test void aNoseThatClearsTheSlopeStaysSquare() {
  assertNull(lowCar(1.25));
  double give = ChassisEndTaper.DERIVED_SPRING_GIVE;
  var c = lowCar(.95 + give); // needs 1.025 in front, .925 behind, and what the springs give
  assertEquals(.075, c.frontRise(), EPS);
  assertEquals(0, c.rearRise());
 }
 @Test void wheelsAtTheVeryEndsNeedNothing() {
  assertNull(ChassisEndTaper.derive(-1, 1, .3, .4, d(1.1, -1), d(0, 0), d(.4, .4)), "a bike's hull ends inside its wheels");
 }
 @Test void theHullUnderAWheelsOwnLeadingEdgeStillClearsASlab() {
  var c = ChassisEndTaper.derive(-.5, 1.6, .36, .44, d(1.25, 1.25, 0, 0), d(0, 0, 0, 0), d(.375, .375, .375, .375));
  assertEquals(.14 + ChassisEndTaper.DERIVED_SPRING_GIVE, c.frontRise(), EPS);
  assertEquals(.35, c.frontLength(), EPS, "no further back than the front axle");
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
 /** How high above the ground the underside of an end box is at the hull's front end. */
 private static double noseAbove(ChassisEndTaper.Config c, double hullBottom, double targetHeight, double half) {
  double y = Double.POSITIVE_INFINITY;
  for (var corner : ChassisEndTaper.plan(new Vector3d(1, targetHeight / 2, half), 1000, c).front().bottomFaceCorners())
   if (corner.z > half - 1e-6) y = Math.min(y, corner.y);
  return hullBottom + targetHeight / 2 + y;
 }
 @Test void aSmallLowCarsNoseClearsTheFirstStep() {
  // The lower half of a hull 1.0 to 1.2 high, .12 to .2 off the ground, whose middle comes up too.
  for (double height : d(.5, .55, .6)) for (double clearance : d(.12, .16, .2)) for (double overhang : d(.5, .7, .9)) {
   double axle = 2 - overhang;
   var c = ChassisEndTaper.derive(-2, 2, clearance, height, d(axle, axle, -axle, -axle), d(0, 0, 0, 0), d(.3, .3, .3, .3));
   double nose = noseAbove(c, clearance, height, 2);
   assertEquals(clearance + c.frontRise(), nose, 1e-9, "a rise counts from the hull's own underside");
   assertTrue(nose > ChassisEndTaper.DERIVED_STEP, height + " high, " + clearance + " off the ground, " + overhang + " past the axle: nose at " + nose);
  }
 }
 @Test void aNoseClearsTheSlopeWhileTheSpringsArePressed() {
  // The official Scout. At 4.6 m/s its nose caught a 1-in-2 slope by a few centimeters, before the
  // car had tipped up, and it was thrown back at 2.4 m/s within one tick.
  double hullEnd = 2.25, axle = 1.45, clearance = .5, radius = .4;
  var c = ChassisEndTaper.derive(-hullEnd, hullEnd, clearance, .4625, d(axle, axle, -1.35, -1.35), d(0, 0, 0, 0), d(radius, radius, radius, radius));
  double slopeUnderNose = Math.max(0, hullEnd - axle) * .5;
  assertTrue(noseAbove(c, clearance, .4625, hullEnd) - .3 > slopeUnderNose, "even with its springs right down");
  assertTrue(noseAbove(c, clearance, .4625, hullEnd) - ChassisEndTaper.DERIVED_SPRING_GIVE > ChassisEndTaper.DERIVED_STEP + (hullEnd - axle - radius) * .5 - .03);
 }
 @Test void aRaisedMiddleTakesNothingFromTheEnds() {
  var c = lowCar(.34);
  var plan = ChassisEndTaper.plan(new Vector3d(1.25, .4, 3), 1000, c);
  double lowest = Double.POSITIVE_INFINITY;
  for (var corner : plan.front().bottomFaceCorners()) lowest = Math.min(lowest, corner.y);
  assertEquals(-.4, lowest, 1e-9, "the end starts at the hull's own underside");
  assertEquals(.4 - c.undersideRaise(), plan.centralHalfExtents().y, EPS, "the middle is raised all the same");
  assertTrue(ChassisEndTaper.assemblyCom(plan).length() < 1e-9);
  for (var end : java.util.List.of(plan.front(), plan.rear())) assertTrue(end.halfExtents().y > .05, "an end keeps some thickness: " + end.halfExtents().y);
  // Values from a config file mean what they always did: rises count from the raised underside.
  var set = new ChassisEndTaper.Config(1.2, 1.2, .3, .3, .1);
  lowest = Double.POSITIVE_INFINITY;
  for (var corner : ChassisEndTaper.plan(new Vector3d(1.25, .4, 3), 1000, set).front().bottomFaceCorners()) lowest = Math.min(lowest, corner.y);
  assertEquals(-.3, lowest, 1e-9);
 }
 // --- The underside between the axles.

 /** The top of a 1-in-2 slope: how far below the edge the middle of the hull's underside would be
  * when the car stands halfway over it, one axle on the slope and one on top. */
 private static double lowestOverACrest(ChassisEndTaper.Config c, double clearance, double wheelbase) {
  double raised = clearance + (c == null ? 0 : c.undersideRaise());
  return raised - Math.tan(Math.atan(.5) / 2) * wheelbase / 2;
 }
 @Test void aLowLongCarsMiddleClearsACrest() {
  // The official Mustang: 3.6 between its axles, .28 under its box, which is .80 high.
  assertTrue(lowestOverACrest(null, .28, 3.6) < -.1, "with a plain box it lies on the edge");
  var c = ChassisEndTaper.derive(-3, 3, .28, .8, d(1.8, 1.8, -1.8, -1.8), d(0, 0, 0, 0), d(.35, .35, .35, .35));
  assertEquals(ChassisEndTaper.DERIVED_CREST_GAP, lowestOverACrest(c, .28, 3.6), EPS);
  ChassisEndTaper.plan(new Vector3d(1.25, .4, 3), 1000, c); // fits the box it was worked out for
 }
 @Test void anOrdinaryLowCarClearsACrestToo() {
  // The official Mercury: 3.22 between its axles, about .17 under its box, which is .75 high. A
  // quarter of that height left it resting on the edge, driven slowly.
  var c = ChassisEndTaper.derive(-2.8125, 2.8125, .1725, .75, d(1.78, 1.78, -1.44, -1.44), d(0, 0, 0, 0), d(.35, .35, .35, .35));
  assertEquals(ChassisEndTaper.DERIVED_CREST_GAP, lowestOverACrest(c, .1725, 3.22), EPS);
  var plan = ChassisEndTaper.plan(new Vector3d(1.1875, .375, 2.8125), 823.5, c);
  assertTrue(2 * plan.centralHalfExtents().y > .2, "the middle keeps some thickness");
 }
 @Test void aMiddleComesUpNoFurtherThanItsBoxAllows() {
  for (double clearance : d(-.3, 0, .1)) {
   var c = ChassisEndTaper.derive(-3, 3, clearance, .8, d(1.8, 1.8, -1.8, -1.8), d(0, 0, 0, 0), d(.35, .35, .35, .35));
   assertEquals(ChassisEndTaper.MAX_UNDERSIDE_RAISE_FRACTION * .8, c.undersideRaise(), EPS);
   ChassisEndTaper.plan(new Vector3d(1.25, .4, 3), 1000, c);
  }
 }
 @Test void aCarWithRoomUnderItKeepsItsWholeHull() {
  assertEquals(0, lowCar(.6).undersideRaise());
  assertEquals(0, ChassisEndTaper.derive(-3, 3, .3, .8, d(1.8, .6, -.6, -1.8), d(0, 0, 0, 0), d(.35, .35, .35, .35)).undersideRaise(), "axles close together leave no crest between them");
 }
 /** Every order of 0..n-1. */
 private static java.util.List<int[]> orders(int n) {
  if (n == 0) return java.util.List.of(new int[0]);
  var all = new java.util.ArrayList<int[]>();
  for (int[] rest : orders(n - 1)) for (int at = 0; at < n; at++) {
   int[] one = new int[n];
   for (int i = 0; i < n; i++) one[i] = i == at ? n - 1 : rest[i < at ? i : i - 1];
   all.add(one);
  }
  return all;
 }
 private static double[] in(int[] order, double[] values) {
  double[] out = new double[order.length];
  for (int i = 0; i < out.length; i++) out[i] = values[order[i]];
  return out;
 }
 @Test void theOrderOfTheWheelsNeverMatters() {
  double[][][] cars = {
   // axles, wheel bottoms: one tire of each axle lower than the other, crosswise
   {d(-1.8, -1.8, 1.8, 1.8), d(-.1, .1, .1, -.1)},
   // one flat tire
   {d(-1.8, -1.8, 1.8, 1.8), d(0, 0, 0, .15)},
   // a pack that places the two wheels of an axle a little apart
   {d(-1.8, -1.76, 1.8, 1.84), d(0, .06, -.04, .02)},
   // three axles, unequal tires
   {d(-1.9, -1.9, -.9, -.9, 1.8, 1.8), d(0, .05, .1, 0, -.05, .08)},
  };
  for (double[][] car : cars) {
   double[] radii = new double[car[0].length];
   java.util.Arrays.fill(radii, .35);
   var first = ChassisEndTaper.derive(-3, 3, .28, .8, car[0], car[1], radii);
   assertNotNull(first);
   for (int[] order : orders(radii.length))
    assertEquals(first, ChassisEndTaper.derive(-3, 3, .28, .8, in(order, car[0]), in(order, car[1]), radii), () -> "wheels in the order " + java.util.Arrays.toString(order));
  }
 }
 @Test void theTiresThatLeaveTheLeastRoomDecideTheRaise() {
  double[] axles = d(-1.8, -1.8, 1.8, 1.8), radii = d(.35, .35, .35, .35);
  double level = ChassisEndTaper.derive(-3, 3, .4, .8, axles, d(0, 0, 0, 0), radii).undersideRaise();
  // A flat tire lets the hull down by half its loss over the middle, and a tire that hangs lower doesn't help the others.
  double flat = ChassisEndTaper.derive(-3, 3, .4, .8, axles, d(0, 0, 0, .1), radii).undersideRaise();
  assertEquals(level + .05, flat, EPS);
  assertEquals(flat, ChassisEndTaper.derive(-3, 3, .4, .8, axles, d(-.2, 0, -.2, .1), radii).undersideRaise(), EPS);
  assertEquals(level + .1, ChassisEndTaper.derive(-3, 3, .4, .8, axles, d(.1, -.1, -.1, .1), radii).undersideRaise(), EPS);
 }
 @Test void aRaisedMiddleWithoutOverhangsIsEnoughForATaper() {
  var c = ChassisEndTaper.derive(-1.5, 1.5, .2, .8, d(1.6, -1.6), d(0, 0), d(.4, .4));
  assertEquals(0, c.frontRise()); assertEquals(0, c.rearRise());
  assertTrue(c.undersideRaise() > .15);
 }
 @Test void aTrailersFlatIsNeverRaised() {
  for (double hook : d(Double.NaN, 6.5)) {
   var c = ChassisEndTaper.derive(-4, 6, .1, 1, d(.2, .2, -1.45, -1.45), d(0, 0, 0, 0), d(.55, .55, .55, .55), hook);
   assertEquals(0, c.undersideRaise());
  }
 }
 @Test void onlyARealDifferenceCountsAsOne() {
  var c = lowCar(.34);
  assertFalse(ChassisEndTaper.differs(null, null));
  assertTrue(ChassisEndTaper.differs(c, null));
  assertTrue(ChassisEndTaper.differs(null, c));
  assertFalse(ChassisEndTaper.differs(c, new ChassisEndTaper.Config(c.frontLength() + .01, c.rearLength(), c.frontRise(), c.rearRise(), c.undersideRaise())));
  assertTrue(ChassisEndTaper.differs(c, new ChassisEndTaper.Config(c.frontLength(), c.rearLength(), c.frontRise() - .1, c.rearRise(), c.undersideRaise())));
 }

 // --- Wheel order, and ends that reached past their axle.

 @Test void theOrderOfTheWheelsDoesNotMatter() {
  // One front tire is flat or smaller: its lowest point is .25 up on the same axle.
  double[] z = d(1.6, 1.6, -1.8, -1.8), bottom = d(0, .25, 0, 0), radius = d(.5, .25, .5, .5);
  var first = ChassisEndTaper.derive(-3, 3, .8, .8, z, bottom, radius);
  int[][] orders = {{1, 0, 2, 3}, {2, 3, 0, 1}, {3, 1, 2, 0}, {0, 2, 1, 3}};
  for (int[] o : orders) assertEquals(first, ChassisEndTaper.derive(-3, 3, .8, .8, pick(z, o), pick(bottom, o), pick(radius, o)));
  assertEquals(.675, first.frontRise(), EPS, "the wheel that needs more decides");
 }
 private static double[] pick(double[] v, int[] order) {
  double[] out = new double[order.length];
  for (int i = 0; i < out.length; i++) out[i] = v[order[i]];
  return out;
 }
 @Test void aVehicleTurnedAroundGetsItsEndsTurnedAround() {
  var c = ChassisEndTaper.derive(-3.4, 2.6, .3, .8, d(2, 1.98, -1.4), d(0, .1, .05), d(.4, .3, .45));
  var m = ChassisEndTaper.derive(-2.6, 3.4, .3, .8, d(1.4, -1.98, -2), d(.05, .1, 0), d(.45, .3, .4));
  assertEquals(c.frontLength(), m.rearLength(), EPS); assertEquals(c.rearLength(), m.frontLength(), EPS);
  assertEquals(c.frontRise(), m.rearRise(), EPS); assertEquals(c.rearRise(), m.frontRise(), EPS);
 }
 @Test void eachEndStopsAtItsOwnAxle() {
  // The rear overhang is .2 and the front one the whole front half.
  var c = ChassisEndTaper.derive(-3, 3, .2, .8, d(0, 0, -2.8, -2.8), d(0, 0, 0, 0), d(.35, .35, .35, .35));
  assertEquals(2.4, c.frontLength(), EPS);
  assertEquals(.2, c.rearLength(), EPS);
  assertEquals(.3, c.rearRise(), EPS, "the tail comes up as steeply as it may");
  assertWholeBetween(ChassisEndTaper.plan(new Vector3d(1, .4, 3), 1000, c), -2.8, .6);
 }
 /** The bottom of the hull is flat, at full depth and without a gap from one Z to the other. */
 private static void assertWholeBetween(ChassisEndTaper.Plan plan, double from, double to) {
  double low = -plan.centralHalfExtents().z, high = plan.centralHalfExtents().z;
  if (plan.filler() != null) {
   var f = plan.filler();
   assertEquals(plan.centralHalfExtents().y, f.halfExtents().y, EPS);
   assertEquals(0, f.localCenter().y, 0);
   double near = f.localCenter().z - f.halfExtents().z, far = f.localCenter().z + f.halfExtents().z;
   if (far <= low + EPS) { assertEquals(low, far, EPS); low = near; } else { assertEquals(high, near, EPS); high = far; }
  }
  assertEquals(from, low, EPS); assertEquals(to, high, EPS);
  double rearStart = Double.NEGATIVE_INFINITY, frontStart = Double.POSITIVE_INFINITY;
  for (var c : plan.rear().bottomFaceCorners()) rearStart = Math.max(rearStart, c.z);
  for (var c : plan.front().bottomFaceCorners()) frontStart = Math.min(frontStart, c.z);
  assertEquals(low, rearStart, 1e-9); assertEquals(high, frontStart, 1e-9);
 }
 @Test void aLongTailBehindTwoRearAxlesKeepsItsHullUpToTheLastOne() {
  // Truck: 9 long, cab over the front axle, tandem rear.
  var c = ChassisEndTaper.derive(-4.5, 4.5, .5, 1.2, d(3.9, 3.9, -1.6, -1.6, -2.7, -2.7), d(0, 0, 0, 0, 0, 0), d(.5, .5, .5, .5, .5, .5));
  assertEquals(.6, c.frontLength(), EPS);
  assertEquals(1.8, c.rearLength(), EPS);
  var plan = ChassisEndTaper.plan(new Vector3d(1.25, .6, 4.5), 8000, c);
  assertWholeBetween(plan, -2.7, 3.9);
  assertEquals("front", plan.besideFiller().label());
 }
 /** A trailer with both axles behind its middle: it rests on them and, let go, on its nose. */
 private static ChassisEndTaper.Config trailer(double rear, double front, double... axles) {
  double[] bottom = new double[axles.length], radius = new double[axles.length];
  java.util.Arrays.fill(radius, .55);
  return ChassisEndTaper.derive(rear, front, .45, 1, axles, bottom, radius);
 }
 @Test void aTrailersTailIsRaisedAndItsNoseStaysWhole() {
  for (var axles : new double[][] {d(.2, .2, -1.45, -1.45), d(-1.45, -1.45, .2, .2), d(-1.2, -1.2)}) {
   var c = trailer(-4, 6, axles);
   double last = java.util.Arrays.stream(axles).min().orElseThrow();
   assertEquals(0, c.frontRise(), EPS);
   assertTrue(c.rearRise() > .3, "tail rise " + c.rearRise());
   assertTrue(c.rearLength() <= last + 4 + EPS, "the taper starts behind the last axle");
   var plan = ChassisEndTaper.plan(new Vector3d(1.25, .5, 5), 3500, c);
   assertWholeBetween(plan, -5 + c.rearLength(), 5 - c.frontLength());
   for (var corner : plan.front().bottomFaceCorners()) assertEquals(-.5, corner.y, 1e-9, "the nose reaches as low as before");
  }
 }
 @Test void aTowedTrailersTailClearsTheFlatWhileItsNoseIsUpARamp() {
  // A truck on a 14 degree ramp holds the nose 12 degrees up; the wheels are still on the flat.
  double tilt = Math.toRadians(12), hang = 4 - 1.45;
  assertTrue(.45 - hang * Math.tan(tilt) < 0, "the square tail would dig in");
  assertTrue(.45 + trailer(-4, 6, .2, .2, -1.45, -1.45).rearRise() - hang * Math.tan(tilt) > 0);
 }
 /** The same trailer while a truck holds its hook, {@code NaN} for let go. */
 private static ChassisEndTaper.Config held(double rear, double front, double hook, double... axles) {
  double[] bottom = new double[axles.length], radius = new double[axles.length];
  java.util.Arrays.fill(radius, .55);
  return ChassisEndTaper.derive(rear, front, .45, 1, axles, bottom, radius, hook);
 }
 @Test void aHeldTrailersNoseIsRaisedAndTheTailStaysAsItWas() {
  double[] axles = d(.2, .2, -1.45, -1.45);
  var free = trailer(-4, 6, axles); var c = held(-4, 6, 6, axles);
  assertTrue(c.frontRise() > .3, "nose rise " + c.frontRise());
  assertEquals(free.rearRise(), c.rearRise(), EPS);
  assertTrue(c.frontLength() <= 6 - .2 + EPS, "the taper starts ahead of the axles");
  assertEquals(free, held(-4, 6, Double.NaN, axles));
 }
 @Test void aLowTrailersNoseClearsTheRoadOnALowHitch() {
  // One axle, a low flat hull, and a hitch .2 lower than the trailer's hook when it stands level.
  var c = ChassisEndTaper.derive(-.6, 2.2, .24, .47, d(-.1, -.1), d(0, 0), d(.4, .4), 2.06);
  double droop = .2 / (2.06 + .1) * (2.2 + .1);
  assertTrue(.24 - droop < .03, "the square nose lies on the road");
  assertTrue(.24 - droop + c.frontRise() > .2, "raised by " + c.frontRise());
 }
 @Test void aHookOnTheTailRaisesTheTail() {
  var c = held(-6, 4, -6, 1.45, 1.45, -.2, -.2);
  assertTrue(c.rearRise() > .3 && c.frontRise() > .3);
 }
 @Test void aHookBetweenTheAxlesChangesNothing() {
  assertEquals(trailer(-4, 6, .2, .2, -1.45, -1.45), held(-4, 6, -.6, .2, .2, -1.45, -1.45));
 }
 @Test void hookedUpAgainByAnotherHookTheEndsAreWorkedOutAgain() {
  // One hook on the nose, one between the axles. Both hold it, but only the first carries the nose.
  double[] axles = d(.2, .2, -1.45, -1.45); double nose = 6, middle = -.6;
  var wheels = java.util.List.of("wheel");
  var byNose = new ChassisEndTaper.Source(wheels, nose); var byMiddle = new ChassisEndTaper.Source(wheels, middle);
  assertNotEquals(byNose, byMiddle);
  assertTrue(ChassisEndTaper.differs(held(-4, 6, nose, axles), held(-4, 6, middle, axles)));
  // Back on the first one, or let go, is a change again and gives the very same ends as before.
  assertNotEquals(byMiddle, new ChassisEndTaper.Source(wheels, nose));
  assertNotEquals(byNose, new ChassisEndTaper.Source(wheels, Double.NaN));
  assertEquals(held(-4, 6, nose, axles), held(-4, 6, nose, axles));
 }
 @Test void theSameHookOrNoneGivesNoReasonToWorkTheEndsOutAgain() {
  assertEquals(new ChassisEndTaper.Source(java.util.List.of("wheel"), 6), new ChassisEndTaper.Source(java.util.List.of("wheel"), 6));
  assertEquals(new ChassisEndTaper.Source(java.util.List.of("wheel"), Double.NaN), new ChassisEndTaper.Source(java.util.List.of("wheel"), Double.NaN));
  assertNotEquals(new ChassisEndTaper.Source(java.util.List.of("wheel"), 6), new ChassisEndTaper.Source(java.util.List.of("other"), 6));
 }
 @Test void aHeldTrailerWithItsAxlesUnderItsMiddleIsWorkedOutToo() {
  double[] z = d(.5, .5, -.6, -.6), bottom = d(0, 0, 0, 0), radius = d(.4, .4, .4, .4);
  assertNull(ChassisEndTaper.derive(-3, 3, .4, .8, z, bottom, radius, Double.NaN));
  var c = ChassisEndTaper.derive(-3, 3, .4, .8, z, bottom, radius, 3);
  assertTrue(c.frontRise() > .3 && c.rearRise() > .3);
 }
 @Test void whatRestsOnItsTailKeepsItsTail() {
  var c = trailer(-6, 4, 1.45, 1.45, -.2, -.2);
  assertEquals(0, c.rearRise(), EPS);
  assertTrue(c.frontRise() > .3);
 }
 @Test void aTrailerWhoseTailEndsAtItsWheelsStaysSquare() {
  assertNull(trailer(-1.4, 7, .2, .2, -1.45, -1.45));
 }
 @Test void aTrailerWithItsAxlesUnderItsMiddleKeepsItsPlainBox() {
  // It may tip onto either end, so neither is touched.
  assertNull(ChassisEndTaper.derive(-3, 3, .4, .8, d(.5, .5, -.6, -.6), d(0, 0, 0, 0), d(.4, .4, .4, .4)));
 }
 @Test void endsOfTheirOwnLengthKeepTheWeightAndBalance() {
  for (double front : d(.2, .6, 1.5, 2.4)) for (double rear : d(.2, .6, 1.5, 2.4)) for (double rise : d(0, .2)) {
   var plan = ChassisEndTaper.plan(new Vector3d(1, .4, 3), 1000, new ChassisEndTaper.Config(front, rear, .25, rise, 0));
   assertEquals(front == rear ? 2 : 3, plan.pieces().size());
   assertEquals(1000, ChassisEndTaper.assemblyMass(plan), 1e-9);
   assertEquals(0, ChassisEndTaper.assemblyCom(plan).length(), 1e-9);
   for (var piece : plan.pieces()) {
    assertTrue(piece.massKg() >= ChassisEndTaper.MIN_PIECE_MASS_KG);
    for (var corner : piece.corners())
     assertTrue(Math.abs(corner.z) <= 3 + 1e-9 && Math.abs(corner.y) <= .4 + 1e-9, piece.label() + " " + corner);
   }
  }
 }
 @Test void noDerivedEndReachesPastItsAxle() {
  for (double half : d(.8, 1.05, 2.2, 3, 6)) for (double height : d(.3, .8, 1.8)) for (double clearance : d(-.2, .1, .4))
   for (double front : d(.02, .1, .4, .8)) for (double rear : d(.02, .1, .4, .8)) {
    var c = ChassisEndTaper.derive(-half, half, clearance, height, d(half * (1 - front), -half * (1 - rear)), d(0, 0), d(.4, .4));
    if (c == null) continue;
    if (c.frontRise() > 0) assertTrue(c.frontLength() <= half * front + EPS);
    if (c.rearRise() > 0) assertTrue(c.rearLength() <= half * rear + EPS);
    assertTrue(c.frontRise() <= ChassisEndTaper.DERIVED_MAX_STEEPNESS * c.frontLength() + EPS);
    ChassisEndTaper.plan(new Vector3d(.5, height / 2, half), 400, c);
   }
 }
}
