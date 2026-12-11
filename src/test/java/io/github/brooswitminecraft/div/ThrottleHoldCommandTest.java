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
 * generic "different vehicle" case) and expiry ({@link
 * ThrottleHoldCommand#hasExpiredAfterDecrement}) as pure logic, each directly asserted; {@link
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

 // --- hasExpiredAfterDecrement: the 4th automatic condition (really: the 5th release
 // condition overall, alongside the 3 above and explicit stop) ---

 @Test void expiresExactlyWhenTheDecrementedCountReachesZeroOrBelow() {
  assertTrue(ThrottleHoldCommand.hasExpiredAfterDecrement(1));
  assertTrue(ThrottleHoldCommand.hasExpiredAfterDecrement(0));
  assertFalse(ThrottleHoldCommand.hasExpiredAfterDecrement(2));
  assertFalse(ThrottleHoldCommand.hasExpiredAfterDecrement(60));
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
}
