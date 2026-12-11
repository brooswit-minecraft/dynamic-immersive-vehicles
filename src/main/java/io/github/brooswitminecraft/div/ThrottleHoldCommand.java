package io.github.brooswitminecraft.div;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import minecrafttransportsimulator.entities.instances.APart;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.DoubleConsumer;

/**
 * MINECRAFT-629 (John, Jira comments 58249/58252): Tayne's own remote-control tooling on the
 * real Zippy server cannot hold the throttle (W) key down for a sustained drive test.
 * {@code RampSeamFixtureProbe}'s own bounded-throttle-input routine
 * ({@code vehicle.throttleVar.setTo(1.0, ...)} held for a fixed tick count) already solves
 * exactly this - this reuses ONLY that one line, bound to whatever REAL vehicle the commanding
 * player is actually riding, with no synthetic vehicle and no carved terrain.
 *
 * <p><b>Jira 58252 correction (John, real-server verification of the first version, commit
 * 6429bbd):</b> that version held throttle on "whatever vehicle entity ID was captured at
 * command-issue time" with no ongoing binding to the actual rider - a live vehicle kept full
 * throttle forever (until expiry) after the operator dismounted or disconnected, and
 * {@code stop} looked up the commander's CURRENT mount (null/different after dismounting),
 * never the one actually being held. On a real server with a human physically in the vehicle,
 * that is a genuine runaway-vehicle hazard, not a UX bug. Fixed here:
 * <ul>
 *  <li>Disposable-test-only gate: {@link ThrottleHoldTestConfig#isEnabled()} - a per-world
 *  config file, default OFF, checked fresh on every {@code start} invocation. See that class's
 *  own doc for why this is a separate file from {@code Overrides}, and why it is a file rather
 *  than the system-property pattern every {@code experimental} probe in this ticket uses.</li>
 *  <li>Bound to the actual player+seat relationship, re-resolved FRESH every tick (never a
 *  cached reference) via {@link #resolveRiddenVehicle} - see that method's own doc for the real,
 *  decompiled-confirmed MTS rider-proxy mechanism this crosses.</li>
 *  <li>Released - throttle explicitly forced back to {@code 0.0}, never merely abandoned - on
 *  ALL of: disconnect, dismount, world/dimension change, explicit {@code /div holdthrottle
 *  stop}, and tick-count expiry. The three automatic conditions (disconnect/world-change/
 *  dismount) are each covered by {@code ServerTickEvent.Post}'s own fresh-every-tick check
 *  ({@link #tick}) AND, for disconnect/world-change specifically, an immediate, zero-tick-
 *  latency event hook ({@link #onPlayerLoggedOut}/{@link #onPlayerChangedDimension}) - defense
 *  in depth, not either/or.</li>
 * </ul>
 */
final class ThrottleHoldCommand {
 private ThrottleHoldCommand() {}
 static final int MAX_HOLD_TICKS = 1200; // 60s at 20tps
 private static final Logger LOGGER = LogUtils.getLogger();

 /** Deliberately carries a {@code DoubleConsumer}, never a real {@code EntityVehicleF_Physics}
  * directly - constructing one is infeasible in a plain unit test (same limitation
  * {@code TuningCommand}'s own doc already documents for its identical live-world crossing), so
  * keeping the testable fields (this record) separate from the production-only vehicle-identity
  * bookkeeping ({@link #heldVehicles}) lets {@link #decideAutomaticRelease}/{@link #releaseHold}
  * be exercised directly, for real, with a plain capturing fake in place of a real vehicle's own
  * {@code throttleVar}. */
 record Hold(DoubleConsumer throttleSetter, ResourceKey<Level> dimension, int remainingTicks) {
  Hold withRemaining(int r) { return new Hold(throttleSetter, dimension, r); }
 }
 private static final Map<UUID, Hold> holds = new HashMap<>();
 // Production-only vehicle-IDENTITY bookkeeping for tick()'s own "still seated in the SAME
 // vehicle" check - kept in lockstep with `holds` (same keys, added/removed together) by
 // start()/releaseHold()/tick() - never read or written anywhere else, and never exposed to the
 // testable Hold record above.
 private static final Map<UUID, EntityVehicleF_Physics> heldVehicles = new HashMap<>();

