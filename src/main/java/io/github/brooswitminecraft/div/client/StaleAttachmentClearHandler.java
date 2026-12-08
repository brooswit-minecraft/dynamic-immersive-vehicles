package io.github.brooswitminecraft.div.client;
import io.github.brooswitminecraft.div.PhysicsBridge;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import net.minecraft.client.Minecraft;
import java.util.UUID;
/**
 * MINECRAFT-547 (John's comments 57711/57745/57758, Wroosbit's review 57763): the client-side
 * half of the fallback-only stale-attachment-clear notification - see
 * {@link io.github.brooswitminecraft.div.StaleAttachmentClearPayload}'s own doc for why this is
 * not the rejected generation/token protocol. Plain static methods (not an
 * {@code @EventBusSubscriber}) - this class has no event to subscribe to and no state of its
 * own; it is invoked directly from the payload's {@code handle()}, already inside
 * {@code context.enqueueWork}.
 */
public final class StaleAttachmentClearHandler {
 private StaleAttachmentClearHandler() {}

 /**
  * The pure decision, extracted so it is directly unit-testable with no Minecraft/client
  * bootstrap needed (Wroosbit's review 57763: "no-boot codec/orchestration coverage, including
  * clear-before-later-reconnect"). {@code localTowingVehicleUuid} is the client's own CURRENT
  * live state at the moment of receipt (null if this client currently has no connection at all
  * for the towed vehicle); {@code notifiedTowingVehicleUuid} is the identity the server captured
  * AT THE MOMENT the fallback fired, carried on the payload. Applying only on an exact match
  * covers the "clear-before-later-reconnect" case directly: if, by the time this notification is
  * actually processed, the client's own local connection already points at a DIFFERENT towing
  * vehicle (a legitimate newer reconnect it already locally applied through the normal, working
  * connect-sync path), this returns {@code false} and the stale notification is correctly
  * ignored rather than tearing down a connection it was never about. This is a plain equality
  * check against CURRENT state, never a stored value compared across messages - it carries none
  * of the rejected design's replay risk (see the payload's own doc).
  */
 static boolean shouldApplyStaleAttachmentClear(UUID localTowingVehicleUuid, UUID notifiedTowingVehicleUuid) {
  return localTowingVehicleUuid != null && localTowingVehicleUuid.equals(notifiedTowingVehicleUuid);
 }

 /**
  * The CLIENT's own, side-correct resolution - enumerates the CLIENT's own currently-rendered
  * entities ({@code Minecraft.getInstance().level.entitiesForRendering()}, a real, bounded,
  * client-local set that never reaches across the network) for a {@code BuilderEntityExisting}
  * whose own business entity (via {@code InterfaceInterface.toInternal}) matches {@code uuid}.
  * Deliberately copies the same lookup the removed {@code ClientTowingConnectionTracker} used
  * (see its own prior doc, preserved in git history at 98c41cc1d3fdde9a8ea6ef26f7b1a8506f59be5e^):
  * this NEVER falls back to {@code PhysicsBridge}'s own physics registry, which on an
  * integrated singleplayer world (client and server sharing one JVM's static state) would let
  * this lookup find and return the SERVER's own live object instead - a real, previously
  * confirmed hazard, not a hypothetical one. Not unit-tested directly (needs a live
  * {@code Minecraft}/{@code ClientLevel} instance, the same native-run territory every prior
  * round of this investigation treated resolveTrackingEntity's own client-side mirror as).
  */
 static EntityVehicleF_Physics findClientTrackedVehicleByUuid(UUID uuid) {
  var level = Minecraft.getInstance().level;
  if (level == null) return null;
  for (var entity : level.entitiesForRendering()) {
   if (entity instanceof mcinterface1211.BuilderEntityExisting builder) {
    var business = mcinterface1211.InterfaceInterface.toInternal(builder);
    if (business instanceof EntityVehicleF_Physics v && v.uniqueUUID.equals(uuid)) return v;
   }
  }
  return null;
 }

 /**
  * Applies the notification. A safe no-op if this client has no locally-rendered vehicle for
  * {@code towedVehicleUuid} at all, and - per {@link #shouldApplyStaleAttachmentClear} - a safe
  * no-op if that vehicle's own CURRENT local connection does not match the identity the server
  * captured when the fallback fired. Only on a match does it run
  * {@code PhysicsBridge.fallbackClearConnection}'s existing, already pure-tested four-step
  * orchestration - the SAME orchestration the server's own fallback adapter uses - wired to a
  * client-local adapter instead of the server's.
  */
 public static void handle(UUID towedVehicleUuid, UUID towingVehicleUuidAtFallback) {
  var v = findClientTrackedVehicleByUuid(towedVehicleUuid);
  UUID localTowingVehicleUuid = (v != null && v.towedByConnection != null) ? v.towedByConnection.towingVehicle.uniqueUUID : null;
  if (!shouldApplyStaleAttachmentClear(localTowingVehicleUuid, towingVehicleUuidAtFallback)) return;
  PhysicsBridge.fallbackClearConnection(v, new PhysicsBridge.FallbackClearOps<EntityVehicleF_Physics>() {
   public void resetTowingVariables(EntityVehicleF_Physics v) { v.towedByConnection.towingVehicle.resetAllVariables(); }
   public void resetTowedVariables(EntityVehicleF_Physics v) { v.resetAllVariables(); }
   public void engageParkingBrake(EntityVehicleF_Physics v) { v.parkingBrakeVar.setTo(1.0, false); }
   public void clearConnection(EntityVehicleF_Physics v) { v.towedByConnection = null; }
  });
 }
}
