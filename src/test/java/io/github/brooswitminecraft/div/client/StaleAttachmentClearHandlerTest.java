package io.github.brooswitminecraft.div.client;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-547 (Wroosbit's review 57763): fast, no-boot coverage of
 * StaleAttachmentClearHandler's own pure decision - never constructs an
 * EntityVehicleF_Physics/Minecraft/ClientLevel, same reason the removed
 * ClientTowingConnectionTracker's own generation logic was always tested at this exact pure
 * level (see PhysicsBridgeClassificationTest's own existing fallback/counterexample tests).
 */
class StaleAttachmentClearHandlerTest {

 @Test void appliesWhenLocalConnectionMatchesTheNotifiedTowingVehicle() {
  var towingVehicleUuid = UUID.randomUUID();
  assertTrue(StaleAttachmentClearHandler.shouldApplyStaleAttachmentClear(towingVehicleUuid, towingVehicleUuid));
 }

 @Test void doesNotApplyWhenThisClientHasNoLocalConnectionAtAll() {
  // v == null, or v.towedByConnection == null - both surface as a null localTowingVehicleUuid.
  assertFalse(StaleAttachmentClearHandler.shouldApplyStaleAttachmentClear(null, UUID.randomUUID()));
 }

 // Wroosbit's review 57763: explicit "clear-before-later-reconnect" coverage - by the time this
 // stale notification is actually processed, the client's own local connection already points at
 // a DIFFERENT towing vehicle (a legitimate newer reconnect its own normal connect-sync already
 // applied). The stale notification must be ignored, not tear down the newer connection.
 @Test void doesNotClearANewerLocalConnectionToADifferentTowingVehicle() {
  var staleTowingVehicleUuid = UUID.randomUUID();
  var newerTowingVehicleUuid = UUID.randomUUID();
  assertFalse(StaleAttachmentClearHandler.shouldApplyStaleAttachmentClear(newerTowingVehicleUuid, staleTowingVehicleUuid));
 }

 // The exact-match case is not merely "any non-null value" - a coincidental reference-equal UUID
 // instance is not required either (plain UUID.equals, not identity), confirmed explicitly here.
 @Test void matchesByValueNotByReference() {
  var towingVehicleUuid = UUID.randomUUID();
  var sameValueDifferentInstance = UUID.fromString(towingVehicleUuid.toString());
  assertNotSame(towingVehicleUuid, sameValueDifferentInstance, "test setup must actually produce a distinct instance");
  assertTrue(StaleAttachmentClearHandler.shouldApplyStaleAttachmentClear(towingVehicleUuid, sameValueDifferentInstance));
 }

 // Wroosbit's review 57787: "a SECOND delivery of the same notification" is a no-op once the
 // first delivery has already cleared the local connection - exercised here as exactly the same
 // shape as doesNotApplyWhenThisClientHasNoLocalConnectionAtAll above (after a clear,
 // v.towedByConnection is null, which is indistinguishable from "never had one"), named
 // explicitly for this scenario per the review's own wording.
 @Test void secondDeliveryOfTheSameNotificationIsANoOpOnceAlreadyCleared() {
  assertFalse(StaleAttachmentClearHandler.shouldApplyStaleAttachmentClear(null, UUID.randomUUID()),
    "once the first delivery already nulled the local connection, a replayed/duplicate delivery must see no connection and no-op");
 }

 // MINECRAFT-547 (Wroosbit's review 57787 - "showstopper... does not reproduce the client's real
 // disconnect semantics"): pure coverage of applyClearDispatch's own index-vs-fallback dispatch,
 // mirroring PhysicsBridge.OrphanedConnectionOps's own existing disconnectAtIndex/
 // fallbackClearConnection split. No real EntityVehicleF_Physics/TowingConnection needed - a
 // plain fake records which branch actually ran.

 private static final class FakeDispatchCandidate {
  int index;
  java.util.List<String> calls = new java.util.ArrayList<>();
  FakeDispatchCandidate(int index) { this.index = index; }
 }

 private static StaleAttachmentClearHandler.ClearDispatchOps<FakeDispatchCandidate> recordingDispatchOps() {
  return new StaleAttachmentClearHandler.ClearDispatchOps<FakeDispatchCandidate>() {
   public int indexInParentList(FakeDispatchCandidate c) { return c.index; }
   public void disconnectAtIndex(FakeDispatchCandidate c, int index) { c.calls.add("disconnectAtIndex:" + index); }
   public void fallbackClearConnection(FakeDispatchCandidate c) { c.calls.add("fallbackClearConnection"); }
  };
 }

 // "Complete two-sided clear": when the client's own index IS present (the ordinary case - the
 // normal connect packet already populated both sides, only the SERVER's own parent list is
 // missing), the real disconnectAtIndex path is used - not the narrower fallback mirror.
 @Test void usesRealDisconnectAtIndexWhenClientIndexIsPresent() {
  var c = new FakeDispatchCandidate(2);
  StaleAttachmentClearHandler.applyClearDispatch(c, recordingDispatchOps());
  assertEquals(java.util.List.of("disconnectAtIndex:2"), c.calls);
 }

 // Missing-index fallback retained, for parity with the server's own documented limitation in
 // that specific (rare, client-index-also-missing) case only.
 @Test void usesFallbackClearConnectionWhenClientIndexIsMissing() {
  var c = new FakeDispatchCandidate(-1);
  StaleAttachmentClearHandler.applyClearDispatch(c, recordingDispatchOps());
  assertEquals(java.util.List.of("fallbackClearConnection"), c.calls);
 }
}
