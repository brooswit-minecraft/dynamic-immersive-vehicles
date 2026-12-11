package io.github.brooswitminecraft.div;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-629 (John, Jira comments 58252/58255): commit 6429bbd held throttle on "whatever
 * vehicle entity ID was captured at command-issue time" with no ongoing binding to the actual
 * rider - a real, genuine runaway-vehicle hazard (throttle stayed at full after the operator
 * dismounted or disconnected, with no way to stop it). Reviewing the first fix (a9784af) found
 * two further real bugs (Jira 58255): the per-tick check only compared VEHICLE identity, so a
 * passenger could start a hold and a driver who swapped to a passenger seat on the SAME vehicle
 * kept the hold running; and nothing prevented two holds competing on one vehicle. This covers
 * the fix's own release/seat/conflict logic directly, for real - never reimplemented - using
 * {@link ThrottleHoldCommand}'s own package-private test seams ({@code resetForTest}/
 * {@code putHoldForTest}/{@code isHeldForTest}) and a plain capturing {@code DoubleConsumer}
 * fake standing in for a real vehicle's {@code throttleVar.setTo(...)} - constructing a real
 * {@code EntityVehicleF_Physics}/{@code PartSeat} remains infeasible in any unit test (same
 * limitation {@code TuningCommand}'s own doc already documents for its identical live-world
 * crossing), which is exactly why {@link ThrottleHoldCommand.Hold} carries a {@code
 * DoubleConsumer} rather than a real vehicle reference in the first place - see that record's own
 * doc.
 *
 * <p>Covers all 5 of this ticket's required release conditions: the three AUTOMATIC decisions
 * ({@link ThrottleHoldCommand#decideAutomaticRelease}: disconnect, world-change, "no longer in
 * the expected driver seat" - which {@link #driverToPassengerSeatSwapOnTheSameVehicleReleases}
 * exercises specifically for the real driver-to-passenger case Jira 58255 named, not merely a
 * generic "different vehicle" case) and expiry (via {@link ThrottleHoldCommand#applyTickToHold},
 * covering both the real-write-count and - per Jira comment 58261 - the across-Post-invocations
 * release timing) as pure logic, each directly asserted; {@link
 * ThrottleHoldCommand#releaseHold} - the ONE real method every one of the 5 conditions
 * (including explicit stop) funnels through - asserted to ACTUALLY call the fake throttle setter
 * with exactly {@code 0.0} and ACTUALLY remove the tracked hold, not merely to return a
 * plausible-looking boolean; and {@link ThrottleHoldCommand#conflictsWithExistingHolder} - the
 * new concurrent-hold guard.
 */
class ThrottleHoldCommandTest {
 @AfterEach void resetSharedState() {
  // ThrottleHoldCommand's own hold-tracking maps are static (process-lifetime) state, same
  // reason Overrides#setForTest exists - every test must leave them exactly as it found them
  // (empty) so test order/parallelism can never leak a hold from one test into another.
  ThrottleHoldCommand.resetForTest();
 }

 // --- decideAutomaticRelease: the 3 automatic decisions, pure boolean logic ---

 @Test void disconnectedPlayerAlwaysReleasesRegardlessOfOtherInputs() {
  assertEquals(ThrottleHoldCommand.ReleaseReason.DISCONNECT,
    ThrottleHoldCommand.decideAutomaticRelease(false, true, true));
  assertEquals(ThrottleHoldCommand.ReleaseReason.DISCONNECT,
    ThrottleHoldCommand.decideAutomaticRelease(false, false, false));
 }

 @Test void worldChangeReleasesWhenOnlineButDimensionChanged() {
  assertEquals(ThrottleHoldCommand.ReleaseReason.WORLD_CHANGE,
    ThrottleHoldCommand.decideAutomaticRelease(true, false, true));
 }

 @Test void dismountReleasesWhenOnlineAndSameDimensionButNoLongerInTheSameVehicle() {
  assertEquals(ThrottleHoldCommand.ReleaseReason.DISMOUNT,
    ThrottleHoldCommand.decideAutomaticRelease(true, true, false));
 }

 /**
  * MINECRAFT-629 Jira 58255's own explicitly required scenario: a driver who swaps to a
  * PASSENGER seat on the exact SAME vehicle must release, not just "moved to a different
  * vehicle entirely". {@link ThrottleHoldCommand#resolveDriverSeat} resolves to {@code null}
  * the instant the player's current seat is not the controller seat (whether that's a passenger
  * seat on the SAME truck, or anywhere else) - so {@code tick}'s own re-check of {@code
  * resolveDriverSeat(player.getVehicle()) == expectedSeat} goes from "equals the held seat" to
  * "null", producing {@code stillInExpectedDriverSeat=false} here, on the SAME vehicle, with no
  * change to dimension or connectivity at all. This is deliberately the exact same boolean
  * combination {@link #dismountReleasesWhenOnlineAndSameDimensionButNoLongerInTheSameVehicle}
  * exercises - by design: a clean dismount and a driver-to-passenger reseat on the same truck
  * must be treated identically by this decision (both mean "this hold no longer matches what
  * the player is doing"), which this test names explicitly so that equivalence is not an
  * accident of the two tests happening to share inputs.
  */
 @Test void driverToPassengerSeatSwapOnTheSameVehicleReleases() {
  boolean playerOnline = true, sameDimension = true;
  // The driver moved to a passenger seat on the SAME truck: resolveDriverSeat(player.getVehicle())
  // is no longer the held (driver) PartSeat - it is null (passenger seats never satisfy
  // isController) - never compared as "same vehicle, different seat" at this boolean layer,
  // exactly because vehicle identity alone is what Jira 58255 found was NOT enough.
  boolean stillInExpectedDriverSeat = false;
  assertEquals(ThrottleHoldCommand.ReleaseReason.DISMOUNT,
    ThrottleHoldCommand.decideAutomaticRelease(playerOnline, sameDimension, stillInExpectedDriverSeat),
    "moving from the driver seat to a passenger seat on the SAME vehicle must release the hold");
 }

 @Test void noAutomaticReleaseWhenEverythingStillMatches() {
  assertNull(ThrottleHoldCommand.decideAutomaticRelease(true, true, true));
 }

 @Test void disconnectTakesPrecedenceOverAnEquallyTrueWorldOrSeatMismatch() {
  // A disconnected player has, by definition, no meaningful "current dimension" or "current
  // vehicle" to even check - DISCONNECT must win outright, not fall through to a different
  // reason just because the other two booleans also happen to read false.
  assertEquals(ThrottleHoldCommand.ReleaseReason.DISCONNECT,
    ThrottleHoldCommand.decideAutomaticRelease(false, false, false));
 }

 // --- releaseHold: the ONE real mechanism every one of the 5 conditions (including explicit
 // stop) must funnel through - verified to ACTUALLY zero the throttle and ACTUALLY untrack. ---

 @Test void releaseHoldActuallyZeroesTheThrottleAndUntracksTheHold() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  throttleValuesSet.add(1.0); // simulate the hold having already applied full throttle at least once
  ThrottleHoldCommand.putHoldForTest(player, new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 100));
  assertTrue(ThrottleHoldCommand.isHeldForTest(player));

  boolean released = ThrottleHoldCommand.releaseHold(player, "test");

  assertTrue(released);
  assertFalse(ThrottleHoldCommand.isHeldForTest(player), "the hold must actually be removed from tracking");
  assertEquals(List.of(1.0, 0.0), throttleValuesSet, "the real throttle setter must have been called with exactly 0.0 on release");
 }

 @Test void releaseHoldOnAPlayerWithNoActiveHoldIsASafeNoOp() {
  UUID player = UUID.randomUUID();
  assertFalse(ThrottleHoldCommand.releaseHold(player, "test"), "nothing was held for this player - must not throw, must report false");
 }

 @Test void releaseHoldIsIdempotentForASecondCallOnTheSameAlreadyReleasedHold() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  ThrottleHoldCommand.putHoldForTest(player, new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 10));

  assertTrue(ThrottleHoldCommand.releaseHold(player, "first"));
  assertFalse(ThrottleHoldCommand.releaseHold(player, "second"), "a hold already released must not be released a second time");
  // Exactly one 0.0 - the second (no-op) call must not touch the real throttle setter again.
  assertEquals(List.of(0.0), throttleValuesSet);
 }

 @Test void twoIndependentPlayersHoldsDoNotInterfereWithEachOther() {
  UUID playerA = UUID.randomUUID(), playerB = UUID.randomUUID();
  List<Double> throttleA = new ArrayList<>(), throttleB = new ArrayList<>();
  ThrottleHoldCommand.putHoldForTest(playerA, new ThrottleHoldCommand.Hold(throttleA::add, Level.OVERWORLD, 50));
  ThrottleHoldCommand.putHoldForTest(playerB, new ThrottleHoldCommand.Hold(throttleB::add, Level.NETHER, 50));

  assertTrue(ThrottleHoldCommand.releaseHold(playerA, "test"));

  assertFalse(ThrottleHoldCommand.isHeldForTest(playerA));
  assertTrue(ThrottleHoldCommand.isHeldForTest(playerB), "releasing player A's hold must never affect player B's own, independent hold");
  assertEquals(List.of(0.0), throttleA);
  assertEquals(List.of(), throttleB);
 }

 // --- conflictsWithExistingHolder: MINECRAFT-629 Jira 58255's new "prevent two holds competing
 // on one vehicle" requirement - REJECT a different player's attempt, never a conflict for no
 // existing holder or for the same player re-issuing on their own hold. ---

 @Test void noExistingHolderNeverConflicts() {
  assertFalse(ThrottleHoldCommand.conflictsWithExistingHolder(null, UUID.randomUUID()));
 }

 @Test void theSamePlayerReissuingOnTheirOwnHeldVehicleIsNotAConflict() {
  UUID player = UUID.randomUUID();
  assertFalse(ThrottleHoldCommand.conflictsWithExistingHolder(player, player),
    "a single operator adjusting their own test's duration must not be rejected as a conflict");
 }

 @Test void aDifferentPlayersExistingHoldIsARealConflict() {
  UUID existingHolder = UUID.randomUUID(), requestingPlayer = UUID.randomUUID();
  assertTrue(ThrottleHoldCommand.conflictsWithExistingHolder(existingHolder, requestingPlayer),
    "a genuinely different existing holder must be rejected, not silently superseded");
 }

 // --- installHold: MINECRAFT-629 Jira comment 58258's first new bug - startCommand used to
 // overwrite a player's tracked hold directly, with no call through releaseHold, so switching
 // to a genuinely different vehicle mid-hold orphaned the OLD vehicle's throttle setter at
 // whatever value it last had. installHold is now the ONE place a hold is ever installed, and
 // must always release (zero) any pre-existing hold for that UUID FIRST. ---

 /**
  * The specific scenario Jira comment 58258 named: the SAME player switches to a DIFFERENT
  * vehicle mid-hold and issues the command again. Distinct from {@link
  * #driverToPassengerSeatSwapOnTheSameVehicleReleases} above, which covers the automatic
  * same-vehicle seat-change release decision - this covers the actual INSTALL path overwriting
  * a hold outright, which that pure decision logic never touches at all.
  */
 @Test void switchingToADifferentVehicleMidHoldZeroesTheOldVehiclesThrottleBeforeInstallingTheNew() {
  UUID player = UUID.randomUUID();
  List<Double> oldVehicleThrottle = new ArrayList<>();
  List<Double> newVehicleThrottle = new ArrayList<>();
  ThrottleHoldCommand.putHoldForTest(player, new ThrottleHoldCommand.Hold(oldVehicleThrottle::add, Level.OVERWORLD, 100));

  ThrottleHoldCommand.installHold(player,
    new ThrottleHoldCommand.Hold(newVehicleThrottle::add, Level.OVERWORLD, 50), null);

  assertEquals(List.of(0.0), oldVehicleThrottle,
    "the OLD vehicle's throttle setter must receive a zero call when the player switches to a different vehicle mid-hold");
  assertEquals(List.of(), newVehicleThrottle,
    "installing the new hold must not, by itself, write anything to the new setter yet");
  assertTrue(ThrottleHoldCommand.isHeldForTest(player), "the new hold must now be the tracked one for this player");
 }

 @Test void installHoldWithNoPreExistingHoldIsASafeNoOpBeforeInstalling() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();

  ThrottleHoldCommand.installHold(player, new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 50), null);

  assertEquals(List.of(), throttleValuesSet, "nothing was held before - there is no old setter to zero");
  assertTrue(ThrottleHoldCommand.isHeldForTest(player));
 }

 // --- applyTickToHold: MINECRAFT-629 Jira comment 58258's second new bug - tick() checked
 // expiry BEFORE ever writing the current tick's own throttle value, so ticks=1 released
 // without ever once calling the real setter with 1.0. The fix writes 1.0 for the current tick
 // UNCONDITIONALLY first, so ticks=N performs exactly N real 1.0 writes for every N >= 1. ---

 @Test void ticksEqualsOneStillPerformsExactlyOneThrottleWriteBeforeItExpires() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  ThrottleHoldCommand.Hold hold = new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 1);
  ThrottleHoldCommand.putHoldForTest(player, hold);

  // ticks=1: one Post invocation writes the real 1.0 and defers release (Jira 58261 - never in
  // the same invocation); the NEXT Post invocation is the one that actually releases.
  ThrottleHoldCommand.applyTickToHold(player, hold);
  assertTrue(ThrottleHoldCommand.isHeldForTest(player), "the final 1.0 write and the release must not happen in the same Post invocation");
  ThrottleHoldCommand.applyTickToHold(player, new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 0));

  assertEquals(List.of(1.0, 0.0), throttleValuesSet,
    "ticks=1 must still perform its one requested throttle write (1.0), released (0.0) only on the following Post invocation");
  assertFalse(ThrottleHoldCommand.isHeldForTest(player), "a ticks=1 hold has now fully expired and must be released");
 }

 @Test void multiTickHoldWritesOnceEachTickAndKeepsCountingDownUntilItExpiresOneInvocationAfterTheLastWrite() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  ThrottleHoldCommand.Hold hold = new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 2);
  ThrottleHoldCommand.putHoldForTest(player, hold);

  ThrottleHoldCommand.applyTickToHold(player, hold);
  assertEquals(List.of(1.0), throttleValuesSet, "first of 2 ticks: one write, still held");
  assertTrue(ThrottleHoldCommand.isHeldForTest(player));

  ThrottleHoldCommand.Hold stillHeld = new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 1);
  ThrottleHoldCommand.applyTickToHold(player, stillHeld);
  assertEquals(List.of(1.0, 1.0), throttleValuesSet, "second (last) of 2 ticks: another real write, STILL held - release is deferred");
  assertTrue(ThrottleHoldCommand.isHeldForTest(player), "the last requested write must not release in the same Post invocation that made it");

  ThrottleHoldCommand.Hold pendingRelease = new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 0);
  ThrottleHoldCommand.applyTickToHold(player, pendingRelease);
  assertEquals(List.of(1.0, 1.0, 0.0), throttleValuesSet,
    "a THIRD Post invocation - one after the last real write - is the one that actually releases, exactly 2 real 1.0 writes for ticks=2");
  assertFalse(ThrottleHoldCommand.isHeldForTest(player));
 }

 // --- MINECRAFT-629 Jira comment 58261: John's real bug - the previous fix wrote the final
 // 1.0 and the release 0.0 inside the SAME ServerTickEvent.Post invocation. Post fires AFTER
 // entity/physics ticking for that same tick (confirmed in this codebase's own comments: see
 // RampSeamFixtureProbe and BuoyantHitchProbe), so the real physics step that matters for any
 // given tick is whatever was last written BEFORE that step ran - i.e. during the PREVIOUS Post
 // invocation, never during the Post invocation that follows it. A setter-call-sequence test
 // (like the ones above) cannot catch this at all, because [1.0, 0.0] is exactly what it shows
 // whether or not any real physics step ever actually saw 1.0. These tests instead sample the
 // CURRENT throttle value BETWEEN Post invocations - i.e. at the moment a real physics step
 // between one Post call and the next would read it - for exactly N steps (including N=1), and
 // assert it is actually 1.0 at every one of those N sample points, before it is ever allowed to
 // resolve to 0.0 on the (N+1)th Post invocation. ---

 @Test void ticksEqualsOneLeavesThrottleAtOneForExactlyOnePhysicsStepBeforeReleasing() {
  assertHoldLeavesThrottleAtOneForExactlyNPhysicsStepsThenReleases(1);
 }

 @Test void multiTickHoldLeavesThrottleAtOneForExactlyNPhysicsStepsBeforeReleasing() {
  assertHoldLeavesThrottleAtOneForExactlyNPhysicsStepsThenReleases(5);
 }

 /**
  * Drives {@link ThrottleHoldCommand#applyTickToHold} exactly like repeated {@code
  * ServerTickEvent.Post} invocations would (mirroring how {@link
  * #multiTickHoldWritesOnceEachTickAndKeepsCountingDownUntilItExpiresOneInvocationAfterTheLastWrite}
  * threads a manually-decremented {@code Hold} between calls, since there is no test seam to
  * read the tracked {@code Hold} back out of the real map), but - unlike every test above -
  * samples the fake setter's CURRENT value after each invocation rather than the full call
  * sequence, which is exactly what a real physics step running between two {@code Post}
  * invocations would see.
  */
 private void assertHoldLeavesThrottleAtOneForExactlyNPhysicsStepsThenReleases(int n) {
  UUID player = UUID.randomUUID();
  double[] currentThrottle = {-1.0}; // sentinel - no physics step samples before the first write below
  ThrottleHoldCommand.Hold hold = new ThrottleHoldCommand.Hold(v -> currentThrottle[0] = v, Level.OVERWORLD, n);
  ThrottleHoldCommand.putHoldForTest(player, hold);

  for (int step = 1; step <= n; step++) {
   ThrottleHoldCommand.applyTickToHold(player, hold);
   int stepNumber = step;
   assertEquals(1.0, currentThrottle[0], () -> "step " + stepNumber + " of " + n
     + ": the physics step between this Post invocation and the next must see throttle=1.0");
   assertTrue(ThrottleHoldCommand.isHeldForTest(player),
     "the hold must still be tracked after step " + step + " - release must never happen in the same invocation as the last write");
   hold = new ThrottleHoldCommand.Hold(hold.throttleSetter(), hold.dimension(), hold.remainingTicks() - 1);
  }

  // The (n+1)th Post invocation - one full physics step after the last real 1.0 write - is the
  // one that actually releases.
  ThrottleHoldCommand.applyTickToHold(player, hold);
  assertEquals(0.0, currentThrottle[0], "release must only happen on the Post invocation AFTER the Nth physics step, never during it");
  assertFalse(ThrottleHoldCommand.isHeldForTest(player));
 }

 // --- MINECRAFT-629 Jira comment 58321: John's real Zippy test on exact bdc21c0 - throttle=1.0
 // held for the full 87 captured ticks but drive=0.0 the whole time, because the real service
 // brake (brakeVar) stayed asserted (braking=true/brakeActive=true, parkingBrakeActive=false).
 // Decompiling the pinned MTS jar confirms a real forward keypress ALWAYS also clears
 // powered.brakeVar (ControlSystem.controlGroundVehicle, right after its throttle-write packet) -
 // the synthetic server-side throttle write this whole class performs never did. Fixed: Hold now
 // also carries a brakeSetter + originalBrakeValue; applyTickToHold asserts the brake released
 // (0.0) on the SAME tick it writes throttle=1.0, and releaseHold restores it to EXACTLY what it
 // was before the hold started (never a bare 0.0) - same "never both the final write and the
 // actual release in one Post invocation" discipline Jira 58261 already established for
 // throttle, applied identically here for brake. ---

 /**
  * The exact bug Jira 58321 reported: a vehicle already braked (brakeVar.currentValue > 0,
  * e.g. parked) when the hold starts must have that brake released for the FIRST tick's own
  * physics step, not merely "eventually" - applyTickToHold must write both throttle=1.0 AND
  * brake=0.0 together, every tick, the same real mechanism a legitimate forward keypress uses.
  */
 @Test void applyTickToHoldReleasesAnAlreadyAssertedServiceBrakeOnTheSameTickItAssertsThrottle() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  List<Double> brakeValuesSet = new ArrayList<>();
  ThrottleHoldCommand.Hold hold = new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, 1.0, Level.OVERWORLD, 3);
  ThrottleHoldCommand.putHoldForTest(player, hold);

  ThrottleHoldCommand.applyTickToHold(player, hold);

  assertEquals(List.of(1.0), throttleValuesSet, "throttle must be asserted to 1.0");
  assertEquals(List.of(0.0), brakeValuesSet,
    "the service brake must be released (0.0) on the SAME tick throttle is asserted - the same real mechanism a forward keypress uses");
 }

 /**
  * Jira 58321's own required duration behavior: the brake must stay released for EVERY tick the
  * hold covers, not merely the first one - mirroring {@link
  * #multiTickHoldWritesOnceEachTickAndKeepsCountingDownUntilItExpiresOneInvocationAfterTheLastWrite}
  * for throttle.
  */
 @Test void multiTickHoldKeepsTheServiceBrakeReleasedOnEveryTickUntilItExpires() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  List<Double> brakeValuesSet = new ArrayList<>();
  ThrottleHoldCommand.Hold hold = new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, 1.0, Level.OVERWORLD, 2);
  ThrottleHoldCommand.putHoldForTest(player, hold);

  ThrottleHoldCommand.applyTickToHold(player, hold);
  assertEquals(List.of(0.0), brakeValuesSet, "first tick: brake released alongside throttle");

  ThrottleHoldCommand.Hold stillHeld = new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, 1.0, Level.OVERWORLD, 1);
  ThrottleHoldCommand.applyTickToHold(player, stillHeld);
  assertEquals(List.of(0.0, 0.0), brakeValuesSet, "second (last) tick: brake released again - release of the HOLD is deferred, brake stays released");

  ThrottleHoldCommand.Hold pendingRelease = new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, 1.0, Level.OVERWORLD, 0);
  ThrottleHoldCommand.applyTickToHold(player, pendingRelease);
  assertEquals(List.of(1.0), throttleValuesSet.subList(0, 1), "sanity: throttle writes happened");
  assertEquals(List.of(0.0, 0.0, 1.0), brakeValuesSet,
    "the THIRD invocation is the actual hold release - it must restore the brake to its ORIGINAL value (1.0), not leave it at the synthetic 0.0 override");
 }

 /**
  * Jira 58321's own explicit safety requirement: restoring is NEVER a bare {@code 0.0} - a
  * vehicle that was legitimately braked (e.g. parked) before the hold started must be left
  * EXACTLY as braked once the hold ends, never forced open with no driver (the same class of
  * runaway-vehicle hazard this ticket's history, Jira 58252, already fixed once for throttle).
  */
 @Test void releaseHoldRestoresTheServiceBrakeToItsExactOriginalValueNeverABareZero() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  List<Double> brakeValuesSet = new ArrayList<>();
  // The vehicle was parked with a half-applied brake pedal (0.7) before the hold ever started.
  ThrottleHoldCommand.putHoldForTest(player, new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, 0.7, Level.OVERWORLD, 100));

  boolean released = ThrottleHoldCommand.releaseHold(player, "test");

  assertTrue(released);
  assertEquals(List.of(0.7), brakeValuesSet,
    "release must restore the EXACT original brake value (0.7), never a bare 0.0 that would leave the vehicle unbraked with no driver");
 }

 /** A vehicle that was NOT braked at all (originalBrakeValue=0.0) before the hold started must
  * simply end up unbraked again on release - restoring to 0.0 is correct in that specific case,
  * not a special one needing different handling from the 0.7 case above. */
 @Test void releaseHoldRestoresToZeroWhenTheVehicleWasNotBrakedBeforeTheHoldStarted() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  List<Double> brakeValuesSet = new ArrayList<>();
  ThrottleHoldCommand.putHoldForTest(player, new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, 0.0, Level.OVERWORLD, 100));

  assertTrue(ThrottleHoldCommand.releaseHold(player, "test"));

  assertEquals(List.of(0.0), brakeValuesSet);
 }

 /** The legacy 3-arg {@link ThrottleHoldCommand.Hold} constructor (every pre-58321 test in this
  * file uses it) must still behave safely with no explicit brake wiring at all: a no-op brake
  * setter and originalBrakeValue=0.0, so release never throws and never asserts a brake value a
  * test never configured. */
 @Test void theLegacyThreeArgHoldConstructorStillWorksSafelyWithNoBrakeWiring() {
  UUID player = UUID.randomUUID();
  List<Double> throttleValuesSet = new ArrayList<>();
  ThrottleHoldCommand.putHoldForTest(player, new ThrottleHoldCommand.Hold(throttleValuesSet::add, Level.OVERWORLD, 10));

  assertDoesNotThrow(() -> ThrottleHoldCommand.releaseHold(player, "test"));
  assertEquals(List.of(0.0), throttleValuesSet);
 }

 // --- resolveOriginalBrakeValue: MINECRAFT-629 Jira comment 58337's real regression - John's
 // Zippy report that a same-vehicle replacement (re-running /div holdthrottle on the SAME
 // vehicle while an OLD hold on it is still active) lost the real pre-test baseline brake value.
 // The exact mechanism: startCommand used to read vehicle.brakeVar.currentValue directly at a
 // point where the OLD hold was STILL actively suppressing brake every tick (clearing it to 0.0)
 // - installHold, which actually releases the OLD hold and restores the real baseline, had not
 // run yet - so that read captured the OLD hold's own synthetic 0.0, and the replacement's
 // eventual release restored 0.0 instead of the real original value. A real PartSeat/
 // EntityVehicleF_Physics remains infeasible to construct in any unit test (same limitation this
 // file's own doc already documents), so these use putHeldVehicleIdentityForTest's plain-Object
 // stand-in for a real vehicle reference - the exact fast end-to-end scenario John asked for:
 // original brake 1 -> hold/0 -> replace same vehicle -> stop/expiry restores 1. ---

 /**
  * The exact regression John reported: a same-vehicle replacement must inherit the FIRST hold's
  * own original baseline (1.0), never the value read while the OLD hold was still actively
  * suppressing brake (which would read 0.0, the exact bug).
  */
 @Test void sameVehicleReplacementChainsThroughTheRealOriginalBrakeValueNeverTheSuppressedOne() {
  UUID player = UUID.randomUUID();
  Object vehicle = new Object(); // stand-in for the one real vehicle, used for both holds
  List<Double> throttleValuesSet = new ArrayList<>();
  List<Double> brakeValuesSet = new ArrayList<>();

  // Vehicle starts braked (1.0). The FIRST hold captures that real baseline correctly.
  ThrottleHoldCommand.Hold firstHold = new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, 1.0, Level.OVERWORLD, 100);
  ThrottleHoldCommand.installHold(player, firstHold, null);
  ThrottleHoldCommand.putHeldVehicleIdentityForTest(player, vehicle);

  // The first hold is still active, so the vehicle's CURRENT (suppressed) brake reads 0.0 here -
  // exactly the value startCommand used to wrongly adopt as the replacement's own baseline.
  double currentBrakeValueWhileFirstHoldActive = 0.0;
  double resolvedOriginalBrakeValue = ThrottleHoldCommand.resolveOriginalBrakeValue(
    player, vehicle, currentBrakeValueWhileFirstHoldActive);
  assertEquals(1.0, resolvedOriginalBrakeValue,
    "a same-vehicle replacement must inherit the FIRST hold's real baseline (1.0), never the OLD hold's own suppressed current value (0.0)");

  // Replace the hold on the SAME vehicle (installHold funnels the old one through releaseHold
  // first, restoring 1.0 momentarily, then installs the new one using the correctly-resolved
  // baseline) - mirroring exactly what startCommand itself does.
  ThrottleHoldCommand.Hold replacementHold = new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, resolvedOriginalBrakeValue, Level.OVERWORLD, 100);
  ThrottleHoldCommand.installHold(player, replacementHold, null);
  ThrottleHoldCommand.putHeldVehicleIdentityForTest(player, vehicle);

  // Stop/expiry of the REPLACEMENT hold must restore the real original value (1.0), not the
  // buggy 0.0 the un-fixed code would have chained through.
  assertTrue(ThrottleHoldCommand.releaseHold(player, "test"));
  assertEquals(1.0, brakeValuesSet.get(brakeValuesSet.size() - 1),
    "releasing the replacement hold must restore the REAL original brake value (1.0), never the OLD hold's own suppressed 0.0");
 }

 /** The companion safety requirement: switching to a genuinely DIFFERENT vehicle must NOT reuse
  * the old vehicle's baseline - the new vehicle's own current brake value must be captured
  * fresh, uncontaminated by whatever hold was active on the previous vehicle. */
 @Test void differentVehicleNeverReusesThePreviousVehiclesBaseline() {
  UUID player = UUID.randomUUID();
  Object oldVehicle = new Object();
  Object newVehicle = new Object(); // a genuinely different vehicle
  List<Double> throttleValuesSet = new ArrayList<>();
  List<Double> brakeValuesSet = new ArrayList<>();

  ThrottleHoldCommand.Hold holdOnOldVehicle = new ThrottleHoldCommand.Hold(
    throttleValuesSet::add, brakeValuesSet::add, 1.0, Level.OVERWORLD, 100);
  ThrottleHoldCommand.installHold(player, holdOnOldVehicle, null);
  ThrottleHoldCommand.putHeldVehicleIdentityForTest(player, oldVehicle);

  // The NEW vehicle's own real current brake value - e.g. unbraked (0.0) - must win outright,
  // never the old vehicle's 1.0 baseline.
  double newVehicleCurrentBrakeValue = 0.0;
  double resolvedOriginalBrakeValue = ThrottleHoldCommand.resolveOriginalBrakeValue(
    player, newVehicle, newVehicleCurrentBrakeValue);

  assertEquals(0.0, resolvedOriginalBrakeValue,
    "a genuinely different vehicle must capture its OWN current brake value fresh, never inherit the previous vehicle's baseline");
 }

 /** With no existing hold at all, resolveOriginalBrakeValue must simply return the fresh current
  * value - exactly startCommand's original (pre-58337) behavior for a brand-new hold. */
 @Test void noExistingHoldAlwaysUsesTheFreshCurrentBrakeValue() {
  UUID player = UUID.randomUUID();
  assertEquals(0.7, ThrottleHoldCommand.resolveOriginalBrakeValue(player, new Object(), 0.7));
 }
}
