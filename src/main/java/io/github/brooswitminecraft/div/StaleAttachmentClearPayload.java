package io.github.brooswitminecraft.div;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;
/**
 * Server to client: MINECRAFT-547's "smallest supported" fallback-path client-sync fix (John's
 * comments 57711/57745/57758, Wroosbit's review 57763) - NOT the rejected generation/token
 * protocol (see VERIFICATION.md "Per John's 57711/57745" entry for the full design rationale).
 * Sent exactly once, synchronously, from {@code PhysicsBridge}'s existing fallback {@code
 * clearConnection} call site - the ONE case where a reconnect's index lookup against the towing
 * vehicle's own connection list fails, so the normal MTS {@code PacketEntityTowingChange} cannot
 * be sent (it requires a real index). Carries the towed vehicle's own UUID (to resolve the local
 * target) plus the towing vehicle's own UUID AS IT WAS AT THE MOMENT OF THE FALLBACK (captured
 * before the connection is nulled) - a per-message structural identity check, compared against
 * the client's own CURRENT live state at receipt time, never against anything stored from an
 * earlier message. No generation number, no ledger, no "announcement" half, no
 * accept/bind-then-trust-later mechanism - this is exactly the stateless-replay-free property
 * that distinguishes this proposal from the rejected design (see
 * {@code VERIFICATION.md}'s "Per John's 57711/57745" entry and both counterexamples it cites,
 * 54979/55020). Soundness also relies on ordered packet delivery (the same property the existing
 * normal disconnect packet already depends on): the server never sends this notification AFTER a
 * replacement connect for the same towed vehicle, since the fallback always resolves fully before
 * any later reconnect attempt runs (separate ticks, same send order).
 */
public record StaleAttachmentClearPayload(UUID towedVehicleUuid, UUID towingVehicleUuidAtFallback) implements CustomPacketPayload {
 public static final CustomPacketPayload.Type<StaleAttachmentClearPayload> TYPE =
   new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("dynamicimmersivevehicles", "stale_attachment_clear"));
 public static final StreamCodec<RegistryFriendlyByteBuf, StaleAttachmentClearPayload> STREAM_CODEC = StreamCodec.composite(
   UUIDUtil.STREAM_CODEC.cast(), StaleAttachmentClearPayload::towedVehicleUuid,
   UUIDUtil.STREAM_CODEC.cast(), StaleAttachmentClearPayload::towingVehicleUuidAtFallback,
   StaleAttachmentClearPayload::new);
 @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
 public static void handle(StaleAttachmentClearPayload payload, IPayloadContext context) {
  context.enqueueWork(() ->
    io.github.brooswitminecraft.div.client.StaleAttachmentClearHandler.handle(payload.towedVehicleUuid(), payload.towingVehicleUuidAtFallback()));
 }
}
