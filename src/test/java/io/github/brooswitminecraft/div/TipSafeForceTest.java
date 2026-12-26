package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** The quad numbers are the official content pack's own, read off a running vehicle. */
class TipSafeForceTest {
 private static final double GRAVITY = 11, DRIVE = 8000, BRAKE = 12000;
 private static final double QUAD_HEIGHT = .8036;
 private static double limit(double mass, double front, double rear, double height) {
  return TipSafeForce.limit(mass, GRAVITY, new double[]{front, front, -rear, -rear}, new double[]{-height, -height, -height, -height});
 }
 @AfterEach void clearConfig() { Overrides.setForTest(Map.of(), Map.of(), Map.of()); }

 @Test void quadStaysClearOfTippingEitherWay() {
  double limit = limit(450, .625, .6875, QUAD_HEIGHT);
  assertEquals(2502, limit, 1);
  double rearsUpAt = 450 * GRAVITY * .6875 / QUAD_HEIGHT, nosesOverAt = 450 * GRAVITY * .625 / QUAD_HEIGHT;
  assertTrue(DRIVE > rearsUpAt && BRAKE > nosesOverAt, "the plain defaults are what tipped it");
  assertTrue(limit < .7 * rearsUpAt && limit < .7 * nosesOverAt);
 }
 @Test void ordinaryAndHeavyVehiclesKeepBothDefaults() {
  for (double limit : new double[]{limit(1450, 1.4, 1.4, .8), limit(3000, 1.6, 1.8, 1.2), limit(9000, 2.5, 2.5, 1.6)}) {
   assertEquals(DRIVE, PhysicsBridge.groundForce(null, DRIVE, limit));
   assertEquals(BRAKE, PhysicsBridge.groundForce(null, BRAKE, limit));
  }
 }
 @Test void followsWeightAndGravity() {
  double one = limit(450, .625, .6875, QUAD_HEIGHT);
  assertEquals(2 * one, limit(900, .625, .6875, QUAD_HEIGHT), 1e-9);
  assertEquals(one / 2, TipSafeForce.limit(450, GRAVITY / 2, new double[]{.625, -.6875}, new double[]{-QUAD_HEIGHT, -QUAD_HEIGHT}), 1e-9);
 }
 @Test void neverAboveTheMarginHoweverShortOrTallTheVehicle() {
  // The center of mass almost over the front axle: 1% of the weight tips it, so the limit is .65%.
  assertEquals(1000 * GRAVITY * .0065, limit(1000, .01, 2, 1), 1e-9);
  for (double front : new double[]{.001, .01, .1, .3, 1, 3})
   for (double rear : new double[]{.001, .01, .1, .3, 1, 3})
    for (double height : new double[]{.1, .5, 1, 3, 10}) {
     double tipsAt = 1000 * GRAVITY * Math.min(front, rear) / height;
     double limit = limit(1000, front, rear, height);
     assertTrue(limit > 0 && limit <= TipSafeForce.MARGIN * tipsAt * (1 + 1e-12), front + "/" + rear + "/" + height + ": " + limit + " of " + tipsAt);
    }
 }
 @Test void noLimitWithoutWheelsOnBothSidesOfTheCenter() {
  assertEquals(Double.POSITIVE_INFINITY, TipSafeForce.limit(450, GRAVITY, new double[0], new double[0]));
  assertEquals(Double.POSITIVE_INFINITY, limit(450, 0, 0, .8));
  assertEquals(Double.POSITIVE_INFINITY, limit(450, 1, -.5, .8));
  assertEquals(Double.POSITIVE_INFINITY, limit(450, 1, 1, 0));
  assertEquals(Double.POSITIVE_INFINITY, limit(450, Double.NaN, 1, .8));
 }
 private static double towing(TipSafeForce.Trailer... trailers) {
  return TipSafeForce.limit(8150, GRAVITY, new double[]{2, -1}, new double[]{-2, -2}, java.util.List.of(trailers));
 }
 @Test void aTruckMayPullHarderWithItsTrailerThanAlone() {
  double alone = towing();
  assertEquals(8150 * GRAVITY * .65 * .5, alone, 1e-6);
  // Ten tonnes on a hitch over the rear wheels and lower than the truck's center of mass, a third of it on the hitch.
  double with = towing(new TipSafeForce.Trailer(10000, 3300, -1, -1));
  assertEquals(GRAVITY * .65 * 8150 * 18150 / (8150 * 2 + 10000 * 1), with, 1e-6);
  assertTrue(with > alone);
  // Ahead of the rear wheels, that weight also holds the front down.
  assertTrue(towing(new TipSafeForce.Trailer(10000, 3300, -.5, -1)) > with);
 }
 @Test void aHeavyTongueBehindTheRearWheelsLiftsTheFrontAndTakesPullAway() {
  double alone = towing(), light = towing(new TipSafeForce.Trailer(10000, 1000, -4, 0));
  double heavy = towing(new TipSafeForce.Trailer(10000, 1800, -4, 0));
  assertTrue(light > heavy, "more weight on the same hitch leaves less");
  assertTrue(heavy < alone, "the truck may pull less than without the trailer: " + heavy + " of " + alone);
  assertTrue(heavy > TipSafeForce.LEAST_TOWING * alone, "and that is the calculation, not the floor");
  // Higher up than the truck's own center, the same trailer tips it sooner still.
  assertTrue(towing(new TipSafeForce.Trailer(10000, 1800, -4, 1)) < heavy);
 }
 @Test void aTrailerThatLiftsTheFrontByItselfStillLeavesAPairThatMoves() {
  double alone = towing();
  assertEquals(TipSafeForce.LEAST_TOWING * alone, towing(new TipSafeForce.Trailer(20000, 9000, -4, 1)), 1e-6);
 }
 @Test void badNumbersChangeNothing() {
  double alone = towing();
  assertEquals(alone, towing(new TipSafeForce.Trailer(Double.NaN, 1, 0, 0)));
  assertEquals(alone, towing(new TipSafeForce.Trailer(1000, 100, 0, -500)));
 }
 @Test void theMarginIsForWhatComesOnTopOfHoldingStillOnASlope() {
  // UNU's truck with ten tonnes behind it, halfway up a 1-in-4 ramp: the slope takes 39.5 kN of
  // the 56 kN that would tip it, and 36.4 kN rolled back down.
  double limit = 36419, tipsAt = limit / .65, pull = 39500, onSlope = TipSafeForce.onSlope(limit, pull);
  assertEquals(1.25 * pull, onSlope, 1e-6);
  assertTrue(onSlope < pull + .65 * (tipsAt - pull), "the margin still counts on top of the pull");
  assertEquals(50000 + .65 * (tipsAt - 50000), TipSafeForce.onSlope(limit, 50000), 1e-6);
  assertEquals(limit, TipSafeForce.onSlope(limit, 0), "flat");
  assertEquals(limit, TipSafeForce.onSlope(limit, -5000), "downhill");
  assertEquals(limit, TipSafeForce.onSlope(limit, Double.NaN));
  assertEquals(tipsAt, TipSafeForce.onSlope(limit, 9e9), 1e-6, "never more than tips it");
  assertEquals(Double.POSITIVE_INFINITY, TipSafeForce.onSlope(Double.POSITIVE_INFINITY, 5000));
 }
 @Test void aVehicleThatGetsUpTheSlopeAnywayKeepsItsLimit() {
  // A 450 kg quad on the same ramp: its 2.4 kN are twice what the slope takes.
  assertEquals(2402, TipSafeForce.onSlope(2402, 1190));
  assertEquals(2402, TipSafeForce.onSlope(2402, 2402 / 1.25), 1e-9);
 }
 @Test void theHitchCarriesWhatTheTrailersWheelsDont() {
  assertEquals(2500, TipSafeForce.onHitch(10000, new double[]{-1, -1}, 3), 1e-9);
  assertEquals(2500, TipSafeForce.onHitch(10000, new double[]{.5, 1.5}, -3), 1e-9);
  assertEquals(0, TipSafeForce.onHitch(10000, new double[]{-3, 3}, 5), "stands on its own four wheels");
  assertEquals(0, TipSafeForce.onHitch(10000, new double[0], 5));
 }
 @Test void aConfiguredForceIsUsedAsWrittenEvenWhenItEqualsTheDefault() {
  assertEquals(DRIVE, PhysicsBridge.groundForce(DRIVE, DRIVE, 2500));
  assertEquals(500, PhysicsBridge.groundForce(500.0, 500, 2500));
  assertEquals(2500, PhysicsBridge.groundForce(null, DRIVE, 2500));
 }
 @Test void aTemplateCountsAsConfiguredAndOtherSettingsDoNot() {
  var template = new Overrides.Tuning();
  template.driveForce = DRIVE;
  var viaTemplate = new Overrides.Tuning();
  viaTemplate.extendsTemplate = "strong";
  var otherSettings = new Overrides.Tuning();
  otherSettings.friction = .9;
  Overrides.setForTest(Map.of("strong", template), Map.of("pack:a", viaTemplate, "pack:b", otherSettings), Map.of());
  assertEquals(DRIVE, Overrides.effective(Overrides.get("pack:a")).driveForce);
  assertNull(Overrides.effective(Overrides.get("pack:a")).brakeForce);
  assertNull(Overrides.effective(Overrides.get("pack:b")).driveForce);
 }
 @Test void anEnginePartForceStillWinsOverTheLimit() {
  var engine = new Overrides.Tuning();
  engine.driveForce = 9000.0;
  Overrides.setForTest(Map.of(), Map.of(), Map.of("pack:engine", engine));
  assertEquals(9000, PhysicsBridge.enginePartDriveForce("pack:engine", PhysicsBridge.groundForce(null, DRIVE, 2500)));
 }
 @Test void theTuningCommandSaysTheDefaultsCanBeLowered() {
  var lines = TuningProvenance.render("vehicle pack:quad", TuningProvenance.explainVehicle("pack:quad"));
  assertEquals(2, lines.stream().filter(l -> l.contains("lowered for a vehicle it would tip over")).count());
  var configured = new Overrides.Tuning();
  configured.driveForce = DRIVE;
  configured.brakeForce = BRAKE;
  Overrides.setForTest(Map.of(), Map.of("pack:quad", configured), Map.of());
  lines = TuningProvenance.render("vehicle pack:quad", TuningProvenance.explainVehicle("pack:quad"));
  assertTrue(lines.stream().noneMatch(l -> l.contains("lowered for a vehicle it would tip over")));
 }

