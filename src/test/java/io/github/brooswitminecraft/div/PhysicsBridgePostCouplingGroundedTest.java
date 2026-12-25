package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-629 review: {@code stepGround}'s anti-roll pass ({@link PhysicsBridge#postCouplingContacts})
 * must reapply the extra-reach grounded check after load is redistributed. Runs the same caller
 * path stepGround uses: the per-wheel rates and load shares from the real calibration, the
 * pre-coupling guard ({@link PhysicsBridge#wheelHitCountsAsGrounded} on the Phase 1 load from
 * {@link TireForces#suspension}), the coupling with anti-roll enabled, and the final grounded
 * consumers fed from its result: the kept-hit set (native groundedGroundDevices and Phase 3
 * contactThisTick/animateAsOnGround) and {@link AxleDriveForceSharing#shareRatios}.
 *
 * <p>Wheel layout is the Mercedes (merc230) anchors relative to the box center: x +-0.90625,
 * front axle z 3.1875 and rear z -0.03125, shifted so the center sits between them.
 */
class PhysicsBridgePostCouplingGroundedTest {
 private static final double GRAVITY = 11;
 private static final double MASS = 1637;
 private static final double TRAVEL = 0.3;
 private static final double STIFFNESS = 1.0;
 // Wheel order: 0 front-left, 1 front-right, 2 rear-left, 3 rear-right.
 private static final double[] X = {0.90625, -0.90625, 0.90625, -0.90625};
 private static final double MID_Z = (3.1875 + -0.03125) / 2;
 private static final double[] Z = {3.1875 - MID_Z, 3.1875 - MID_Z, -0.03125 - MID_Z, -0.03125 - MID_Z};

 private static double[] shares() { return WheelLoadDistribution.shares(X, Z); }
 private static double[] rates(double[] shares) {
  double[] r = new double[shares.length];
  for (int i = 0; i < r.length; i++) r[i] = PhysicsBridge.suspensionSpringForShare(MASS, shares[i], TRAVEL, GRAVITY, 1.0);
  return r;
 }
 /** Phase 1's load for one wheel, as stepGround computes it (spring/damper from its own share). */
 private static double phase1Load(double compression, double normalSpeed, double share, double rate) {
  double damper = PhysicsBridge.suspensionDamperForShare(MASS, share, rate, 0.7);
  return Math.min(MASS * GRAVITY, TireForces.suspension(compression, normalSpeed, rate, damper, damper));
 }

 /** Front-left found only in the extra reach but closing fast, front-right deep in its travel. */
 private record Scenario(int[] hitWheel, double[] compression, double[] normal, double[] rate) {}
 private static Scenario extraOnlyFrontLeftWithLoad() {
  double[] shares = shares(), rate = rates(shares);
  double flCompression = -0.05;             // extra reach only (old reach: compression >= 0)
  double flLoad = phase1Load(flCompression, -0.8, shares[0], rate[0]); // closing at 0.8 m/s: damper beats the spring
  assertTrue(flLoad > 0, "fixture: the extra-only hit must carry pre-coupling load");
  assertTrue(PhysicsBridge.wheelHitCountsAsGrounded(flCompression, flLoad), "fixture: passes the pre-coupling guard");
  double[] compression = {flCompression, 0.25, TRAVEL * .5, TRAVEL * .5};
  double[] normal = {flLoad, phase1Load(0.25, 0, shares[1], rate[1]),
    phase1Load(TRAVEL * .5, 0, shares[2], rate[2]), phase1Load(TRAVEL * .5, 0, shares[3], rate[3])};
  return new Scenario(new int[]{0, 1, 2, 3}, compression, normal, rate);
 }

 @Test void extraOnlyHitWhoseLoadAllMovesToItsPartnerIsNotGroundedAfterAntiRoll() {
  var s = extraOnlyFrontLeftWithLoad();
  int[] partner = AntiRoll.pairPartners(X, Z);
  assertEquals(1, partner[0], "fixture: front-left pairs with front-right");
  var r = PhysicsBridge.postCouplingContacts(4, s.hitWheel(), s.compression(), s.normal(), partner, s.rate(), STIFFNESS);

  assertEquals(0.0, r.finalNormal()[0], 0.0, "anti-roll moved all of front-left's load to front-right");
  assertFalse(r.keep()[0], "rejected like a miss once its final load is zero");
  assertFalse(r.wheelGrounded()[0]);
  assertEquals(0.0, r.wheelLoad()[0], 0.0);
  assertTrue(r.keep()[1] && r.keep()[2] && r.keep()[3]);
  assertEquals(s.normal()[1] + s.normal()[0], r.finalNormal()[1], 1e-9, "front-right keeps the transferred load");
  assertEquals(r.finalNormal()[1], r.wheelLoad()[1], 0.0);
  double before = 0, after = 0;
  for (int i = 0; i < 4; i++) { before += s.normal()[i]; if (r.keep()[i]) after += r.finalNormal()[i]; }
  assertEquals(before, after, 1e-9, "total load is conserved across the rejection");

  // Final consumers: the kept hits are what native groundedGroundDevices and Phase 3's
  // contactThisTick/animateAsOnGround are written from, and wheelGrounded/wheelLoad feed axle sharing.
  java.util.Set<Integer> groundedDevices = new java.util.HashSet<>();
  for (int i = 0; i < 4; i++) if (r.keep()[i]) groundedDevices.add(s.hitWheel()[i]);
  assertEquals(java.util.Set.of(1, 2, 3), groundedDevices);
  double[] drive = {0.25, 0.25, 0.25, 0.25};
  double[] shared = AxleDriveForceSharing.shareRatios(Z, drive, r.wheelGrounded(), r.wheelLoad(), true);
  assertEquals(0.0, shared[0], 0.0, "axle drive sharing sees front-left as airborne");
  assertEquals(0.5, shared[1], 1e-12, "the front axle's whole drive budget goes to front-right");
 }

 @Test void sameHitStaysGroundedWithAntiRollOff() {
  var s = extraOnlyFrontLeftWithLoad();
  var r = PhysicsBridge.postCouplingContacts(4, s.hitWheel(), s.compression(), s.normal(), null, null, 0);
  assertArrayEquals(s.normal(), r.finalNormal(), 0.0, "no coupling, loads untouched");
  for (boolean k : r.keep()) assertTrue(k, "every hit that passed the pre-coupling guard is kept");
 }

 @Test void hitInsideTheOldReachIsKeptEvenAtZeroFinalLoad() {
  double[] shares = shares(), rate = rates(shares);
  // Front-left just inside the old reach (compression 0, zero spring load, not moving): a
  // grounded zero-load hit before this ticket, and it must stay one after coupling too.
  double[] compression = {0.0, 0.25, TRAVEL * .5, TRAVEL * .5};
  double[] normal = {phase1Load(0.0, 0, shares[0], rate[0]), phase1Load(0.25, 0, shares[1], rate[1]),
    phase1Load(TRAVEL * .5, 0, shares[2], rate[2]), phase1Load(TRAVEL * .5, 0, shares[3], rate[3])};
  assertEquals(0.0, normal[0], 0.0, "fixture: zero load at compression 0");
  var r = PhysicsBridge.postCouplingContacts(4, new int[]{0, 1, 2, 3}, compression, normal, AntiRoll.pairPartners(X, Z), rate, STIFFNESS);
  assertEquals(0.0, r.finalNormal()[0], 0.0);
  assertTrue(r.keep()[0], "old-reach zero-load hit keeps today's grounded behavior");
  assertTrue(r.wheelGrounded()[0]);
 }

 @Test void extraOnlyHitThatKeepsSomeLoadAfterCouplingStaysGrounded() {
  double[] shares = shares(), rate = rates(shares);
  // Both front wheels in the extra reach at the same compression: no differential, no transfer.
  double[] compression = {-0.05, -0.05, TRAVEL * .5, TRAVEL * .5};
  double load = phase1Load(-0.05, -2.5, shares[0], rate[0]);
  double[] normal = {load, load, phase1Load(TRAVEL * .5, 0, shares[2], rate[2]), phase1Load(TRAVEL * .5, 0, shares[3], rate[3])};
  var r = PhysicsBridge.postCouplingContacts(4, new int[]{0, 1, 2, 3}, compression, normal, AntiRoll.pairPartners(X, Z), rate, STIFFNESS);
  assertEquals(load, r.finalNormal()[0], 1e-12);
  assertTrue(r.keep()[0] && r.keep()[1]);
 }

 @Test void missingPartnerLeavesTheHitUncoupled() {
  var s = extraOnlyFrontLeftWithLoad();
  // Front-right missed this tick: only hits 0, 2, 3 exist, so front-left is not coupled.
  int[] hitWheel = {0, 2, 3};
  double[] compression = {s.compression()[0], s.compression()[2], s.compression()[3]};
  double[] normal = {s.normal()[0], s.normal()[2], s.normal()[3]};
  var r = PhysicsBridge.postCouplingContacts(4, hitWheel, compression, normal, AntiRoll.pairPartners(X, Z), s.rate(), STIFFNESS);
  assertEquals(normal[0], r.finalNormal()[0], 0.0);
  assertTrue(r.keep()[0], "still carries its own load, so still grounded");
  assertFalse(r.wheelGrounded()[1]);
 }
}
