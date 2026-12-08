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
}