 static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
  dispatcher.register(Commands.literal("div")
    .requires(source -> source.hasPermission(2))
    .then(Commands.literal("holdthrottle")
      .then(Commands.literal("stop").executes(ThrottleHoldCommand::stopCommand))
      .then(Commands.argument("ticks", IntegerArgumentType.integer(1, MAX_HOLD_TICKS))
        .executes(ThrottleHoldCommand::startCommand))));
 }

 private static int startCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
  if (!ThrottleHoldTestConfig.isEnabled()) {
   ctx.getSource().sendFailure(Component.literal("[DIV] This disposable test tool is disabled on this world."
     + " Create config/dynamic-immersive-vehicles-throttlehold-test.json with {\"enabled\": true}"
     + " on a DISPOSABLE test world only - never on a real/production world - to enable it."));
   return 0;
  }
  ServerPlayer player = ctx.getSource().getPlayerOrException();
  int ticks = IntegerArgumentType.getInteger(ctx, "ticks");
  EntityVehicleF_Physics vehicle = resolveRiddenVehicle(player.getVehicle());
  if (vehicle == null) {
   ctx.getSource().sendFailure(Component.literal("[DIV] You must be riding a real vehicle to hold its throttle."));
   return 0;
  }
  UUID uuid = player.getUUID();
  holds.put(uuid, new Hold(value -> vehicle.throttleVar.setTo(value, true), player.level().dimension(), ticks));
  heldVehicles.put(uuid, vehicle);
  String vehicleKey = vehicle.definition != null ? vehicle.definition.packID + ":" + vehicle.definition.systemName : "unknown";
  LOGGER.info("[DIV holdThrottle] player=" + player.getGameProfile().getName() + " vehicleKey=" + vehicleKey
    + " ticks=" + ticks + " - starting bounded throttle hold");
  ctx.getSource().sendSuccess(() -> Component.literal("[DIV] Holding throttle for " + ticks + " ticks (" + (ticks / 20.0)
    + "s). Releases automatically on dismount/disconnect/world-change/expiry, or run '/div holdthrottle stop'."), true);
  return 1;
 }

 private static int stopCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
  ServerPlayer player = ctx.getSource().getPlayerOrException();
  if (!releaseHold(player.getUUID(), "explicit stop")) {
   ctx.getSource().sendFailure(Component.literal("[DIV] No active throttle hold for you."));
   return 0;
  }
  ctx.getSource().sendSuccess(() -> Component.literal("[DIV] Throttle hold cancelled - released."), true);
  return 1;
 }

 /**
  * The ONE place a hold is ever actually ended - removes BOTH tracking maps' entries AND sets
  * the real throttle back to {@code 0.0} (never merely stops touching it), for every one of the
  * 5 release conditions this ticket requires: explicit stop calls this directly; {@link #tick}/
  * {@link #onPlayerLoggedOut}/{@link #onPlayerChangedDimension} all funnel dismount/disconnect/
  * world-change/expiry through this exact same method, never a separate ad hoc release path.
  * Returns {@code false} if there was no active hold to release - not an error: a player running
  * {@code /div holdthrottle stop} with nothing held, or a disconnect/dimension-change event
  * firing for a player who was never holding one, are both legitimate no-ops here.
  */
 static boolean releaseHold(UUID playerUuid, String reason) {
  Hold h = holds.remove(playerUuid);
  heldVehicles.remove(playerUuid);
  if (h == null) return false;
  h.throttleSetter().accept(0.0);
  LOGGER.info("[DIV holdThrottle] released player=" + playerUuid + " reason=" + reason);
  return true;
 }

 enum ReleaseReason { DISCONNECT, WORLD_CHANGE, DISMOUNT, EXPIRY }

 /**
  * Pure decision logic - never touches a real player/vehicle/{@code ComputedVariable}, so it is
  * directly unit-testable with plain booleans, no live world needed at all.
  * <p>{@code playerOnline}: is the holding player still connected to this server right now (a
  * fresh lookup by UUID every tick, never a cached {@code ServerPlayer} reference - a stale
  * reference could stay non-null across a disconnect/reconnect and silently keep holding for
  * the WRONG session). {@code sameDimension}: is that player still in the exact dimension the
  * hold started in. {@code stillSeatedInSameVehicle}: re-resolving "what vehicle is this player
  * riding right now" via the SAME {@link #resolveRiddenVehicle} the hold started with, compared
  * by identity against the vehicle the hold is actually for - covers a clean dismount (resolves
  * to {@code null}) and a mid-hold reseat into a DIFFERENT vehicle (resolves to something, just
  * not the right one) identically, as it should: either way this specific hold no longer
  * matches what the player is currently doing.
  */
 static ReleaseReason decideAutomaticRelease(boolean playerOnline, boolean sameDimension, boolean stillSeatedInSameVehicle) {
  if (!playerOnline) return ReleaseReason.DISCONNECT;
  if (!sameDimension) return ReleaseReason.WORLD_CHANGE;
  if (!stillSeatedInSameVehicle) return ReleaseReason.DISMOUNT;
  return null;
 }

 /**
  * Registered on {@code ServerTickEvent.Post}. Re-derives every input {@link
  * #decideAutomaticRelease} needs FRESH, every tick, from the live server/player/vehicle state -
  * never from anything captured once at hold-start - so a player who reconnects as a genuinely
  * different session, or whose current mount changes mid-hold, can never be mistaken for the
  * same still-valid hold. Iterates a snapshot of the key set (not the live map) specifically so
  * {@link #releaseHold} - called from inside this same loop - can safely remove entries without
  * a {@code ConcurrentModificationException}.
  */
 static void tick(MinecraftServer server) {
  if (holds.isEmpty()) return;
  for (UUID playerUuid : List.copyOf(holds.keySet())) {
   Hold h = holds.get(playerUuid);
   if (h == null) continue; // already released earlier in this same pass (e.g. by a reentrant event) - defensive, should not happen
   ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
   boolean playerOnline = player != null;
   boolean sameDimension = playerOnline && player.level().dimension().equals(h.dimension());
   EntityVehicleF_Physics expectedVehicle = heldVehicles.get(playerUuid);
   boolean stillSeatedInSameVehicle = playerOnline && expectedVehicle != null && expectedVehicle.isValid
     && resolveRiddenVehicle(player.getVehicle()) == expectedVehicle;
   ReleaseReason reason = decideAutomaticRelease(playerOnline, sameDimension, stillSeatedInSameVehicle);
   if (reason != null) { releaseHold(playerUuid, reason.toString()); continue; }
   if (hasExpiredAfterDecrement(h.remainingTicks())) { releaseHold(playerUuid, ReleaseReason.EXPIRY.toString()); continue; }
   h.throttleSetter().accept(1.0);
   holds.put(playerUuid, h.withRemaining(h.remainingTicks() - 1));
  }
 }

 /** Pure - whether a hold with {@code remainingTicksBeforeThisTick} ticks left BEFORE this
  * tick's own decrement has now run out (i.e. {@code remainingTicksBeforeThisTick - 1 <= 0}).
  * Extracted from {@link #tick} so the expiry decision - the 5th and last of this ticket's
  * required release conditions - is directly unit-testable too, alongside
  * {@link #decideAutomaticRelease}'s other three. */
 static boolean hasExpiredAfterDecrement(int remainingTicksBeforeThisTick) {
  return remainingTicksBeforeThisTick - 1 <= 0;
 }

 /** Immediate (same-tick, zero-latency) release on disconnect - defense in depth on top of
  * {@link #tick}'s own fresh-every-tick online check, which would also catch this within one
  * tick regardless; registered on {@code PlayerEvent.PlayerLoggedOutEvent}. */
 static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
  releaseHold(event.getEntity().getUUID(), ReleaseReason.DISCONNECT.toString());
 }

 /** Immediate release on dimension change - same defense-in-depth reasoning as {@link
  * #onPlayerLoggedOut}; registered on {@code PlayerEvent.PlayerChangedDimensionEvent}. */
 static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
  releaseHold(event.getEntity().getUUID(), ReleaseReason.WORLD_CHANGE.toString());
 }

 /**
  * Crosses from whatever vanilla {@code Entity} a player is riding to the real MTS
  * {@code EntityVehicleF_Physics}, if any - NOT the same single-hop crossing
  * {@link TuningCommand#wrappedMtsEntity} does. Decompiling the exact pinned MTS jar
  * ({@code mcinterface1211.WrapperEntity#setRiding}) confirms a rider does NOT vanilla-mount the
  * vehicle's own wrapper entity directly: MTS spawns a SEPARATE per-rider proxy entity
  * ({@code BuilderEntityLinkedSeat}, whose own public {@code entity} field points at the actual
  * MTS part/seat being ridden, e.g. a {@code PartSeat}) and vanilla-mounts the player on THAT
  * proxy instead - confirmed via that exact class's own decompiled fields/constructor. This
  * checks for that proxy first and unwraps its {@code entity} field directly (a public field, no
  * reflection needed); only falls back to {@link TuningCommand#wrappedMtsEntity} for a
  * hypothetical direct-mount case this repo has no way to verify is unreachable in every real
  * MTS vehicle configuration. Either path can resolve to a {@code PartSeat} (or similar) rather
  * than the vehicle itself - {@code APart#vehicleOn} (a real, public, {@code final} field)
  * reaches the owning vehicle from there. Never throws - degrades to {@code null} ("not riding
  * any real vehicle") for anything else, the same safety contract {@code wrappedMtsEntity}
  * itself already documents.
  */
 static EntityVehicleF_Physics resolveRiddenVehicle(Entity ridden) {
  if (ridden == null) return null;
  Object mtsEntity;
  if (ridden instanceof mcinterface1211.BuilderEntityLinkedSeat seatProxy) {
   mtsEntity = seatProxy.entity;
  } else {
   mtsEntity = TuningCommand.wrappedMtsEntity(ridden);
  }
  if (mtsEntity instanceof EntityVehicleF_Physics vehicle) return vehicle;
  if (mtsEntity instanceof APart part) return part.vehicleOn;
  return null;
 }

 // Package-private test seams - mirrors Overrides#setForTest's own established pattern for
 // exercising static, otherwise-process-lifetime state directly and in isolation.
 static void resetForTest() { holds.clear(); heldVehicles.clear(); }
 static void putHoldForTest(UUID playerUuid, Hold hold) { holds.put(playerUuid, hold); }
 static boolean isHeldForTest(UUID playerUuid) { return holds.containsKey(playerUuid); }
}
