package io.github.brooswitminecraft.div;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-547 (Wroosbit's review 57763): fast, no-boot StreamCodec round-trip coverage.
 * RegistryAccess is passed as {@code null} deliberately - {@code UUIDUtil.STREAM_CODEC} never
 * dereferences it (it only reads/writes two plain longs), so this never needs any Minecraft
 * registry bootstrap, consistent with every other plain-data test in this suite staying clear of
 * anything that would trigger Mojang/Minecraft class-init (see GroundContactDiagnostics' own
 * logger-fetch doc for why that specific hazard is taken seriously in this codebase).
 */
class StaleAttachmentClearPayloadTest {
 @Test void streamCodecRoundTripsBothUuids() {
  var towedVehicleUuid = UUID.randomUUID();
  var towingVehicleUuid = UUID.randomUUID();
  var original = new StaleAttachmentClearPayload(towedVehicleUuid, towingVehicleUuid);

  var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
  StaleAttachmentClearPayload.STREAM_CODEC.encode(buf, original);
  var decoded = StaleAttachmentClearPayload.STREAM_CODEC.decode(buf);

  assertEquals(towedVehicleUuid, decoded.towedVehicleUuid());
  assertEquals(towingVehicleUuid, decoded.towingVehicleUuidAtFallback());
  assertEquals(original, decoded, "record equality must hold across a real encode/decode round trip");
 }

 @Test void typeIsRegisteredUnderTheExpectedResourceLocation() {
  assertEquals("dynamicimmersivevehicles", StaleAttachmentClearPayload.TYPE.id().getNamespace());
  assertEquals("stale_attachment_clear", StaleAttachmentClearPayload.TYPE.id().getPath());
 }
}
