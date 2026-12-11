package io.github.brooswitminecraft.div;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import minecrafttransportsimulator.entities.instances.APart;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.entities.instances.PartSeat;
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
 * MINECRAFT-629 (John, Jira comments 58249/58252/58255): Tayne's own remote-control tooling on
 * the real Zippy server cannot hold the throttle (W) key down for a sustained drive test.
 * {@code RampSeamFixtureProbe}'s own bounded-throttle-input routine
 * ({@code vehicle.throttleVar.setTo(1.0, ...)} held for a fixed tick count) already solves
 * exactly this - this reuses ONLY that one line, bound to whatever REAL vehicle the commanding
 * player is actually DRIVING, with no synthetic vehicle and no carved terrain.
 *
 * <p><b>Jira 58252 (real-server verification of the first version, commit 6429bbd):</b> that
 * version held throttle on "whatever vehicle entity ID was captured at command-issue time" with
 * no ongoing binding to the actual rider - a live vehicle kept full throttle forever (until
 * expiry) after the operator dismounted or disconnected, and {@code stop} looked up the
 * commander's CURRENT mount (null/different after dismounting), never the one actually held. On
 * a real server with a human physically in the vehicle, that is a genuine runaway-vehicle
 * hazard, not a UX bug. Fixed in that round:
 * <ul>
 *  <li>Disposable-test-only gate, default OFF - see {@link ThrottleHoldTestConfig}.</li>
 *  <li>Bound to the actual player+seat relationship, re-resolved FRESH every tick (never a
 *  cached reference) via {@link #resolveDriverSeat} - see that method's own doc for the real,
 *  decompiled-confirmed MTS rider-proxy mechanism this crosses.</li>
 *  <li>Released - throttle explicitly forced back to {@code 0.0}, never merely abandoned - on
 *  disconnect, dismount, world/dimension change, explicit {@code /div holdthrottle stop}, and
 *  tick-count expiry, each covered by {@code ServerTickEvent.Post}'s own fresh-every-tick check
 *  ({@link #tick}) AND, for disconnect/world-change specifically, an immediate, zero-tick-
 *  latency event hook - defense in depth, not either/or.</li>
 * </ul>
 *
 * <p><b>Jira 58255 (two further real bugs found reviewing that exact commit):</b>
 * <ul>
 *  <li>The gate's config file lived under {@code FMLPaths.CONFIGDIR} - per launcher PROFILE on a
 *  NeoForge integrated server, not per save; enabling one disposable save silently enabled every
 *  other save in that profile too. Fixed by {@link ThrottleHoldTestConfig} binding to the actual
 *  save root ({@code MinecraftServer#getWorldPath(LevelResource.ROOT)}) instead - see that
 *  class's own doc.</li>
 *  <li>{@link #resolveDriverSeat} (then {@code resolveRiddenVehicle}) accepted ANY {@code APart}
 *  the player was linked to, and {@link #tick} only ever re-checked "same VEHICLE", never "same
 *  SEAT" - a passenger could start a hold at all, and a driver who swapped to a passenger seat
 *  on the SAME vehicle kept the hold running. Fixed: {@link #resolveDriverSeat} now specifically
 *  requires the resolved part be a {@code PartSeat} whose own {@code placementDefinition.
 *  isController} is {@code true} (MTS's own real "is this the driver/controller seat" flag,
 *  confirmed via the decompiled {@code JSONPartDefinition} field) - a passenger seat, or no seat
 *  at all, resolves to {@code null} and cannot start a hold; {@link #tick} re-resolves and
 *  compares the exact {@code PartSeat} IDENTITY every tick (not merely "same vehicle"), so moving
 *  to ANY different seat on the same vehicle - including passenger-to-driver, not only
 *  driver-to-passenger - also releases.</li>
 *  <li>New requirement: two holds competing on one vehicle. {@link #startCommand} now rejects a
 *  new hold outright if the target vehicle already has an ACTIVE hold from a DIFFERENT player
 *  ({@link #currentHolderOf}) - chosen over silently superseding the existing hold because a
 *  silent takeover could cut off another operator's in-progress test with no feedback at all;
 *  rejecting forces an explicit {@code /div holdthrottle stop} from whoever already holds it
 *  first, which is the safer, less surprising behavior for a tool whose whole point is
 *  controlling a vehicle a human may be relying on mid-test. The SAME player re-issuing the
 *  command on their OWN already-held vehicle is NOT treated as a conflict - that is a single
 *  operator adjusting their own test's duration, not two holds racing each other, so it simply
 *  replaces their own prior hold.</li>
 * </ul>
 *
 * <p><b>Jira 58258 (two further real bugs found reviewing commit fb1b9ff):</b>
 * <ul>
 *  <li>{@link #startCommand} overwrote {@code holds}/{@link #heldSeats} directly for the
 *  issuing player's UUID, bypassing {@link #releaseHold} entirely - the SAME player switching
 *  to a genuinely DIFFERENT vehicle and re-issuing before {@link #tick}'s next pass orphaned the
 *  OLD vehicle at whatever throttle value it last had, since nothing ever told its setter
 *  {@code 0.0}. Fixed via {@link #installHold}, now the ONE place a hold is ever installed -
 *  it always releases (zeroing) any pre-existing hold for that UUID FIRST, then installs the
 *  new one, whether the replaced target was the same vehicle or a different one.</li>
 *  <li>{@link #tick} checked whether the hold had run out BEFORE ever writing the current
 *  tick's own throttle value, so a hold started with {@code ticks=1} expired and released on its
 *  very first tick with the real throttle setter never once called with {@code 1.0} - the
 *  requested tick count did not match what was actually written. Fixed via {@link
 *  #applyTickToHold}, which now writes {@code 1.0} for the current tick unconditionally before
 *  deciding whether the hold has run out, so {@code ticks=N} performs exactly {@code N} real
 *  {@code 1.0} writes for every {@code N >= 1}.</li>
 * </ul>
 *
 * <p><b>Jira comment 58261 (one further real bug found reviewing commit 904c007):</b>
 * <ul>
 *  <li>{@link #applyTickToHold} wrote {@code 1.0} for the final tick AND the release
 *  {@code 0.0} inside the SAME {@code ServerTickEvent.Post} invocation. {@code ServerTickEvent
 *  .Post} is registered (see {@code DynamicImmersiveVehicles}) to fire AFTER entity/physics
 *  ticking has already run for that same tick - confirmed by this codebase's own comments on
 *  that exact ordering ({@code RampSeamFixtureProbe}: "{@code ServerTickEvent.Post} fires after
 *  the real per-tick physics/log output"; {@code BuoyantHitchProbe}: "{@code ServerTickEvent
 *  .Post}, i.e. AFTER entity ticking (where both bodies' own {@code step()} already ran...)").
 *  So the real MTS physics step that matters for throttle is whatever value was last written
 *  BEFORE that step ran - i.e. during the PREVIOUS {@code Post} invocation - never a value
 *  written during the {@code Post} invocation that follows it. Writing {@code 1.0} then
 *  immediately {@code 0.0} inside one single {@code Post} call means that {@code 1.0} is never
 *  in place for any real physics step at all - {@code ticks=1} "held" throttle for zero real
 *  physics ticks, even though the setter-call test from Jira 58258 (which only asserts the
 *  SEQUENCE {@code [1.0, 0.0]} of setter calls, never what a physics step sampling the value
 *  BETWEEN callbacks would see) appeared to show it working. Fixed: {@link #applyTickToHold} now
 *  writes {@code 1.0} and leaves it in place across the ENTIRE gap until the next {@code Post}
 *  invocation whenever a real write is still owed; the release-to-{@code 0.0} write for the
 *  final tick is deferred to that NEXT {@code Post} invocation instead, so the physics step that
 *  runs in between - the one BEFORE that next {@code Post} fires - actually sees {@code 1.0} as
 *  its input, for every one of the requested {@code N} ticks, before release ever happens.</li>
 * </ul>
 *
 * <p><b>Jira comment 58321 (John, real Zippy test on exact bdc21c0): the service brake, not the
 * throttle, was the real bug.</b> On the copied 8x8 ramp with the stock GMC Brigadier, {@code
 * /div holdthrottle 100} ran the full 87 captured ticks with {@code throttle=1.0} but {@code
 * drive=0.0} the entire time - {@code PhysicsBridge}'s own diagnostic log line ({@code "drive="
 * +drive+" braking="+braking+...+" brakeActive="+v.brakeVar.isActive+" parkingBrakeActive="
 * +v.parkingBrakeVar.isActive}) showed {@code braking=true}/{@code brakeActive=true} the whole
 * time, with {@code parkingBrakeActive=false} - the PARKING brake was never the issue; the
 * SERVICE brake ({@code brakeVar}) was. Decompiling the exact pinned MTS jar ({@code
 * minecraft-transport-simulator-286703-7926606.jar}, via {@code vineflower}) confirms why: the
 * real, human-facing forward-key path - {@code ControlSystem.controlGroundVehicle}'s
 * non-{@code hasIncrementalThrottle} branch - does TWO sends on every press, not one (confirmed
 * adjacent in the decompiled {@code ControlSystem.java}):
 * <pre>
 * if (throttleRequest != -999.0 &amp;&amp; throttleRequestLastCheck != throttleRequest) {
 *   InterfaceManager.packetInterface.sendToServer(new PacketEntityVariableSet(powered.throttleVar, throttleRequest));
 * }
 * if (throttleRequest &gt; 0.0 &amp;&amp; powered.brakeVar.currentValue &gt; 0.0) {
 *   InterfaceManager.packetInterface.sendToServer(new PacketEntityVariableSet(powered.brakeVar, 0.0));
 * }
 * </pre>
 * A real forward keypress ALWAYS also clears {@code powered.brakeVar} - MTS's own real "is the
 * service brake asserted" {@code ComputedVariable} (public, final, on {@code
 * AEntityVehicleD_Moving}, the exact class that also defines {@code parkingBrakeVar}) - whenever
 * it was nonzero. {@link #startCommand}'s synthetic throttle write (a direct {@code
 * vehicle.throttleVar.setTo(...)} server-side call, bypassing the client {@code ControlSystem}
 * entirely) never went anywhere near that packet path, so a vehicle already braked when the hold
 * started - e.g. parked, or simply never driven since spawn - stayed braked for the hold's
 * entire duration. {@code MultiContactFrictionSolver}'s own per-contact code confirms the
 * consequence: {@code boolean braking = c.brakeMagnitude()>0.0}, and the drive-force branch is
 * reached only in the {@code else} of that exact check - a braked wheel never receives any drive
 * force at all, which is exactly John's own "invalid drive attempt, not evidence of truck slope
 * failure" read of the capture.
 *
 * <p>Fixed, applying the SAME real mechanism a legitimate forward-key press uses (never a
 * vehicle-specific hack, so it applies identically to the Mercedes, the GMC Brigadier, or any
 * other MTS ground vehicle): {@link Hold} now also carries a {@code brakeSetter} (the real
 * {@code vehicle.brakeVar.setTo(value, true)}) and the {@code originalBrakeValue} captured at
 * hold-start. {@link #applyTickToHold} asserts the brake RELEASED ({@code 0.0}) on every tick it
 * writes throttle {@code 1.0} - same tick, same real write, same tick-ordering care already
 * established for throttle (Jira 58261): the final release-worthy write and the actual release
 * are never performed in the same {@code Post} invocation. {@link #releaseHold} - still the ONE
 * place any hold ever actually ends, for every one of the 5 release conditions - now restores
 * {@code brakeVar} to {@code originalBrakeValue} (never a bare {@code 0.0}) in that same call,
 * right alongside the existing throttle-to-{@code 0.0} restore: a vehicle that was legitimately
 * braked (e.g. parked) before the hold started is left exactly as braked as it was once the hold
 * ends - not forced open with no driver, which would be a new runaway-vehicle hazard of its own,
 * the same class of bug this ticket's history (Jira 58252) already fixed once for throttle.
 */
final class ThrottleHoldCommand {
 private ThrottleHoldCommand() {}
 static final int MAX_HOLD_TICKS = 1200; // 60s at 20tps
 private static final Logger LOGGER = LogUtils.getLogger();

 /** Deliberately carries {@code DoubleConsumer}s, never a real {@code EntityVehicleF_Physics}
  * directly - constructing one is infeasible in a plain unit test (same limitation
  * {@code TuningCommand}'s own doc already documents for its identical live-world crossing), so
  * keeping the testable fields (this record) separate from the production-only seat-identity
  * bookkeeping ({@link #heldSeats}) lets {@link #decideAutomaticRelease}/{@link #releaseHold}/
  * {@link #conflictsWithExistingHolder} be exercised directly, for real, with plain capturing
  * fakes in place of a real vehicle's own {@code throttleVar}/{@code brakeVar}.
  *
  * <p>Jira comment 58321: {@code brakeSetter} and {@code originalBrakeValue} are the service-
  * brake half of this same hold - see this class's own top-level doc for why a real forward
  * keypress always also clears MTS's real {@code brakeVar}, and why a synthetic server-side
  * throttle write (this whole class's reason for existing) never did. {@code originalBrakeValue}
  * is captured ONCE, at hold-start ({@link #startCommand}), specifically so {@link #releaseHold}
  * can restore it exactly - never a bare {@code 0.0} - rather than unconditionally leaving a
  * vehicle that was legitimately braked before the hold started unbraked with no driver once the
  * hold ends. The 3-arg constructor below exists ONLY so every pre-existing throttle-only test
  * (predating Jira 58321) keeps compiling unchanged - it installs a real no-op brake setter and
  * {@code originalBrakeValue=0.0}, which is exactly correct for those tests since none of them
  * exercise brake behavior at all. */
 record Hold(DoubleConsumer throttleSetter, DoubleConsumer brakeSetter, double originalBrakeValue,
     ResourceKey<Level> dimension, int remainingTicks) {
  Hold(DoubleConsumer throttleSetter, ResourceKey<Level> dimension, int remainingTicks) {
   this(throttleSetter, ignored -> {}, 0.0, dimension, remainingTicks);
  }
  Hold withRemaining(int r) { return new Hold(throttleSetter, brakeSetter, originalBrakeValue, dimension, r); }
 }
 private static final Map<UUID, Hold> holds = new HashMap<>();
 // Production-only seat-IDENTITY bookkeeping for tick()'s own "still in the SAME controlling
 // seat" check (Jira 58255 - comparing vehicle identity alone was not enough) AND for
 // currentHolderOf's own concurrent-hold guard - kept in lockstep with `holds` (same keys, added/
 // removed together) by start()/releaseHold()/tick() - never read or written anywhere else, and
 // never exposed to the testable Hold record above.
 private static final Map<UUID, PartSeat> heldSeats = new HashMap<>();
 // MINECRAFT-629 Jira comment 58337: a separate, opaque-Object identity of the VEHICLE a
 // player's current hold targets - kept in lockstep with `holds`/`heldSeats` (same keys, added/
 // removed together) by installHold()/releaseHold() - exists ONLY so {@link
 // #resolveOriginalBrakeValue} can tell "this is a same-vehicle replacement" from "this is a
 // genuinely different vehicle" WITHOUT depending on a real {@code PartSeat}/{@code
 // EntityVehicleF_Physics} inside a unit test (neither is constructable there - see this class's
 // test file's own doc). Production passes the real vehicle reference as this identity; tests
 // may pass any plain Object standing in for one.
 private static final Map<UUID, Object> heldVehicleIdentity = new HashMap<>();

 static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
  dispatcher.register(Commands.literal("div")
    .requires(source -> source.hasPermission(2))
    .then(Commands.literal("holdthrottle")
      .then(Commands.literal("stop").executes(ThrottleHoldCommand::stopCommand))
      .then(Commands.argument("ticks", IntegerArgumentType.integer(1, MAX_HOLD_TICKS))
        .executes(ThrottleHoldCommand::startCommand))));
 }

 private static int startCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
  MinecraftServer server = ctx.getSource().getServer();
  if (!ThrottleHoldTestConfig.isEnabled(server)) {
   ctx.getSource().sendFailure(Component.literal("[DIV] This disposable test tool is disabled on this save."
     + " Create " + ThrottleHoldTestConfig.FILE_NAME + " with {\"enabled\": true} directly in THIS save's own"
     + " world folder (not the profile-wide config directory) on a DISPOSABLE test save only - never on a"
     + " real/production save - to enable it."));
   return 0;
  }
  ServerPlayer player = ctx.getSource().getPlayerOrException();
  int ticks = IntegerArgumentType.getInteger(ctx, "ticks");
  PartSeat seat = resolveDriverSeat(player.getVehicle());
  if (seat == null) {
   ctx.getSource().sendFailure(Component.literal("[DIV] You must be in the DRIVER seat of a real vehicle to hold its throttle - a passenger seat cannot."));
   return 0;
  }
  EntityVehicleF_Physics vehicle = seat.vehicleOn;
  UUID uuid = player.getUUID();
  UUID existingHolder = currentHolderOf(vehicle);
  if (conflictsWithExistingHolder(existingHolder, uuid)) {
   ctx.getSource().sendFailure(Component.literal("[DIV] This vehicle already has an active throttle hold from another session."
     + " Ask them to run '/div holdthrottle stop', or wait for it to expire, before starting a new one."));
   return 0;
  }
  // Jira comment 58337: see resolveOriginalBrakeValue's own doc - reading
  // vehicle.brakeVar.currentValue directly HERE, unconditionally, would read the OLD hold's own
  // synthetic 0.0 on a same-vehicle replacement (the OLD hold is still actively suppressing brake
  // every tick at this exact point - installHold has not released it yet).
  double originalBrakeValue = resolveOriginalBrakeValue(uuid, vehicle, vehicle.brakeVar.currentValue);
  installHold(uuid, new Hold(value -> vehicle.throttleVar.setTo(value, true),
      value -> vehicle.brakeVar.setTo(value, true), originalBrakeValue, player.level().dimension(), ticks), seat);
  String vehicleKey = vehicle.definition != null ? vehicle.definition.packID + ":" + vehicle.definition.systemName : "unknown";
  LOGGER.info("[DIV holdThrottle] player=" + player.getGameProfile().getName() + " vehicleKey=" + vehicleKey
    + " ticks=" + ticks + " - starting bounded throttle hold");
  ctx.getSource().sendSuccess(() -> Component.literal("[DIV] Holding throttle for " + ticks + " ticks (" + (ticks / 20.0)
    + "s). Releases automatically on dismount/seat-change/disconnect/world-change/expiry, or run '/div holdthrottle stop'."), true);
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
  * the real throttle back to {@code 0.0} (never merely stops touching it), AND - Jira comment
  * 58321 - restores the real service brake to exactly {@code originalBrakeValue} (the value it
  * held before this hold ever touched it, never a bare {@code 0.0}), for every one of the
  * 5 release conditions this ticket requires: explicit stop calls this directly; {@link #tick}/
  * {@link #onPlayerLoggedOut}/{@link #onPlayerChangedDimension} all funnel dismount/seat-change/
  * disconnect/world-change/expiry through this exact same method, never a separate ad hoc
  * release path. Returns {@code false} if there was no active hold to release - not an error: a
  * player running {@code /div holdthrottle stop} with nothing held, or a disconnect/dimension-
  * change event firing for a player who was never holding one, are both legitimate no-ops here.
  */
 static boolean releaseHold(UUID playerUuid, String reason) {
  Hold h = holds.remove(playerUuid);
  heldSeats.remove(playerUuid);
  heldVehicleIdentity.remove(playerUuid);
  if (h == null) return false;
  h.throttleSetter().accept(0.0);
  // Jira comment 58321: restore the service brake to exactly what it was BEFORE this hold ever
  // touched it - never a bare 0.0 - so a vehicle that was legitimately braked (e.g. parked)
  // before the hold started is not left unbraked with no driver once the hold ends.
  h.brakeSetter().accept(h.originalBrakeValue());
  LOGGER.info("[DIV holdThrottle] released player=" + playerUuid + " reason=" + reason);
  return true;
 }

 /**
  * MINECRAFT-629 Jira comment 58258: {@link #startCommand} used to overwrite {@code holds}/
  * {@link #heldSeats} directly for the issuing player's UUID, with no call through {@link
  * #releaseHold} at all. If the SAME player switched to a genuinely DIFFERENT vehicle (or seat)
  * and ran {@code /div holdthrottle} again before {@link #tick}'s own next pass, the OLD
  * vehicle's throttle setter was simply dropped - never told to go back to {@code 0.0} - leaving
  * it silently orphaned at whatever throttle value it last had. This is the ONE place a new
  * hold is ever installed: it ALWAYS funnels any pre-existing hold for this same UUID through
  * {@link #releaseHold} first (a genuine no-op, by that method's own contract, if there was
  * none) - zeroing the OLD target before the NEW one is tracked at all - then installs the new
  * hold/seat. This applies uniformly whether the replaced hold was for the SAME vehicle (a single
  * operator just adjusting their own test's duration) or a DIFFERENT one (a vehicle switch) -
  * either way the previous throttle setter, if any, is told {@code 0.0} exactly once before the
  * new one starts being driven.
  */
 static void installHold(UUID playerUuid, Hold newHold, PartSeat newSeat) {
  releaseHold(playerUuid, "replaced by new hold");
  holds.put(playerUuid, newHold);
  heldSeats.put(playerUuid, newSeat);
  // Jira comment 58337: track the NEW hold's own vehicle identity (the real vehicle the new
  // seat sits on, or null if there is no seat) so a FUTURE startCommand call's own
  // resolveOriginalBrakeValue can tell a same-vehicle replacement from a genuinely different one.
  heldVehicleIdentity.put(playerUuid, newSeat != null ? newSeat.vehicleOn : null);
 }

 /**
  * Pure (reads only the tracked-hold maps for {@code playerUuid}) - MINECRAFT-629 Jira comment
  * 58337: John's real Zippy report - a same-vehicle replacement (the SAME player re-running
  * {@code /div holdthrottle} on the SAME vehicle while an OLD hold on it is still active) was
  * losing the REAL pre-test baseline brake value. The exact mechanism: {@link #startCommand}
  * used to read {@code vehicle.brakeVar.currentValue} directly, at a point where the OLD hold is
  * STILL actively suppressing brake every tick (clearing it to 0.0) - {@link #installHold}, which
  * actually releases the OLD hold (restoring the real baseline), has not run yet. That read
  * therefore captured the OLD hold's own synthetic 0.0, not the real baseline - and the
  * replacement hold's eventual release (stop/dismount/disconnect/world-change/expiry) then
  * restored 0.0 instead of the real original value.
  *
  * <p>Fixed by never trusting {@code currentBrakeValue} on a same-vehicle replacement: if {@code
  * playerUuid} already has an active hold AND that hold's own tracked vehicle identity ({@link
  * #heldVehicleIdentity}) equals {@code vehicleIdentity}, the NEW hold inherits the OLD hold's own
  * {@code originalBrakeValue} - the real baseline from BEFORE any hold ever touched this vehicle,
  * chained through every replacement no matter how many times the command is re-run. A hold for a
  * genuinely DIFFERENT vehicle (identity mismatch), or no existing hold at all, must NOT reuse
  * that baseline - it falls through to {@code currentBrakeValue}, a fresh read of the real
  * current brake value, exactly as before 58337.
  */
 static double resolveOriginalBrakeValue(UUID playerUuid, Object vehicleIdentity, double currentBrakeValue) {
  Hold existingHold = holds.get(playerUuid);
  Object existingVehicleIdentity = heldVehicleIdentity.get(playerUuid);
  return (existingHold != null && existingVehicleIdentity != null && existingVehicleIdentity.equals(vehicleIdentity))
      ? existingHold.originalBrakeValue()
      : currentBrakeValue;
 }

 /** Pure - the one existing holder, if any, actually CONFLICTS with a new request from
  * {@code requestingPlayer}. {@code null} (nothing currently holds the target vehicle) never
  * conflicts; the SAME player re-issuing on their own already-held vehicle never conflicts
  * either (a single operator adjusting their own test, not two holds racing) - see this class's
  * own doc for why a genuine conflict (a DIFFERENT player) is rejected outright rather than
  * silently superseded. */
 static boolean conflictsWithExistingHolder(UUID existingHolderOrNull, UUID requestingPlayer) {
  return existingHolderOrNull != null && !existingHolderOrNull.equals(requestingPlayer);
 }

 /** The player currently holding a throttle hold on {@code vehicle}, if any - a plain linear
  * scan over {@link #heldSeats} (never more than a small handful of real, simultaneous, human-
  * driven test sessions at once, so this is not a hot-path concern) rather than a second,
  * separately-maintained reverse-index map that could drift out of sync with {@link #holds}/
  * {@link #heldSeats} on its own. */
 private static UUID currentHolderOf(EntityVehicleF_Physics vehicle) {
  for (var entry : heldSeats.entrySet()) {
   if (entry.getValue().vehicleOn == vehicle) return entry.getKey();
  }
  return null;
 }

 enum ReleaseReason { DISCONNECT, WORLD_CHANGE, DISMOUNT, EXPIRY }

 /**
  * Pure decision logic - never touches a real player/vehicle/seat/{@code ComputedVariable}, so
  * it is directly unit-testable with plain booleans, no live world needed at all.
  * <p>{@code playerOnline}: is the holding player still connected to this server right now (a
  * fresh lookup by UUID every tick, never a cached {@code ServerPlayer} reference - a stale
  * reference could stay non-null across a disconnect/reconnect and silently keep holding for
  * the WRONG session). {@code sameDimension}: is that player still in the exact dimension the
  * hold started in. {@code stillInExpectedDriverSeat}: re-resolving "what SEAT is this player
  * in right now, and is it still the controlling/driver seat" via the SAME
  * {@link #resolveDriverSeat} the hold started with, compared by IDENTITY against the specific
  * {@code PartSeat} the hold is actually for (Jira 58255 - comparing only the VEHICLE was not
  * enough) - covers a clean dismount (resolves to {@code null}), moving to a DIFFERENT seat on
  * the SAME vehicle including driver-to-passenger or passenger-to-driver (resolves to a
  * different {@code PartSeat}, or to {@code null} if the new seat is not a controller seat), and
  * moving to a different vehicle entirely, all identically: any of these means this specific
  * hold no longer matches what the player is currently doing.
  */
 static ReleaseReason decideAutomaticRelease(boolean playerOnline, boolean sameDimension, boolean stillInExpectedDriverSeat) {
  if (!playerOnline) return ReleaseReason.DISCONNECT;
  if (!sameDimension) return ReleaseReason.WORLD_CHANGE;
  if (!stillInExpectedDriverSeat) return ReleaseReason.DISMOUNT;
  return null;
 }

 /**
  * Registered on {@code ServerTickEvent.Post}. Re-derives every input {@link
  * #decideAutomaticRelease} needs FRESH, every tick, from the live server/player/seat state -
  * never from anything captured once at hold-start - so a player who reconnects as a genuinely
  * different session, or whose current seat changes mid-hold (Jira 58255), can never be mistaken
  * for the same still-valid hold. Iterates a snapshot of the key set (not the live map)
  * specifically so {@link #releaseHold} - called from inside this same loop - can safely remove
  * entries without a {@code ConcurrentModificationException}.
  */
 static void tick(MinecraftServer server) {
  if (holds.isEmpty()) return;
  for (UUID playerUuid : List.copyOf(holds.keySet())) {
   Hold h = holds.get(playerUuid);
   if (h == null) continue; // already released earlier in this same pass (e.g. by a reentrant event) - defensive, should not happen
   ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
   boolean playerOnline = player != null;
   boolean sameDimension = playerOnline && player.level().dimension().equals(h.dimension());
   PartSeat expectedSeat = heldSeats.get(playerUuid);
   boolean stillInExpectedDriverSeat = playerOnline && expectedSeat != null && expectedSeat.vehicleOn != null
     && expectedSeat.vehicleOn.isValid && resolveDriverSeat(player.getVehicle()) == expectedSeat;
   ReleaseReason reason = decideAutomaticRelease(playerOnline, sameDimension, stillInExpectedDriverSeat);
   if (reason != null) { releaseHold(playerUuid, reason.toString()); continue; }
   applyTickToHold(playerUuid, h);
  }
 }

 /**
  * MINECRAFT-629 Jira comment 58261: {@code remainingTicks() <= 0} is the "already wrote this
  * hold's final {@code 1.0}, nothing left to write - release for real now" state. A hold is
  * NEVER released by writing its final {@code 1.0} and {@code 0.0} inside the same {@code
  * ServerTickEvent.Post} invocation (see this class's own doc for why that is observably
  * equivalent to never holding throttle at all, for any real physics step) - instead, the tick
  * that writes the LAST requested {@code 1.0} leaves the hold tracked with {@code remainingTicks
  * == 0} and does nothing else; only the NEXT {@code Post} invocation - one full physics step
  * later - performs the actual release ({@code 0.0}) via {@link #releaseHold}. This is the same
  * reason {@link #tick}'s automatic-release checks (disconnect/world-change/seat-change) are
  * unaffected: those already release immediately through {@link #releaseHold} the instant they
  * fire, with no pending-write state to defer, exactly as before.
  */
 static void applyTickToHold(UUID playerUuid, Hold h) {
  if (h.remainingTicks() <= 0) {
   releaseHold(playerUuid, ReleaseReason.EXPIRY.toString());
   return;
  }
  h.throttleSetter().accept(1.0);
  // Jira comment 58321: assert the service brake RELEASED on the exact same tick throttle=1.0
  // is written - the same real mechanism a legitimate forward keypress uses (see this class's
  // own top-level doc) - with the same tick-ordering care as the throttle write itself: this
  // happens every tick a real 1.0 is owed, never deferred, so the brake is actually released for
  // every physics step the hold is supposed to cover, not merely on the first tick.
  h.brakeSetter().accept(0.0);
  holds.put(playerUuid, h.withRemaining(h.remainingTicks() - 1));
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
  * {@code PartSeat} they occupy, WITHOUT yet checking whether it is the controlling/driver seat.
  * Decompiling the exact pinned MTS jar ({@code mcinterface1211.WrapperEntity#setRiding})
  * confirms a rider does NOT vanilla-mount the vehicle's own wrapper entity directly: MTS spawns
  * a SEPARATE per-rider proxy entity ({@code BuilderEntityLinkedSeat}, whose own public
  * {@code entity} field points at the actual MTS part/seat being ridden) and vanilla-mounts the
  * player on THAT proxy instead - confirmed via that exact class's own decompiled fields/
  * constructor. This checks for that proxy first and unwraps its {@code entity} field directly
  * (a public field, no reflection needed); only falls back to
  * {@link TuningCommand#wrappedMtsEntity} for a hypothetical direct-mount case this repo has no
  * way to verify is unreachable in every real MTS vehicle configuration. Never throws -
  * degrades to {@code null} for anything else, or for a resolved part that is not a seat at all.
  */
 private static PartSeat resolveRiddenSeat(Entity ridden) {
  if (ridden == null) return null;
  Object mtsEntity;
  if (ridden instanceof mcinterface1211.BuilderEntityLinkedSeat seatProxy) {
   mtsEntity = seatProxy.entity;
  } else {
   mtsEntity = TuningCommand.wrappedMtsEntity(ridden);
  }
  return mtsEntity instanceof PartSeat seat ? seat : null;
 }

 /**
  * MINECRAFT-629 Jira 58255: the actual CONTROLLING/driver seat the player is in right now, or
  * {@code null} if they are not seated at all, or are seated in a non-controller (passenger)
  * seat - {@code PartSeat.placementDefinition.isController} is MTS's own real, pack-authored
  * "is this specific seat slot the vehicle's driver/controller position" flag (confirmed via the
  * decompiled {@code JSONPartDefinition} field), not inferred or guessed. A passenger seat on
  * the exact same vehicle a driver is also seated in resolves to {@code null} here just as
  * surely as not being seated at all - the ONLY thing this ever returns non-null for is the one
  * real driver seat, which is exactly what {@link #startCommand}/{@link #tick} both need.
  */
 static PartSeat resolveDriverSeat(Entity ridden) {
  PartSeat seat = resolveRiddenSeat(ridden);
  return seat != null && seat.placementDefinition.isController ? seat : null;
 }

 // Package-private test seams - mirrors Overrides#setForTest's own established pattern for
 // exercising static, otherwise-process-lifetime state directly and in isolation.
 static void resetForTest() { holds.clear(); heldSeats.clear(); heldVehicleIdentity.clear(); }
 static void putHoldForTest(UUID playerUuid, Hold hold) { holds.put(playerUuid, hold); }
 static boolean isHeldForTest(UUID playerUuid) { return holds.containsKey(playerUuid); }
 // Jira comment 58337: a real PartSeat/EntityVehicleF_Physics remains infeasible to construct
 // in any unit test (same limitation this class's own test file already documents) - this seam
 // lets a test set the tracked vehicle identity for resolveOriginalBrakeValue directly, using any
 // plain Object as a stand-in for a real vehicle reference.
 static void putHeldVehicleIdentityForTest(UUID playerUuid, Object vehicleIdentity) { heldVehicleIdentity.put(playerUuid, vehicleIdentity); }
}
