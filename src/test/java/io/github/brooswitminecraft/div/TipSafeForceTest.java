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
 private static double astride(double limit, double way, double angle) {
  return TipSafeForce.astride(limit, 350, GRAVITY, new double[]{.66, .66, -.65, -.65}, new double[]{-.84, -.84, -.84, -.84}, way, angle, 0);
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
 @Test void astrideTheFootOfARampLessTipsIt() {
  double weight = 350 * GRAVITY, limit = limit(350, .66, .65, .84), leans = Math.atan(.65 / .84);
  assertEquals(limit, astride(limit, 1, 0), 0);
  assertEquals(limit, astride(limit, 1, -.3), 0);
  // Tilted back by 20 degrees, a third of its weight tips it, where on the flat it takes three quarters.
  assertEquals(.65 * weight * Math.tan(leans - Math.toRadians(20)), astride(limit, 1, Math.toRadians(20)), 1e-9);
  double last = limit;
  for (double angle = .02; angle < 1.5; angle += .02) {
   double now = astride(limit, 1, angle);
   assertTrue(now < last || now == 0 && last == 0, "at " + angle);
   last = now;
  }
  assertEquals(0, last);
  // In reverse the front axle, a little further off, is the one it would tip over.
  assertTrue(astride(limit, -1, .3) > astride(limit, 1, .3));
 }
 @Test void anOrdinaryCarKeepsTheClimbingForceAstrideASteepFoot() {
  double weight = 1450 * GRAVITY;
  double[] along = {1.4, 1.4, -1.4, -1.4}, below = {-.8, -.8, -.8, -.8};
  double limit = TipSafeForce.limit(1450, GRAVITY, along, below);
  assertTrue(TipSafeForce.astride(limit, 1450, GRAVITY, along, below, 1, Math.atan(.5), 0) > .4 * weight);
 }
 @Test void whatHoldsItOnTheSlopeStays() {
  double[] along = {.66, -.65}, below = {-.84, -.84};
  assertEquals(900, TipSafeForce.astride(2000, 350, GRAVITY, along, below, 1, .6, 900), 1e-9);
  assertEquals(2000, TipSafeForce.astride(2000, 350, GRAVITY, along, below, 1, .6, 9000), 0);
  assertEquals(0, TipSafeForce.astride(2000, 350, GRAVITY, along, below, 1, 1.2, -900), 0);
 }
 @Test void noTippingLimitStaysNoneAstride() {
  assertEquals(Double.POSITIVE_INFINITY, astride(Double.POSITIVE_INFINITY, 1, .3));
  assertEquals(2000, astride(2000, 0, .3));
 }
}
