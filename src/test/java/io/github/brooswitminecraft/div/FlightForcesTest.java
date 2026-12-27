package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightForcesTest {
 @Test void dynamicPressureScalesWithVelocitySquared() {
  assertEquals(0.5*1.225*100, FlightForces.dynamicPressure(1.225,10), 1e-9);
 }

 @Test void zeroAngleOfAttackHasNoLift() {
  assertEquals(0, FlightForces.liftCoefficient(0, FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE));
 }

 @Test void liftCoefficientGrowsLinearlyBeforeStall() {
  double shallow = FlightForces.liftCoefficient(Math.toRadians(5), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE);
  double steeper = FlightForces.liftCoefficient(Math.toRadians(10), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE);
  assertTrue(steeper > shallow);
  assertEquals(steeper, 2*shallow, 1e-9, "linear region: doubling the angle doubles the coefficient");
 }

 @Test void liftCoefficientIsClampedBeyondStall() {
  double atStall = FlightForces.liftCoefficient(Math.toRadians(15), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE);
  double wayPastStall = FlightForces.liftCoefficient(Math.toRadians(80), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE);
  assertEquals(atStall, wayPastStall, 1e-9, "a hard stall cutoff, not a growing coefficient past the stall angle");
 }

 @Test void liftCoefficientIsAntisymmetric() {
  assertEquals(-FlightForces.liftCoefficient(Math.toRadians(7), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE),
    FlightForces.liftCoefficient(Math.toRadians(-7), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE), 1e-9);
 }

 // MINECRAFT-521: stallAngleDegrees/liftSlope are now caller-supplied (Overrides.Tuning fields),
 // not hardcoded here - a configured vehicle must actually see a different stall cap/slope.

 @Test void configuredStallAngleMovesWhereTheHardCutoffKicksIn() {
  double narrowStall = FlightForces.liftCoefficient(Math.toRadians(10), 5, FlightForces.DEFAULT_LIFT_SLOPE);
  double atFivedegrees = FlightForces.liftCoefficient(Math.toRadians(5), 5, FlightForces.DEFAULT_LIFT_SLOPE);
  assertEquals(atFivedegrees, narrowStall, 1e-9, "a 5deg stall cap clamps a 10deg angle of attack to its 5deg limit");
 }

 @Test void configuredLiftSlopeScalesTheLinearRegion() {
  double doubledSlope = FlightForces.liftCoefficient(Math.toRadians(5), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, 2*FlightForces.DEFAULT_LIFT_SLOPE);
  double defaultSlope = FlightForces.liftCoefficient(Math.toRadians(5), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE);
  assertEquals(2*defaultSlope, doubledSlope, 1e-9, "doubling liftSlope must double the resulting coefficient at the same angle");
 }

 @Test void boundedExtremeStallAngleAndLiftSlopeStayFiniteAndClamped() {
  // Finite/bounded-extreme coverage (ticket's own ask): the max validated stallAngleDegrees (45)
  // and liftSlope (10) must still produce a finite, correctly-clamped result, never NaN/infinite.
  double atCap = FlightForces.liftCoefficient(Math.toRadians(45), 45, 10);
  double pastCap = FlightForces.liftCoefficient(Math.toRadians(90), 45, 10);
  assertTrue(Double.isFinite(atCap) && Double.isFinite(pastCap));
  assertEquals(atCap, pastCap, 1e-9, "still a hard cutoff at the extreme end of the validated range");
 }

 @Test void aWingWithNothingSetLiftsAsInImmersiveVehicles() {
  assertEquals(0, FlightForces.wingLift(0, 15, null, 0));
  assertEquals(1, FlightForces.wingLift(Math.toRadians(5), 15, null, 0), 1e-9, "a third of the way to the stall is half of the most lift");
  assertEquals(2, FlightForces.wingLift(Math.toRadians(15), 15, null, 0), 1e-9);
  assertEquals(2, FlightForces.wingLift(Math.toRadians(80), 15, null, 0), 1e-9, "no more past the stall");
  assertEquals(-1, FlightForces.wingLift(Math.toRadians(-5), 15, null, 0), 1e-9);
  assertEquals(2.1, FlightForces.wingLift(Math.toRadians(15), 15, null, 35), 1e-9, "flaps out lift a little more");
  assertTrue(FlightForces.wingLift(Math.toRadians(5), 15, null, 0) > 1.7 * FlightForces.liftCoefficient(Math.toRadians(5), 15, FlightForces.DEFAULT_LIFT_SLOPE));
 }

 @Test void aSetLiftSlopeCountsExactlyAsItIs() {
  for (double degrees : new double[]{-20, -3, 0, 6, 15, 40}) for (double slope : new double[]{4, FlightForces.DEFAULT_LIFT_SLOPE, 10})
   assertEquals(FlightForces.liftCoefficient(Math.toRadians(degrees), 12, slope), FlightForces.wingLift(Math.toRadians(degrees), 12, slope, 30));
 }

 @Test void aPlaneFastEnoughToFlyWeighsWhatItsWingsAreMadeFor() {
  // 800 kg weigh 8,800 N here and 2,744 N in Immersive Vehicles alone.
  double full=800*11-800*9.8*.35;
  assertEquals(full, FlightForces.weightRelief(800, 11, .35, 2744), 1e-6);
  assertEquals(full, FlightForces.weightRelief(800, 11, .35, 50000), 1e-6, "never more than that");
  assertEquals(full/2, FlightForces.weightRelief(800, 11, .35, 1372), 1e-6, "too slow to stay up: the rest of the weight stays");
 }

 @Test void whatStandsStillOrFallsKeepsItsWholeWeight() {
  assertEquals(0, FlightForces.weightRelief(800, 11, .35, 0));
  assertEquals(0, FlightForces.weightRelief(800, 11, .35, -500));
  assertEquals(0, FlightForces.weightRelief(800, 11, .35, Double.NaN));
  assertEquals(0, FlightForces.weightRelief(800, 11, 0, 500));
  assertEquals(0, FlightForces.weightRelief(800, 1.6, .35, 5000), "never heavier than here, as on a moon");
 }

 @Test void aCessnaRisesOnceItsWingsCarryTheWeightTheyAreMadeFor() {
  // 820 kg, 18 m² of wing, 5 degrees up: that takes 9.4 m/s.
  assertTrue(climbForce(8)<0, "too slow at 8 m/s: "+climbForce(8));
  assertEquals(0, climbForce(9.45), 10);
  assertTrue(climbForce(13)>0, "up at 13 m/s: "+climbForce(13));
 }

 private static double climbForce(double speed) {
  double q=FlightForces.dynamicPressure(1.225, speed)*AircraftThrust.airForceScale(.35);
  double most=FlightForces.aeroForce(FlightForces.wingLift(Math.toRadians(15), 15, null, 0), 18, q);
  double lift=FlightForces.aeroForce(FlightForces.wingLift(Math.toRadians(5), 15, null, 0), 18, q);
  return lift+FlightForces.weightRelief(820, 11, .35, most)-820*11;
 }

 @Test void noWingMeansNoInducedDrag() {
  // Zero/negative aspectRatio (a blimp hull, or a degenerate zero-wing-area config) skips the
  // induced term entirely AND returns the floored native value UNSCALED by
  // parasiticDragMultiplier - oswaldEfficiency/parasiticDragMultiplier are never consulted in
  // this branch, so out-of-normal-range values here (which validate() rejects for a real Tuning
  // but this plain-math method does not itself enforce) must not matter at all.
  assertEquals(0.03, FlightForces.dragCoefficient(1.2,0.03,0,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY), 1e-9);
  assertEquals(0.03, FlightForces.dragCoefficient(1.2,0.03,-5,1.0,0), 1e-9, "a negative aspectRatio must also skip the induced term, not divide by a negative number");
 }

 @Test void higherLiftIncreasesInducedDragWithAWing() {
  double low = FlightForces.dragCoefficient(0.2,0.03,8,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  double high = FlightForces.dragCoefficient(1.0,0.03,8,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  assertTrue(high > low);
 }

 // MINECRAFT-536: parasiticDragMultiplier/oswaldEfficiency are now caller-supplied (Overrides.
 // Tuning fields) rather than a hardcoded 0.8 inside dragCoefficient itself; the existing
 // Math.max(0.02,...) native-floor is also now applied inside this method (review correction:
 // previously applied by the caller, which let a configured multiplier leak into the no-wing
 // branch's result - see the regression below).

 @Test void nativeDragCoefficientIsFlooredAtPointZeroTwo() {
  assertEquals(0.02, FlightForces.dragCoefficient(0,0.0,0,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY), 1e-9, "a native dragCoefficient below the floor must be raised to 0.02");
  assertEquals(0.02, FlightForces.dragCoefficient(0,-1.0,0,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY), 1e-9, "even a negative native dragCoefficient must be floored, not propagated");
  assertEquals(0.05, FlightForces.dragCoefficient(0,0.05,0,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY), 1e-9, "a native dragCoefficient above the floor passes through unchanged");
 }

 @Test void configuredParasiticDragMultiplierDoesNotAffectNoWingVehicles() {
  // Review finding (MINECRAFT-536, PR #31 comment 6900635611): PhysicsBridge.stepFlight used to
  // multiply the floored native parasitic coefficient by parasiticDragMultiplier BEFORE calling
  // this method, so a configured multiplier changed a blimp/no-wing vehicle's parasitic drag too
  // - violating this ticket's fixed-wing-only scope. The multiplier is now applied inside this
  // method itself, strictly behind the aspectRatio>0 gate, so a no-wing result must be identical
  // regardless of how extreme the configured multiplier is.
  double unscaled = FlightForces.dragCoefficient(1.2,0.03,0,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  double withBigMultiplier = FlightForces.dragCoefficient(1.2,0.03,0,5.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  double withSmallMultiplier = FlightForces.dragCoefficient(1.2,0.03,-3,0.1,FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  assertEquals(unscaled, withBigMultiplier, 1e-9, "a blimp/no-wing vehicle's parasitic drag must be completely unaffected by a configured parasiticDragMultiplier");
  assertEquals(unscaled, withSmallMultiplier, 1e-9, "same requirement for a negative aspectRatio and a below-1.0 multiplier");
 }

 @Test void configuredParasiticDragMultiplierScalesTheFlooredParasiticTermOnAWing() {
  // The positive counterpart to the no-wing regression above - a fixed wing (aspectRatio>0)
  // DOES get the multiplier applied, to the FLOORED native value.
  double aspectRatio = 8, nativeDrag = 0.03, liftCoeff = 0; // zero lift isolates the parasitic term alone
  double defaultMultiplier = FlightForces.dragCoefficient(liftCoeff,nativeDrag,aspectRatio,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  double doubledMultiplier = FlightForces.dragCoefficient(liftCoeff,nativeDrag,aspectRatio,2.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  assertEquals(2*defaultMultiplier, doubledMultiplier, 1e-9, "doubling parasiticDragMultiplier must double the parasitic term on an actual wing");
 }

 @Test void configuredOswaldEfficiencyScalesTheInducedTermInversely() {
  // induced = lift^2/(pi*aspectRatio*e) - halving e must double the induced contribution, same
  // "inverse scaling" FlightForces.dragCoefficient's own doc describes.
  double nativeDrag = 0.03, lift = 1.0, aspectRatio = 8;
  double defaultInduced = FlightForces.dragCoefficient(lift,nativeDrag,aspectRatio,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY) - nativeDrag;
  double halvedEfficiencyInduced = FlightForces.dragCoefficient(lift,nativeDrag,aspectRatio,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY/2) - nativeDrag;
  assertEquals(2*defaultInduced, halvedEfficiencyInduced, 1e-9, "halving oswaldEfficiency must double the induced-drag contribution");
 }

 @Test void boundedExtremeOswaldEfficiencyStaysFiniteAndNeverNegative() {
  // Finite/bounded-extreme coverage (ticket's own ask): the validated range's extremes (a tiny
  // strictly-positive efficiency, and the real physical ceiling 1.0) must still produce a
  // finite, non-negative drag coefficient, never NaN/infinite/negative.
  double tinyEfficiency = FlightForces.dragCoefficient(1.0,0.03,8,1.0,0.01);
  double ceilingEfficiency = FlightForces.dragCoefficient(1.0,0.03,8,1.0,1.0);
  assertTrue(Double.isFinite(tinyEfficiency) && tinyEfficiency >= 0.03);
  assertTrue(Double.isFinite(ceilingEfficiency) && ceilingEfficiency >= 0.03);
  assertTrue(tinyEfficiency > ceilingEfficiency, "a smaller oswaldEfficiency produces strictly more induced drag at the same lift/aspect ratio");
 }

 @Test void dragCoefficientNeverGoesBelowTheScaledParasiticFloorRegardlessOfLiftOrEfficiency() {
  // Ticket's own "no negative drag/energy addition" acceptance requirement: the induced term is
  // always lift^2 (never negative) divided by a strictly-positive pi*aspectRatio*efficiency, so
  // the total can never fall below the (floored, multiplier-scaled) parasitic term it is added
  // to, across the entire validated oswaldEfficiency/parasiticDragMultiplier range and an
  // arbitrary lift coefficient (including zero and a sign-flipped value, since lift is squared).
  double nativeDrag = 0.04;
  for (double lift : new double[]{0, 0.5, -0.5, 2.0, -2.0}) {
   for (double efficiency : new double[]{0.01, 0.5, 0.8, 1.0}) {
    for (double multiplier : new double[]{0.01, 0.5, 1.0, 5.0}) {
     double scaledParasitic = Math.max(0.02, nativeDrag) * multiplier;
     double result = FlightForces.dragCoefficient(lift,nativeDrag,8,multiplier,efficiency);
     assertTrue(Double.isFinite(result) && result >= scaledParasitic,
       "dragCoefficient(" + lift + "," + nativeDrag + ",8," + multiplier + "," + efficiency + ") must never drop below the scaled parasitic floor");
    }
   }
  }
 }

 // MINECRAFT-542: fixedWingAngularDampingCoefficient is gated the same "fixed-wing only, never a
 // blimp/no-wing vehicle" way parasiticDragMultiplier/oswaldEfficiency are above (MINECRAFT-536) -
 // on BOTH aspectRatio<=0 AND the authoritative isBlimp classification (review correction: a
 // blimp definition can itself carry a positive wingArea/wingSpan, which would otherwise give a
 // positive aspect ratio despite the vehicle being a blimp).

 @Test void gatedFixedWingAngularDampingCoefficientIsZeroForANoWingVehicle() {
  // A no-wing, non-blimp vehicle (aspectRatio<=0) must see exactly 0 regardless of the
  // configured coefficient.
  assertEquals(0.0, FlightForces.gatedFixedWingAngularDampingCoefficient(0, false, 4.0));
  assertEquals(0.0, FlightForces.gatedFixedWingAngularDampingCoefficient(-5, false, 4.0), "a negative aspectRatio must also gate off, not pass the coefficient through");
  assertEquals(0.0, FlightForces.gatedFixedWingAngularDampingCoefficient(0, false, FlightForces.MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT), "even the maximum configured coefficient must be fully gated off for a no-wing vehicle");
 }

 @Test void gatedFixedWingAngularDampingCoefficientIsZeroForABlimpEvenWithPositiveWingGeometry() {
  // Review correction: a blimp (isBlimp=true) must see exactly 0 regardless of the configured
  // coefficient EVEN WHEN it carries a positive wingArea/wingSpan (e.g. stabilizer fins, or a
  // copied/mistaken config) that would otherwise give a positive aspect ratio - the authoritative
  // isBlimp classification must win, not merely the aspect-ratio check alone.
  assertEquals(0.0, FlightForces.gatedFixedWingAngularDampingCoefficient(8, true, 4.0), "a blimp with a positive aspect ratio must still be fully gated off");
  assertEquals(0.0, FlightForces.gatedFixedWingAngularDampingCoefficient(8, true, FlightForces.MAX_FIXED_WING_ANGULAR_DAMPING_COEFFICIENT), "even the maximum configured coefficient must be fully gated off for a blimp with a positive aspect ratio");
  assertEquals(0.0, FlightForces.gatedFixedWingAngularDampingCoefficient(0, true, 4.0), "a blimp with no wing geometry at all must also be fully gated off (both conditions agree)");
 }

 @Test void gatedFixedWingAngularDampingCoefficientPassesThroughUnchangedForAnActualNonBlimpWing() {
  assertEquals(4.0, FlightForces.gatedFixedWingAngularDampingCoefficient(8, false, 4.0), "a non-blimp positive aspectRatio (a real wing) must pass the configured coefficient through unchanged");
  assertEquals(0.0, FlightForces.gatedFixedWingAngularDampingCoefficient(8, false, 0.0), "the off/unconfigured 0.0 value must also pass through unchanged on an actual wing");
 }

 @Test void dragForceScalesQuadraticallyWithAirspeedAtAFixedCoefficient() {
  // Ticket's own "quadratic speed drag" acceptance requirement: aeroForce composed with
  // dynamicPressure (q = 1/2*rho*v^2) at a fixed, speed-independent drag coefficient must scale
  // as v^2, not linearly - doubling airspeed must quadruple the resulting drag force.
  double coeff = FlightForces.dragCoefficient(0.3,0.03,8,1.0,FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  double area = 3.0, airDensity = 1.225;
  double dragAt10 = FlightForces.aeroForce(coeff, area, FlightForces.dynamicPressure(airDensity,10));
  double dragAt20 = FlightForces.aeroForce(coeff, area, FlightForces.dynamicPressure(airDensity,20));
  assertEquals(4*dragAt10, dragAt20, 1e-9, "doubling airspeed must quadruple drag force (quadratic in speed)");
 }

 @Test void boundedProductionAircraftDragStaysFiniteAndSane() {
  // Ticket's own "bounded production aircraft probe" acceptance requirement: a representative
  // real-aircraft wing (10m span / 18m^2 area, matching FlightRotorRuntimeFixtureProbe's own
  // FW_WING_SPAN/FW_WING_AREA fixture constants - aspect ratio span^2/area ~= 5.56) at a
  // moderate, pre-stall angle of attack, with every drag-tuning field at its documented default,
  // must produce a finite, strictly-positive, boundedly-small drag coefficient - not an absurd
  // or degenerate number from a realistic production configuration.
  double wingSpan = 10.0, wingArea = 18.0;
  double aspectRatio = (wingSpan*wingSpan)/wingArea;
  double liftCoeff = FlightForces.liftCoefficient(Math.toRadians(5), FlightForces.DEFAULT_STALL_ANGLE_DEGREES, FlightForces.DEFAULT_LIFT_SLOPE);
  double nativeDrag = 0.04; // FlightRotorRuntimeFixtureProbe's own FW_DRAG_COEFF
  double dragCoeff = FlightForces.dragCoefficient(liftCoeff, nativeDrag, aspectRatio, 1.0, FlightForces.DEFAULT_OSWALD_EFFICIENCY);
  assertTrue(Double.isFinite(dragCoeff) && dragCoeff > 0, "a production-representative fixed-wing drag coefficient must be finite and positive");
  assertTrue(dragCoeff < 1.0, "a moderate pre-stall angle of attack on a realistic wing must not produce an absurdly large drag coefficient");
 }

 @Test void aeroForceScalesWithCoefficientAreaAndPressure() {
  assertEquals(1.2*20*50, FlightForces.aeroForce(1.2,20,50), 1e-9);
 }

 @Test void controlSurfaceForceIsZeroAtZeroDeflection() {
  assertEquals(0, FlightForces.controlSurfaceForce(0,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE));
 }

 @Test void controlSurfaceForceFlipsSignWithDeflection() {
  assertEquals(-FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE),
    FlightForces.controlSurfaceForce(-0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE), 1e-9);
 }

 // MINECRAFT-521: controlSurfaceSlope is now independently tunable from the wing's own liftSlope.

 @Test void configuredControlSurfaceSlopeScalesAuthorityIndependentlyOfLiftSlope() {
  double doubledAuthority = FlightForces.controlSurfaceForce(0.1,5,50,2*FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE);
  double defaultAuthority = FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE);
  assertEquals(2*defaultAuthority, doubledAuthority, 1e-9, "doubling controlSurfaceSlope must double control-surface force");
 }

 @Test void boundedExtremeControlSurfaceSlopeStaysFinite() {
  double atCap = FlightForces.controlSurfaceForce(0.1,5,50,10);
  assertTrue(Double.isFinite(atCap) && atCap > 0);
 }

 // MINECRAFT-541: independent per-axis control authority - the 5-arg overload with an explicit
 // operator-configured authorityScale, same "explicit authority-multiplier overload" shape as
 // RotorForces.cyclicTorque/yawTorque's own authorityScale overload.

 @Test void controlSurfaceForceWithUnitScaleMatchesTheUnscaledOverload() {
  assertEquals(
    FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE),
    FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,1.0), 1e-9);
 }

 @Test void controlSurfaceForceScalesLinearlyWithAuthorityScale() {
  double base = FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,1.0);
  assertEquals(2*base, FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,2.0), 1e-6);
  assertEquals(0.5*base, FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,0.5), 1e-6);
 }

 @Test void controlSurfaceForceAuthorityScaleIsIndependentOfControlSurfaceSlope() {
  // Ticket acceptance: "changing one axis does not scale the others" - the authority scale and
  // the shared controlSurfaceSlope are independent multiplicative factors, so doubling one must
  // not interact with (double, cancel, or otherwise depend on) the other's own value.
  double doubledSlopeOnly = FlightForces.controlSurfaceForce(0.1,5,50,2*FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,1.0);
  double doubledScaleOnly = FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,2.0);
  double base = FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,1.0);
  assertEquals(2*base, doubledSlopeOnly, 1e-6);
  assertEquals(2*base, doubledScaleOnly, 1e-6);
  double both = FlightForces.controlSurfaceForce(0.1,5,50,2*FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,2.0);
  assertEquals(4*base, both, 1e-6, "the two multipliers must compose, neither overriding the other");
 }

 @Test void controlSurfaceForceAuthorityScaleAtExtremeStaysFinite() {
  double atCap = FlightForces.controlSurfaceForce(0.1,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,5.0);
  assertTrue(Double.isFinite(atCap) && atCap > 0);
 }

 // Review correction (comment 54143): the ticket's own "test zero/unit/extreme valid values"
 // acceptance means an authorityScale of exactly 0.0 itself, not merely zero deflection at a
 // nonzero scale - 0.0 is explicitly valid (Overrides.validate's bound is now [0,5], not (0,5]),
 // and must actually zero the resulting force even with a real, nonzero deflection.

 @Test void controlSurfaceForceIsZeroAtZeroAuthorityScaleEvenWithNonzeroDeflection() {
  assertEquals(0, FlightForces.controlSurfaceForce(0.2,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,0.0), 1e-9,
    "an authorityScale of exactly 0.0 must zero out this axis's force even with a real deflection, the documented way to fully disable just one axis");
 }

 @Test void controlSurfaceForceIsZeroAtZeroDeflectionRegardlessOfAuthorityScale() {
  assertEquals(0, FlightForces.controlSurfaceForce(0,5,50,FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE,3.0));
 }

 // Review kickback correction (comment 54361): aileron/elevator/rudderAuthorityScale must be
 // gated the exact same "fixed-wing only, never a blimp" way MINECRAFT-542's own
 // gatedFixedWingAngularDampingCoefficient already gates its field - a blimp that happens to
 // carry nonzero control-surface geometry and a non-unit configured/inherited scale must still
 // see exactly the unscaled (1.0) torque, never the configured scale applied.

 @Test void gatedControlAuthorityScaleIsOneForABlimpRegardlessOfTheConfiguredScale() {
  assertEquals(1.0, FlightForces.gatedControlAuthorityScale(true, 4.0), "a blimp must always get the 1.0 no-op regardless of the configured scale");
  assertEquals(1.0, FlightForces.gatedControlAuthorityScale(true, 0.0), "even an explicit 0.0 configured scale must be gated to the 1.0 no-op for a blimp");
  assertEquals(1.0, FlightForces.gatedControlAuthorityScale(true, 5.0), "even the maximum configured scale must be gated to the 1.0 no-op for a blimp");
 }

 @Test void gatedControlAuthorityScalePassesThroughUnchangedForAnActualNonBlimpWing() {
  assertEquals(4.0, FlightForces.gatedControlAuthorityScale(false, 4.0), "a non-blimp fixed wing must pass the configured scale through unchanged");
  assertEquals(0.0, FlightForces.gatedControlAuthorityScale(false, 0.0), "the explicit 0.0 (disable this axis) value must also pass through unchanged on an actual wing");
 }

 @Test void productionPathRegressionBlimpWithPositiveControlSurfaceGeometryAndNonUnitScaleSeesUnchangedTorque() {
  // The actual production-path regression the review kickback required: a blimp with POSITIVE
  // control-surface geometry (e.g. stabilizer fins with a real aileronArea) and a non-unit
  // configured/inherited aileronAuthorityScale must still produce EXACTLY the same torque a
  // non-blimp fixed wing would get at the documented 1.0 no-op scale - proving the gate, not
  // merely the gate function's return value in isolation, actually reaches the real production
  // controlSurfaceForce call this ticket added.
  double deflection = 0.15, area = 3.0, dynamicPressure = 400.0, controlSurfaceSlope = FlightForces.DEFAULT_CONTROL_SURFACE_SLOPE;
  double configuredNonUnitScale = 2.5;
  double blimpEffectiveScale = FlightForces.gatedControlAuthorityScale(true, configuredNonUnitScale);
  double blimpForce = FlightForces.controlSurfaceForce(deflection, area, dynamicPressure, controlSurfaceSlope, blimpEffectiveScale);
  double unscaledBaselineForce = FlightForces.controlSurfaceForce(deflection, area, dynamicPressure, controlSurfaceSlope, 1.0);
  assertEquals(unscaledBaselineForce, blimpForce, 1e-9, "a blimp with positive control-surface geometry and a non-unit configured scale must still see exactly the unscaled baseline torque");
  double unguardedScaledForce = FlightForces.controlSurfaceForce(deflection, area, dynamicPressure, controlSurfaceSlope, configuredNonUnitScale);
  assertNotEquals(unguardedScaledForce, blimpForce, 1e-9, "sanity check: the configured non-unit scale must actually differ from 1.0's effect, so this regression is not vacuous");
 }

 @Test void thrustIsZeroAtZeroThrottle() {
  assertEquals(0, FlightForces.thrust(0,10000));
 }

 @Test void thrustScalesLinearlyWithThrottle() {
  assertEquals(5000, FlightForces.thrust(0.5,10000), 1e-9);
 }

 @Test void ballastVolumeUnconfiguredMeansNoBuoyancyAtAll() {
  // Review finding (round 2): gravity suppression in pinned IV source is keyed to whether
  // ballastVolume is configured/active (ballastVolumeVar > 0), not to gravityFactor - whose own
  // runtime default actually resolves to full gravity (1) when a pack leaves it unset. Seam case
  // (a) from review: an isBlimp vehicle with ballastVolume=0 must get ordinary gravity, i.e. no
  // buoyant force from this method at all, regardless of ballastControl.
  assertEquals(0, FlightForces.blimpBuoyancy(1000,9.81,0,0));
  assertEquals(0, FlightForces.blimpBuoyancy(1000,9.81,0,1));
 }

 @Test void ballastVolumeActiveGivesFullNeutralBuoyancyRegardlessOfGravityFactor() {
  // Seam case (b) from review: ballastVolume>0 (ballast active) must net full weight back as
  // lift (centered ballast control), independent of any gravityFactor value - this method takes
  // no gravityFactor parameter at all, so there is nothing for a pack's explicit gravityFactor=1
  // (or any other value) to wrongly suppress; IV's own gravity suppression doesn't key off it
  // either, per the pinned source the review cited.
  double mass = 1000, gravity = 9.81;
  assertEquals(mass*gravity, FlightForces.blimpBuoyancy(mass,gravity,1,0), 1e-9);
  // IV's documented ballastVolume magnitude (emptyMass/1000) is just "nonzero" to this method -
  // the literal number must not matter, only activation.
  assertEquals(mass*gravity, FlightForces.blimpBuoyancy(mass,gravity,1.0,0), 1e-9);
 }

 @Test void representativeBlimpNetsNearZeroVerticalForceAtNeutralBallast() {
  // The integration-level seam the first review round asked for: a representative mass/ballast
  // combination (1,000 kg blimp, active ballastVolume, centered ballast control) must leave
  // buoyancy exactly matching Sable's own gravity pull on that mass - not off by three orders of
  // magnitude the way the original rho*V*g-on-ballastVolume calculation was.
  double mass = 1000, gravity = 9.81;
  double buoyant = FlightForces.blimpBuoyancy(mass,gravity,1,0);
  double sableGravityPull = mass*gravity;
  assertEquals(sableGravityPull, buoyant, 1e-9, "centered ballast control: exactly neutral");
 }

 @Test void blimpBuoyancyIncludesBallastTrim() {
  double mass = 1000, gravity = 9.81;
  assertEquals(mass*gravity + mass*gravity*0.1, FlightForces.blimpBuoyancy(mass,gravity,1,1), 1e-9);
 }

 @Test void ballastTrimIsZeroAtCenteredControl() {
  assertEquals(0, FlightForces.ballastTrim(1000,9.81,0));
 }

 @Test void ballastTrimIsASmallFractionOfWeightAtFullControl() {
  double mass = 1000, gravity = 9.81;
  double fullRelease = FlightForces.ballastTrim(mass,gravity,1);
  assertEquals(mass*gravity*0.1, fullRelease, 1e-9);
  assertTrue(fullRelease < mass*gravity, "trim must stay a fraction of weight, not overwhelm it");
 }

 @Test void ballastTrimFlipsSignWithControlDirection() {
  assertEquals(-FlightForces.ballastTrim(1000,9.81,0.6), FlightForces.ballastTrim(1000,9.81,-0.6), 1e-9);
 }

 @Test void ballastTrimClampsBeyondFullControl() {
  assertEquals(FlightForces.ballastTrim(1000,9.81,1), FlightForces.ballastTrim(1000,9.81,5), 1e-9);
 }
}