 /** The official quad's numbers in a full-lock reverse turn: level, it tips at 3846 N along itself. */
 private static final double QUAD = 2500, QUAD_TIPS = QUAD / TipSafeForce.MARGIN, QUAD_WEIGHT = 450 * 11;
 private static double quad(double driven, double side, double noseUpDegrees) {
  return TipSafeForce.sideShares(driven, new double[]{side}, QUAD, QUAD_WEIGHT, Math.toRadians(noseUpDegrees))[0];
 }
 @Test void aTurnedWheelNeverBringsTheForceAlongTheVehiclePastWhatItCanTake() {
  assertEquals(1, quad(-750, -1500, 0));
  double share = quad(-750, -3700, 0);
  assertEquals(.8 * QUAD_TIPS, 750 + 3700 * share, 1e-9);
  assertEquals(share, quad(750, 3700, 0), 1e-12, "the same forward and in reverse");
 }
 private static double along(double[] side, double[] shares) {
  double sum = 0;
  for (int i = 0; i < side.length; i++) sum += side[i] * shares[i];
  return sum;
 }
 /** The review's example: 4000 N one way and 300 N the other, with 750 N of drive. */
 @Test void wheelsThatPushAgainstEachOtherStillComeOutAtTheLimitTogether() {
  double room = .8 * QUAD_TIPS - 750;
  for (double against : new double[]{0, -300, -1500, -2500}) for (int way : new int[]{1, -1}) {
   double[] side = {way * (4000 - against), way * against, 0, way * 1000.};
   double[] shares = TipSafeForce.sideShares(way * 750, side, QUAD, QUAD_WEIGHT, 0);
   assertEquals(way * room, along(side, shares), 1e-9, "against " + against);
   assertEquals(1, shares[1], "the one that holds keeps its grip");
   assertEquals(shares[0], shares[3], 1e-12);
   assertTrue(shares[0] > 0 && shares[0] < 1);
  }
  double[] review = {4000, -300};
  assertEquals((room + 300) / 4000, TipSafeForce.sideShares(750, review, QUAD, QUAD_WEIGHT, 0)[0], 1e-12);
 }
 @Test void itNeverTurnsTheirSumAround() {
  double[] side = {3000, -2900, 2500};
  for (double lean = 0; lean < 1.5; lean += .1) assertTrue(along(side, TipSafeForce.sideShares(3000, side, QUAD, QUAD_WEIGHT, lean)) >= -1e-9);
 }
 @Test void aSmallSumOfLargeForcesIsLeftAlone() {
  assertArrayEquals(new double[]{1, 1}, TipSafeForce.sideShares(200, new double[]{6000, -5500}, QUAD, QUAD_WEIGHT, 0));
 }
 @Test void sideForceAgainstTheDriveHasMoreRoom() {
  assertEquals(1, quad(1000, -3700, 0));
  assertTrue(quad(-750, 9000, 0) > quad(750, 9000, 0));
 }
 @Test void theWheelsStillSteerAtFullThrottle() {
  assertEquals(.15 * QUAD_TIPS, 3700 * quad(QUAD, 3700, 0), 1e-9);
  assertEquals(.15 * QUAD_TIPS, 3700 * quad(9000, 3700, 0), 1e-9, "with a stronger drive of one's own too");
 }
 // Pushed backwards it goes over its front wheels: the further its nose is down, the less that takes.
 @Test void alreadyLeaningItTakesLess() {
  double before = quad(-600, -3700, 0);
  for (int down = 4; down <= 36; down += 4) {
   double share = quad(-600, -3700, -down);
   assertTrue(share < before, "at " + down);
   before = share;
  }
  assertEquals(0, quad(-600, -3700, -40), "its center of mass is past its front wheels");
  assertEquals(quad(-600, -3700, 0), quad(-600, -3700, 17), "nose up, only its rear wheels come down");
  assertEquals(quad(-600, -3700, -17), quad(600, 3700, 17), 1e-12, "the same the other way round");
 }
 /** The moments about the front contact: the push that is left tips the leaning quad exactly. */
 @Test void whatIsLeftJustTipsIt() {
  double reach = .777, height = .9;
  for (double lean : new double[]{.05, .15, .3, .6}) {
   double ahead = reach * height * Math.cos(lean) - height * Math.sin(lean), up = height * Math.cos(lean) + reach * height * Math.sin(lean);
   assertEquals(ahead / up, reach * TipSafeForce.left(reach, lean), 1e-12);
  }
  assertEquals(0, TipSafeForce.left(reach, 1.5));
  assertEquals(0, TipSafeForce.left(reach, 3));
 }
 @Test void anOrdinaryCarKeepsAllItsGrip() {
  // 1500 kg, 2.6 m between the axles, centre of mass .55 m up: both front tires at full grip and full lock.
  double weight = 1500 * 11, car = TipSafeForce.limit(1500, 11, new double[]{1.3, -1.3}, new double[]{-.55, -.55});
  for (double lean : new double[]{-.05, 0, .05}) {
   assertArrayEquals(new double[]{1}, TipSafeForce.sideShares(8000, new double[]{weight * .7}, car, weight, lean));
   assertArrayEquals(new double[]{1}, TipSafeForce.sideShares(0, new double[]{0}, car, weight, lean));
   assertArrayEquals(new double[]{1}, TipSafeForce.sideShares(500, new double[]{5000}, Double.POSITIVE_INFINITY, weight, lean));
  }
 }
}
