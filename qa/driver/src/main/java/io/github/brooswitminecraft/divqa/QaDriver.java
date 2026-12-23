package io.github.brooswitminecraft.divqa;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import mcinterface1211.WrapperPlayer;
import minecrafttransportsimulator.entities.components.AEntityB_Existing;
import minecrafttransportsimulator.entities.instances.AEntityVehicleD_Moving;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.entities.instances.PartEngine;
import minecrafttransportsimulator.entities.instances.PartSeat;
import minecrafttransportsimulator.mcinterface.InterfaceManager;
import minecrafttransportsimulator.packets.instances.PacketPartEngine;
import minecrafttransportsimulator.systems.ConfigSystem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * QA-only typed commands that start and drive an Immersive Vehicles vehicle for the person sitting
 * in its driver seat, for test clients whose input tool can't hold a key down.
 *
 * <p>Why typed commands: IV reads its vehicle keys (W, U, R, N...) by asking GLFW whether the key
 * is down at the moment it checks, once per client tick ({@code ControlSystem.ControlsKeyboard#isPressed}
 * calls {@code InterfaceInput#isKeyPressed}, which is {@code glfwGetKey}). A press and release that
 * both land between two checks is never seen. Vanilla chat reads typed characters as events, so a
 * typed command arrives however briefly each key is pressed.
 *
 * <p>Nothing here moves the vehicle. Every step goes through IV's own server-side state, the same
 * state IV's own controls change:
 * <ul>
 *  <li>{@code /divqa start} does what IV's autostart does when a driver sits down
 *   ({@code PartSeat#setRider} with {@code autostartEng} on): request neutral, send the engine's
 *   {@code AS_ON} signal (server runs {@code PartEngine#autoStartEngine}, clients get the same
 *   packet IV forwards), and release the parking brake. IV then runs the electric starter until the
 *   engine catches, using fuel and battery as usual.</li>
 *  <li>{@code /divqa drive} shifts from neutral into first with {@code PartEngine#shiftUp} (what
 *   IV's own shift request does on the server) and holds {@code throttleVar} at a fixed value for a
 *   fixed number of ticks, then sets throttle to 0 and {@code brakeVar} to full. Engine power, gears,
 *   tires and DIV's physics do the rest.</li>
 * </ul>
 *
 * <p>Off unless the JVM is started with {@code -Ddivqa.driver=true}: without it no command is
 * registered and nothing ticks. Each command acts only on the vehicle whose driver seat the person
 * running it is sitting in.
 */
final class QaDriver {
 static final String ENABLE_PROPERTY = "divqa.driver";
 static final String TAG = "[DIV QA driver] ";
 static final Logger LOGGER = LoggerFactory.getLogger("divqadriver");
 /** How long {@code /divqa start} watches for the engine to catch before reporting why it didn't. */
 static final int START_WATCH_TICKS = 200;

 private record Seat(ServerPlayer player, WrapperPlayer wrapper, PartSeat seat, EntityVehicleF_Physics vehicle) {
  boolean stillSeated() {
   return !player.isRemoved() && vehicle.isValid && wrapper.getEntityRiding() == seat;
  }
 }

 private static final class StartWatch {
  final Seat seat;
  int ticks;
  StartWatch(Seat seat) { this.seat = seat; }
 }

 private record Drive(Seat seat, DriveSession session) {}

 private static final Map<UUID, StartWatch> STARTS = new HashMap<>();
 private static final Map<UUID, Drive> DRIVES = new HashMap<>();

 private QaDriver() {}

 static boolean enabled() { return Boolean.getBoolean(ENABLE_PROPERTY); }

 static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
  dispatcher.register(Commands.literal("divqa")
    .then(Commands.literal("status").executes(QaDriver::status))
    .then(Commands.literal("start").executes(QaDriver::start))
    .then(Commands.literal("drive")
      .executes(ctx -> drive(ctx, DriveSession.DEFAULT_THROTTLE, DriveSession.DEFAULT_TICKS))
      .then(Commands.argument("throttle", DoubleArgumentType.doubleArg(0.01, 1))
        .executes(ctx -> drive(ctx, DoubleArgumentType.getDouble(ctx, "throttle"), DriveSession.DEFAULT_TICKS))
        .then(Commands.argument("ticks", IntegerArgumentType.integer(1, DriveSession.MAX_TICKS))
          .executes(ctx -> drive(ctx, DoubleArgumentType.getDouble(ctx, "throttle"), IntegerArgumentType.getInteger(ctx, "ticks"))))))
    .then(Commands.literal("stop").executes(QaDriver::stop)));
 }

 // ---- commands ----

 /** The driver seat the command's sender sits in, or null after telling them why not. */
 private static Seat seatOf(CommandContext<CommandSourceStack> ctx) {
  ServerPlayer player = ctx.getSource().getPlayer();
  if (player == null) {
   ctx.getSource().sendFailure(Component.literal("Run /divqa as a player sitting in a vehicle's driver seat."));
   return null;
  }
  WrapperPlayer wrapper = WrapperPlayer.getWrapperFor(player);
  AEntityB_Existing riding = wrapper.getEntityRiding();
  if (!(riding instanceof PartSeat seat) || seat.vehicleOn == null) {
   ctx.getSource().sendFailure(Component.literal("You aren't sitting in a vehicle."));
   return null;
  }
  if (!seat.placementDefinition.isController) {
   ctx.getSource().sendFailure(Component.literal("This isn't the driver seat. Sit in the seat that shows the gauges."));
   return null;
  }
  return new Seat(player, wrapper, seat, seat.vehicleOn);
 }

 private static int status(CommandContext<CommandSourceStack> ctx) {
  Seat s = seatOf(ctx);
  if (s == null) return 0;
  String line = describe(s.vehicle);
  LOGGER.info(TAG + "status player=" + s.player.getScoreboardName() + " " + line + " " + pose(s.vehicle));
  tell(s.player, line);
  return 1;
 }

 private static int start(CommandContext<CommandSourceStack> ctx) {
  Seat s = seatOf(ctx);
  if (s == null) return 0;
  EntityVehicleF_Physics v = s.vehicle;
  if (v.engines.isEmpty()) { tell(s.player, "This vehicle has no engine."); return 0; }
  if (!v.canPlayerStartEngines(s.wrapper)) {
   tell(s.player, "IV won't let you start this vehicle: the server requires its key in your hand.");
   return 0;
  }
  if (!v.isCreative && ConfigSystem.settings.general.fuelUsageFactor.value != 0 && v.fuelTank.getFluidLevel() == 0) {
   tell(s.player, "The fuel tank is empty, so IV won't start it. Drive in creative mode, or fuel the car first.");
   return 0;
  }
  int requested = 0;
  for (PartEngine engine : v.engines) {
   if (engine.running) continue;
   // Same requests IV's autostart sends from PartSeat#setRider, done here on the server.
   if (!v.definition.motorized.isAircraft) engine.shiftNeutralVar.toggle(true);
   engine.autoStartEngine();
   InterfaceManager.packetInterface.sendToAllClients(new PacketPartEngine(engine, PacketPartEngine.Signal.AS_ON));
   requested++;
  }
  boolean releasedParkingBrake = false;
  if (v.parkingBrakeVar.isActive) {
   v.parkingBrakeVar.toggle(true);
   releasedParkingBrake = true;
  }
  LOGGER.info(TAG + "start player=" + s.player.getScoreboardName() + " key=" + key(v) + " enginesStarting=" + requested
    + " releasedParkingBrake=" + releasedParkingBrake + " " + describe(v) + " " + pose(v));
  if (requested == 0) {
   tell(s.player, "Engine running already." + (releasedParkingBrake ? " Parking brake released." : "") + " Ready for /divqa drive.");
   return 1;
  }
  STARTS.put(s.player.getUUID(), new StartWatch(s));
  tell(s.player, "Starting the engine with IV's starter" + (releasedParkingBrake ? ", parking brake released" : "") + ". Wait for \"Engine running\".");
  return 1;
 }

 private static int drive(CommandContext<CommandSourceStack> ctx, double throttle, int ticks) {
  Seat s = seatOf(ctx);
  if (s == null) return 0;
  EntityVehicleF_Physics v = s.vehicle;
  boolean allRunning = !v.engines.isEmpty();
  double lowestGear = 0;
  for (PartEngine engine : v.engines) {
   allRunning &= engine.running;
   lowestGear = Math.min(lowestGear, engine.currentGearVar.currentValue);
  }
  String refusal = DriveSession.refusal(new DriveSession.Precheck(true, v.engines.size(), allRunning, lowestGear,
    v.parkingBrakeVar.isActive, v.brakeVar.currentValue > 0, DRIVES.containsKey(s.player.getUUID())));
  DriveSession session = DriveSession.of(throttle, ticks);
  if (refusal == null && session == null) refusal = "Throttle must be above 0 and at most 1, ticks 1 to " + DriveSession.MAX_TICKS + ".";
  if (refusal != null) {
   LOGGER.info(TAG + "drive refused player=" + s.player.getScoreboardName() + " reason=\"" + refusal + "\" " + describe(v));
   tell(s.player, refusal);
   return 0;
  }
  // Neutral to first through IV's own server-side shift, as IV does for a shift-up request.
  for (PartEngine engine : v.engines) {
   if (engine.currentGearVar.currentValue == 0 && !engine.shiftUp()) {
    tell(s.player, "IV refused to shift into first. Stop the car and try again.");
    LOGGER.info(TAG + "drive refused player=" + s.player.getScoreboardName() + " reason=shift " + describe(v));
    return 0;
   }
  }
  v.throttleVar.setTo(session.throttle, true);
  DRIVES.put(s.player.getUUID(), new Drive(s, session));
  LOGGER.info(TAG + "drive start player=" + s.player.getScoreboardName() + " key=" + key(v) + " throttle=" + num(session.throttle)
    + " ticks=" + session.ticks + " " + describe(v) + " " + pose(v));
  tell(s.player, "Driving: throttle " + num(session.throttle) + " for " + session.ticks + " ticks, then the brake. Don't touch W or S.");
  return 1;
 }

 private static int stop(CommandContext<CommandSourceStack> ctx) {
  ServerPlayer player = ctx.getSource().getPlayer();
  if (player == null) { ctx.getSource().sendFailure(Component.literal("Run /divqa as a player.")); return 0; }
  Drive d = DRIVES.get(player.getUUID());
  if (d == null || !d.session.holding()) { tell(player, "No drive is running."); return 0; }
  applyStop(d, "command");
  return 1;
 }

 // ---- ticking ----

 static void serverTick() {
  for (Iterator<StartWatch> it = STARTS.values().iterator(); it.hasNext();) {
   StartWatch w = it.next();
   EntityVehicleF_Physics v = w.seat.vehicle;
   w.ticks++;
   boolean running = !v.engines.isEmpty() && v.engines.stream().allMatch(e -> e.running);
   if (!w.seat.stillSeated()) {
    it.remove();
    LOGGER.info(TAG + "start abandoned reason=dismount " + describe(v));
   } else if (running) {
    it.remove();
    LOGGER.info(TAG + "engine running afterTicks=" + w.ticks + " " + describe(v));
    tell(w.seat.player, "Engine running (" + rpm(v) + " rpm). Ready for /divqa drive.");
   } else if (w.ticks >= START_WATCH_TICKS) {
    it.remove();
    LOGGER.info(TAG + "start failed afterTicks=" + w.ticks + " " + describe(v));
    tell(w.seat.player, "The engine didn't catch in " + START_WATCH_TICKS / 20 + " s. " + describe(v)
      + ". A battery at 1 or below can't turn IV's starter.");
   }
  }
  for (Iterator<Drive> it = DRIVES.values().iterator(); it.hasNext();) {
   Drive d = it.next();
   EntityVehicleF_Physics v = d.seat.vehicle;
   if (!v.isValid) { it.remove(); continue; }
   boolean running = !v.engines.isEmpty() && v.engines.stream().allMatch(e -> e.running);
   DriveSession.Step step = d.session.step(new DriveSession.Reading(d.seat.stillSeated(), running,
     v.brakeVar.currentValue > 0, v.parkingBrakeVar.isActive, v.axialVelocity));
   switch (step.action()) {
    case HOLD -> v.throttleVar.setTo(d.session.throttle, true);
    case STOP -> logStop(d, step.reason());
    case FINISHED -> {
     LOGGER.info(TAG + "drive end reason=" + step.reason() + " heldTicks=" + step.heldTicks() + " " + describe(v) + " " + pose(v));
     if (!d.seat.player.isRemoved()) tell(d.seat.player, "Stopped. Drive finished.");
     it.remove();
    }
    case SETTLE, NONE -> { }
   }
  }
 }

 /** Stop requested by {@code /divqa stop}: end the hold now, then settle like any other stop. */
 private static void applyStop(Drive d, String reason) {
  d.session.forceStop();
  logStop(d, reason);
 }

 private static void logStop(Drive d, String reason) {
  EntityVehicleF_Physics v = d.seat.vehicle;
  v.throttleVar.setTo(0, true);
  v.brakeVar.setTo(AEntityVehicleD_Moving.MAX_BRAKE, true);
  LOGGER.info(TAG + "drive stop reason=" + reason + " heldTicks=" + d.session.heldTicks() + " " + describe(v) + " " + pose(v));
  if (!d.seat.player.isRemoved()) tell(d.seat.player, "Throttle off, brake on (" + reason + ").");
 }

 static void forgetAll() {
  STARTS.clear();
  DRIVES.clear();
 }

 // ---- text ----

 private static void tell(ServerPlayer player, String text) {
  player.sendSystemMessage(Component.literal("[DIV QA] " + text));
 }

 private static String key(EntityVehicleF_Physics v) {
  return v.definition == null ? "?" : v.definition.packID + ":" + v.definition.systemName;
 }

 private static String rpm(EntityVehicleF_Physics v) {
  StringBuilder b = new StringBuilder();
  for (PartEngine e : v.engines) { if (b.length() > 0) b.append('/'); b.append(Math.round(e.rpm)); }
  return b.toString();
 }

 /** Engine, brake and fuel state in one line, for chat and the log. */
 static String describe(EntityVehicleF_Physics v) {
  StringBuilder b = new StringBuilder();
  int i = 0;
  for (PartEngine e : v.engines) {
   b.append("engine").append(i++).append("[running=").append(e.running)
     .append(" rpm=").append(Math.round(e.rpm))
     .append(" gear=").append(Math.round(e.currentGearVar.currentValue))
     .append(" magneto=").append(e.magnetoVar.isActive)
     .append(" starter=").append(e.electricStarterVar.isActive).append("] ");
  }
  if (i == 0) b.append("engines=none ");
  b.append("throttle=").append(num(v.throttleVar.currentValue))
    .append(" brake=").append(num(v.brakeVar.currentValue))
    .append(" parkingBrake=").append(v.parkingBrakeVar.isActive)
    .append(" creative=").append(v.isCreative)
    .append(" fuel=").append(num(v.fuelTank.getFluidLevel()))
    .append(" battery=").append(num(v.electricPower))
    .append(" axialVelocity=").append(num(v.axialVelocity));
  return b.toString();
 }

 /** Where the vehicle is and which way it faces, so A and B runs can be checked for the same start. */
 static String pose(EntityVehicleF_Physics v) {
  return "pos=" + num(v.position.x) + "," + num(v.position.y) + "," + num(v.position.z)
    + " angles=" + num(v.orientation.angles.x) + "," + num(v.orientation.angles.y) + "," + num(v.orientation.angles.z);
 }

 static String num(double d) { return String.format(Locale.ROOT, "%.4f", d); }
}
