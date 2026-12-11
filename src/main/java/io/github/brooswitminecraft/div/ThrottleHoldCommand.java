package io.github.brooswitminecraft.div;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * MINECRAFT-629 (John, Jira comment 58249): Tayne's own remote-control tooling on the real Zippy
 * server cannot hold the throttle (W) key down for a sustained drive test - {@code
 * RampSeamFixtureProbe}'s own bounded-throttle-input routine (holding
 * {@code EntityVehicleF_Physics.throttleVar} at {@code 1.0} for a fixed tick count) already
 * solves exactly this, but that probe only ever drives a SYNTHETIC vehicle it constructs itself
 * over a carved vanilla platform - useless against the REAL, installed merc230/{@code
 * mtsofficialpack:gmcbrig} vehicles on the real Slanted ramp, which this repo has no access to
 * build or terrain-match.
 *
 * <p>This reuses ONLY that one line of drive-input logic -
 * {@code vehicle.throttleVar.setTo(1.0, true)}, held for a bounded number of real ticks, then
 * explicitly released back to {@code 0.0} - as a real, always-registered, permission-gated
 * ({@code /div}'s own existing level-2 operator bar, same as {@link TuningCommand}) in-game
 * command: {@code /div holdthrottle <ticks>} / {@code /div holdthrottle stop}. No synthetic
 * vehicle, no carved terrain, no system-property opt-in flag Tayne would need Zippy's own launch
 * args changed to set (unlike every {@code experimental} package probe in this ticket) - this
 * ships as a normal part of the mod jar and operates on whatever REAL vehicle the commanding
 * player is already riding, on whatever REAL terrain it is already standing on.
 *
 * <p>{@code <target>} is deliberately NOT a selectable entity argument the way
 * {@code /div tuning <target>} is - "the vehicle I, the command sender, am currently riding" is
 * the one real binding Tayne actually needs (mount the real vehicle on the real ramp, then run
 * this), and it reuses {@link TuningCommand#wrappedMtsEntity} - the SAME already-reviewed,
 * never-throwing reflective crossing from a vanilla rider {@code Entity} to the real MTS
 * {@code EntityVehicleF_Physics} - rather than inventing a second one.
 *
 * <p>Bounded and self-releasing: {@link #MAX_HOLD_TICKS} caps a single hold at 60 real seconds
 * (1200 ticks) - long enough to cross a real ramp at a realistic approach speed, short enough
 * that a forgotten/crashed client session can never leave a real vehicle driving unattended
 * indefinitely. {@code /div holdthrottle stop} releases the sender's own held vehicle
 * immediately, and the hold releases itself (throttle explicitly set back to {@code 0.0}, not
 * merely abandoned at whatever it last was) the instant the tick count expires OR the held
 * vehicle becomes invalid (destroyed/unloaded) - checked every tick, before re-applying the
 * hold, never after.
 */
final class ThrottleHoldCommand {
 private ThrottleHoldCommand() {}
 static final int MAX_HOLD_TICKS = 1200; // 60s at 20tps
 private static final Logger LOGGER = LogUtils.getLogger();
 // Keyed by vehicle instance (not player/UUID) - a player dismounting mid-hold must not orphan
 // the hold on whatever they were riding; checking vehicle.isValid every tick (see tick()) is
 // what actually bounds that, not this map's own key choice, but identity keying here means two
 // sequential commands against the SAME still-valid vehicle simply replace the remaining count
 // rather than stacking two independent countdowns against it.
 private static final Map<EntityVehicleF_Physics, Integer> holding = new IdentityHashMap<>();

 static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
  dispatcher.register(Commands.literal("div")
    .requires(source -> source.hasPermission(2))
    .then(Commands.literal("holdthrottle")
      .then(Commands.literal("stop").executes(ThrottleHoldCommand::stop))
      .then(Commands.argument("ticks", IntegerArgumentType.integer(1, MAX_HOLD_TICKS))
        .executes(ThrottleHoldCommand::start))));
 }

 private static int start(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
  ServerPlayer player = ctx.getSource().getPlayerOrException();
  int ticks = IntegerArgumentType.getInteger(ctx, "ticks");
  if (!(TuningCommand.wrappedMtsEntity(player.getVehicle()) instanceof EntityVehicleF_Physics vehicle)) {
   ctx.getSource().sendFailure(Component.literal("[DIV] You must be riding a real vehicle to hold its throttle."));
   return 0;
  }
  holding.put(vehicle, ticks);
  LOGGER.info("[DIV holdThrottle] player=" + player.getGameProfile().getName() + " vehicleKey="
    + (vehicle.definition != null ? vehicle.definition.packID + ":" + vehicle.definition.systemName : "unknown")
    + " ticks=" + ticks + " - starting bounded throttle hold");
  ctx.getSource().sendSuccess(() -> Component.literal("[DIV] Holding throttle for " + ticks + " ticks (" + (ticks / 20.0) + "s). Run '/div holdthrottle stop' to cancel early."), true);
  return 1;
 }

 private static int stop(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
  ServerPlayer player = ctx.getSource().getPlayerOrException();
  if (!(TuningCommand.wrappedMtsEntity(player.getVehicle()) instanceof EntityVehicleF_Physics vehicle) || holding.remove(vehicle) == null) {
   ctx.getSource().sendFailure(Component.literal("[DIV] No active throttle hold on your current vehicle."));
   return 0;
  }
  vehicle.throttleVar.setTo(0.0, true);
  LOGGER.info("[DIV holdThrottle] player=" + player.getGameProfile().getName() + " - cancelled early, throttle released");
  ctx.getSource().sendSuccess(() -> Component.literal("[DIV] Throttle hold cancelled - released."), true);
  return 1;
 }

 /** Registered on {@code ServerTickEvent.Post} by {@code DynamicImmersiveVehicles} - applies the
  * held throttle value fresh every tick (never relies on it "staying set" from a single past
  * write - a real vehicle's own IV/DIV tick logic could otherwise overwrite it in between) and
  * releases (explicit {@code 0.0}, never merely stops touching it) the instant a hold's count
  * expires or its vehicle goes invalid. */
 static void tick() {
  if (holding.isEmpty()) return;
  var it = holding.entrySet().iterator();
  while (it.hasNext()) {
   var entry = it.next();
   EntityVehicleF_Physics vehicle = entry.getKey();
   if (!vehicle.isValid) { it.remove(); continue; }
   int remaining = entry.getValue() - 1;
   if (remaining <= 0) {
    vehicle.throttleVar.setTo(0.0, true);
    LOGGER.info("[DIV holdThrottle] hold expired - throttle released");
    it.remove();
   } else {
    vehicle.throttleVar.setTo(1.0, true);
    entry.setValue(remaining);
   }
  }
 }
}
