package sickostest;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Locale;
import mcinterface1211.WrapperPlayer;
import mcinterface1211.WrapperWorld;
import minecrafttransportsimulator.baseclasses.ComputedVariable;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.entities.instances.APart;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.entities.instances.PartEngine;
import minecrafttransportsimulator.entities.instances.PartGroundDevice;
import minecrafttransportsimulator.entities.instances.PartSeat;
import minecrafttransportsimulator.items.components.AItemPack;
import minecrafttransportsimulator.items.components.AItemPart;
import minecrafttransportsimulator.jsondefs.JSONPartDefinition;
import minecrafttransportsimulator.packloading.PackParser;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Throwaway: writes what the server's one vehicle does every tick. It fits wheels and a seat and seats the driver, then only reads. */
@Mod("sickostestquadtrace")
public final class QuadTrace {
    private final long born = System.nanoTime();
    private PrintWriter out;
    private long began;
    private long before;
    private int tick;
    private int age;

    public QuadTrace() throws IOException {
        out = new PrintWriter("quad-trace.csv", "UTF-8");
        out.println("tick,ms,gapMs,workMs,vehicles,x,y,z,noseUp,rollDeg,upY,yaw,speed,throttle,brake,parked,gear,rpm,target,force,grounded,mass,steer,towing,tx,ty,tz,tnose,troll,tupY,tyaw,tgrounded,tmass");
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, this::before);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::after);
    }

    private final boolean air = "1".equals(System.getenv("TRY_AIR"));
    private int flying = -1;
    private boolean apart;
    private boolean again;
    private boolean other;
    private EntityVehicleF_Physics second; // for the plan "dense": one like it that stands across the blocks, 40 blocks ahead

    private static void phase(String name, int tick) {
        try (var file = new java.io.FileWriter("air-phases.txt", true)) {
            file.write(name + " " + tick + "\n");
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    /** An aircraft's own schedule: at rest with the engines off, then a taxi, a turn and a stop. The controls are set here every tick. */
    private void pilot(EntityVehicleF_Physics craft) {
        int since = age + 1;
        if (since >= 120 && since < 380) {
            craft.throttleVar.setTo(0, false);
            craft.brakeVar.setTo(0, false);
            craft.parkingBrakeVar.setTo(since < 280 ? 0 : 1, false);
        }
        if (since == 120) phase("start", tick);
        if (since == 279) phase("rest", tick);
        if (since == 379) phase("parked", tick);
        if (flying < 0 && since > 380 && new java.io.File("air-go").exists()) {
            flying = 0;
            phase("engines-idle", tick);
            for (APart part : craft.allParts) {
                if (part instanceof PartEngine engine) {
                    say("AIR engine running=" + engine.running + " rpm=" + engine.rpm + " at " + engine.localOffset.x + " " + engine.localOffset.y + " " + engine.localOffset.z);
                }
            }
        }
        if (flying >= 0 && plan != null) {
            flying++;
            fly(craft);
        } else if (flying >= 0) {
            flying++;
            craft.parkingBrakeVar.setTo(0, false);
            craft.throttleVar.setTo(flying <= 220 && !String.valueOf(System.getenv("TRY_NAME")).startsWith("bell") ? .4 : 0, false);
            craft.brakeVar.setTo(flying > 220 ? 1 : 0, false);
            craft.rudderInputVar.setTo(flying > 120 && flying <= 180 ? 20 : 0, false);
            craft.elevatorInputVar.setTo(0, false);
            craft.aileronInputVar.setTo(0, false);
            if (flying == 120) phase("taxi", tick);
            if (flying == 180) phase("rudder-right", tick);
            if (flying == 220) phase("straight", tick);
            if (flying == 380) phase("brake", tick);
            if (flying == 382) phase("end", tick);
        }
    }

    private final String plan = System.getenv("TRY_AIR_PLAN") == null || System.getenv("TRY_AIR_PLAN").isEmpty() ? null : System.getenv("TRY_AIR_PLAN");
    private String state = "";
    private int since, steady;
    private double restY, lastX, lastY, lastZ, lastNose, lastRoll, lastYaw, trim, power, top, line;

    private void go(String next) {
        phase(state, tick);
        say("PLAN " + state + " -> " + next + " at tick " + tick);
        state = next;
        since = steady = 0;
    }

    private static double within(double value, double least, double most) {
        return Math.max(least, Math.min(most, value));
    }

    private static double turn(double degrees) {
        return ((degrees + 540) % 360 + 360) % 360 - 180;
    }

    /** The landing gear, up (1) or down (0), if this one's folds. */
    private boolean gear(EntityVehicleF_Physics craft, double up) {
        for (Class<?> type = craft.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() == ComputedVariable.class && field.getName().toLowerCase(Locale.ROOT).contains("retractgear")) {
                    try {
                        field.setAccessible(true);
                        ((ComputedVariable) field.get(craft)).setTo(up, false);
                        return true;
                    } catch (ReflectiveOperationException error) {
                        throw new IllegalStateException(error);
                    }
                }
            }
        }
        return false;
    }

    /** Sets another one like it on the ground 40 blocks ahead, turned by 45 degrees, so that the box around its hull holds the most blocks. */
    private void across(EntityVehicleF_Physics craft) {
        for (AItemPack<?> item : items(craft.definition.packID)) {
            if (second == null && item instanceof minecrafttransportsimulator.items.instances.ItemVehicle vehicle && vehicle.definition.systemName.equals(craft.definition.systemName)) {
                var player = WrapperPlayer.getWrapperFor(net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayers().get(0));
                EntityVehicleF_Physics made = new EntityVehicleF_Physics(craft.world, player, vehicle, null);
                made.position.set(craft.position.x, craft.position.y + .1, craft.position.z + 40);
                made.prevPosition.set(made.position);
                var o = made.orientation;
                o.m00 = o.m22 = Math.cos(Math.PI / 4);
                o.m02 = Math.sin(Math.PI / 4);
                o.m20 = -o.m02;
                o.m01 = o.m10 = o.m12 = o.m21 = 0;
                o.m11 = 1;
                made.prevOrientation.set(o);
                second = made;
                craft.world.spawnEntity(made);
                made.addPartsPostAddition(player, null);
            }
        }
        say("REFIT second one stands: " + (second != null));
    }

    private double fromX, fromY, fromZ, most, least, fastest;

    /** Builds what stands around the craft while its skids are off, and takes the last thing away. */
    private void around(EntityVehicleF_Physics craft, String where) {
        var level = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer().overworld();
        if (where.startsWith("dense")) { // layered blocks of all heights, stacked everywhere the turned hull isn't
            var block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("dynamicterrain:layered_sandstone"));
            var layers = (net.minecraft.world.level.block.state.properties.IntegerProperty) block.getStateDefinition().getProperty("layers");
            var o = craft.orientation;
            // the whole hull is one box around all of these, so no block may stand inside that
            double left = 1.3, right = -1.3, back = 1.3, front = -1.3;
            for (var group : craft.definition.collisionGroups) for (var box : group.collisions) {
                left = Math.min(left, box.pos.x - box.width / 2); right = Math.max(right, box.pos.x + box.width / 2);
                back = Math.min(back, box.pos.z - box.width / 2); front = Math.max(front, box.pos.z + box.width / 2);
            }
            for (var place : craft.definition.parts) {
                left = Math.min(left, place.pos.x - .5); right = Math.max(right, place.pos.x + .5);
                back = Math.min(back, place.pos.z - .5); front = Math.max(front, place.pos.z + .5);
            }
            int laid = 0, highest = layers.getPossibleValues().stream().mapToInt(n -> n).max().orElse(1);
            for (int bx = (int) Math.floor(craft.position.x) - 16; bx <= craft.position.x + 16; bx++) for (int bz = (int) Math.floor(craft.position.z) - 16; bz <= craft.position.z + 16; bz++) {
                double dx = bx + .5 - craft.position.x, dz = bz + .5 - craft.position.z, across = dx * o.m00 + dz * o.m20, along = dx * o.m02 + dz * o.m22;
                boolean hull = across > left - .9 && across < right + .9 && along > back - .9 && along < front + .9; // half a block's diagonal and a little room
                for (int y = 160; y <= 165 && !hull; y++) {
                    level.setBlock(new net.minecraft.core.BlockPos(bx, y, bz), block.defaultBlockState().setValue(layers, 1 + Math.floorMod(bx * 7 + bz * 5 + y * 3, highest)), 2);
                    laid++;
                }
            }
            say("REFIT built " + where + ": " + laid + " layered blocks, it stands at " + craft.position.y + " turned " + Math.toDegrees(Math.atan2(o.m02, o.m22)));
            return;
        }
        int cx = (int) Math.floor(craft.position.x), cz = (int) Math.floor(craft.position.z);
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        for (int dx = -5; dx <= 5; dx++) for (int dz = -10; dz <= 6; dz++) {
            for (int y = 160; y <= 166; y++) {
                var at = new net.minecraft.core.BlockPos(cx + dx, y, cz + dz);
                boolean wall = where.equals("wall") && Math.abs(dx) == 3 && Math.abs(dz) <= 2 && y <= 162; // five blocks apart, for a hull 3.4 wide
                boolean roof = where.equals("roof") && y == 163 && Math.abs(dx) <= 2 && Math.abs(dz) <= 3;
                boolean bud = where.equals("bud") && y == 163 && dx == 0 && dz == 1; // half a block wide, three sixteenths high
                level.setBlock(at, wall ? stone : roof ? net.minecraft.world.level.block.Blocks.IRON_TRAPDOOR.defaultBlockState().setValue(net.minecraft.world.level.block.TrapDoorBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP)
                        : bud ? net.minecraft.world.level.block.Blocks.SMALL_AMETHYST_BUD.defaultBlockState().setValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING, net.minecraft.core.Direction.DOWN) : air, 2);
            }
            if (where.equals("slope")) { // the ground sinks ahead of it, half a block in two
                int halves = (dz + 10) / 2;
                for (int y = 154; y <= 159; y++) {
                    int free = halves - 2 * (159 - y); // half blocks missing from this one
                    level.setBlock(new net.minecraft.core.BlockPos(cx + dx, y, cz + dz), free <= 0 ? stone : free == 1 ? net.minecraft.world.level.block.Blocks.SMOOTH_STONE_SLAB.defaultBlockState() : air, 2);
                }
            }
        }
        say("REFIT built " + where + " around " + cx + " " + cz + ", it stands at " + craft.position.y);
    }

    /** One step of a pilot who only moves the ordinary controls, as Immersive Vehicles' own keys do. */
    private void fly(EntityVehicleF_Physics craft) {
        var o = craft.orientation;
        double x = craft.position.x, y = craft.position.y, z = craft.position.z;
        double nose = Math.toDegrees(Math.asin(within(o.m12, -1, 1))), roll = Math.toDegrees(Math.atan2(o.m10, o.m11)), yaw = Math.toDegrees(Math.atan2(o.m02, o.m22));
        if (state.isEmpty()) {
            state = "waggle";
            restY = lastY = y;
            lastX = x;
            line = x > 193 ? 215 : x < 150 ? 130 : 171;
            lastZ = z;
            lastNose = nose;
            lastRoll = roll;
            lastYaw = yaw;
            power = .6;
        }
        since++;
        double speed = 20 * Math.sqrt((x - lastX) * (x - lastX) + (z - lastZ) * (z - lastZ)), climb = 20 * (y - lastY), high = y - restY;
        double ahead = 20 * (z - lastZ), right = -20 * (x - lastX), noseRate = nose - lastNose, rollRate = roll - lastRoll, yawRate = turn(yaw - lastYaw);
        top = Math.max(top, high);
        double throttle = 0, brake = 0, elevator = 0, aileron = 0, rudder = 0;
        double side = x - line; // to the left of the line, as +z is ahead
        if (state.equals("waggle")) { // every surface moves, every tick, while it stands
            elevator = 20 * Math.sin(since * .5);
            aileron = 20 * Math.sin(since * .4);
            rudder = 20 * Math.sin(since * .3);
            brake = 1;
            if (plan.equals("dense") && since == 1) across(craft);
            if (second != null && since % 10 == 5 && since < 40) fit(second);
            if (since == 100) go(plan.equals("fly") || plan.equals("turn") ? "run-up" : plan.equals("taxi") ? "taxi" : plan.equals("tail") ? "up-the-ramp" : plan.equals("gear") ? "gear-up" : plan.equals("refit") ? "off-level" : plan.equals("dense") ? "off-dense1" : "spin-up");
        } else if (state.equals("gear-up") || state.equals("gear-down")) {
            brake = 1;
            boolean has = gear(craft, state.equals("gear-up") ? 1 : 0);
            if (since == 1) say("PLAN folding gear: " + has);
            if (since == 200) go(state.equals("gear-up") ? "gear-down" : "end");
        } else if (state.startsWith("off-") || state.startsWith("on-")) { // the skids or wheels come off, and go on again
            brake = 1;
            EntityVehicleF_Physics one = second != null ? second : craft;
            double px = one.position.x, py = one.position.y, pz = one.position.z;
            String where = state.substring(state.indexOf('-') + 1);
            if (since == 1 || state.startsWith("on-") ? since <= 60 || since >= 138 : since >= 157) {
                var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
                say(String.format(Locale.ROOT, "REFITTICK %s %d server=%d world=%d %.4f %.4f %.4f %.3f %.3f", state, since, server.getTickCount(), server.overworld().getGameTime(), one.position.x, one.position.y, one.position.z, one.orientation.angles.x, one.orientation.angles.z));
            }
            if (state.startsWith("off-")) {
                if (since == 1) {
                    for (APart part : one.allParts) if (part instanceof PartEngine engine) engine.magnetoVar.setTo(0, false);
                    for (APart part : new java.util.ArrayList<>(one.partsInSlots)) {
                        if (part != null && part.placementDefinition.types.stream().anyMatch(type -> type.startsWith("ground_"))) {
                            say("REFIT " + where + " takes off " + part.definition.systemName);
                            one.removePart(part, false, false);
                        }
                    }
                }
                if (since == 100) around(one, where);
                if (since == 160) go("on-" + where);
            } else {
                if (since == 1) {
                    fromX = px;
                    fromY = py;
                    fromZ = pz;
                    most = least = py;
                    fastest = 0;
                    fit(one);
                }
                most = Math.max(most, py);
                least = Math.min(least, py);
                fastest = Math.max(fastest, Math.sqrt(speed * speed + climb * climb));
                if (since == 140) {
                    say(String.format(Locale.ROOT, "REFIT %s y=%.3f to %.3f, highest %.3f lowest %.3f, moved %.3f %.3f, at most %.2f m/s, nose %.1f roll %.1f", where, fromY, py, most, least, px - fromX, pz - fromZ, fastest, Math.toDegrees(Math.asin(within(one.orientation.m12, -1, 1))), Math.toDegrees(Math.atan2(one.orientation.m10, one.orientation.m11))));
                    go(where.equals("level") ? "off-wall" : where.equals("wall") ? "off-roof" : where.equals("roof") ? "off-bud" : where.equals("bud") ? "off-slope" : where.startsWith("dense") && !where.equals("dense5") ? "off-dense" + (where.charAt(5) - '0' + 1) : "end");
                }
            }
        } else if (state.equals("up-the-ramp")) { // up a slope, and back down by its own weight, tail first
            throttle = within(.5 * (2.5 - speed), 0, 1);
            rudder = within(2 * yaw + side * 2, -30, 30);
            if (high > 1.6 || since > 500) go("back-into-the-wall");
        } else if (state.equals("back-into-the-wall")) {
            if (since == 1) for (APart part : craft.allParts) if (part instanceof PartEngine engine) engine.magnetoVar.setTo(0, false); // an idling propeller still pulls
            if (since > 700) go("end");
        } else if (state.equals("taxi") || state.startsWith("turn-") || state.equals("ahead")) { // about the field at a walk to a run, the nose wheel hard over
            throttle = power = within(power + .01 * (4 - speed) - (since == 1 && state.equals("taxi") ? .5 : 0), 0, 1);
            rudder = state.equals("turn-left") ? -20 : state.equals("turn-right") ? 20 : 0;
            if (since == 120) go(state.equals("taxi") ? "turn-left" : state.equals("turn-left") ? "ahead" : state.equals("ahead") ? "turn-right" : "stand");
        } else if (state.equals("stand")) {
            brake = 1;
            if (since == 120) go("end");
        } else if (state.equals("run-up")) {
            throttle = within(since / 40.0, 0, 1);
            rudder = within(2 * yaw + side + 8 * yawRate, -30, 30);
            double lift = 9;
            elevator = speed > 9 ? within(1.2 * (lift - nose) - 8 * noseRate, -15, 15) : 0;
            aileron = within(-1.5 * roll - 10 * rollRate, -20, 20);
            if (high > 2) go("climb");
            if (since > 700) go("never-off");
        } else if (state.equals("climb") || state.startsWith("level") || state.startsWith("bank-") || state.equals("descend")) {
            double wantedClimb = state.equals("descend") ? (high > 3 ? -1.8 : -.7) : within((14 - high) * .4, -1.5, 2.5);
            boolean landing = state.equals("descend") && high < 4;
            trim = within(trim + .02 * (wantedClimb - climb), -4, 10);
            double wantedNose = within(trim + (wantedClimb - climb), landing ? -2 : -6, landing ? 8 : 11);
            double firm = within(196 / (speed * speed), .2, 1); // the tail bites harder the faster it flies
            elevator = within(firm * (1.2 * (wantedNose - nose) - 8 * noseRate), -15, 15);
            double wantedRoll = state.equals("bank-left") ? 15 : state.equals("bank-right") ? -15 : within(.8 * yaw + .3 * side - .8 * right * .3, -12, 12);
            aileron = within(1.5 * (wantedRoll - roll) - 10 * rollRate, -20, 20);
            rudder = state.startsWith("bank-") ? 0 : within(.5 * yaw + 6 * yawRate, -15, 15);
            double wantedSpeed = state.equals("descend") ? 18 : 26;
            power = within(power + .003 * (wantedSpeed - speed), 0, 1);
            throttle = within(power + .12 * (wantedSpeed - speed) - (state.equals("descend") && climb > wantedClimb + .5 ? .3 : 0), 0, 1);
            if (landing) throttle = power = 0; // as a pilot does over the runway: no power, and the nose up as the speed goes
            if (state.equals("climb") && (high > 12 || since > 200)) go("level");
            else if (state.equals("level")) {
                boolean folds = since == 5 ? gear(craft, 1) : since == 65 && gear(craft, 0);
                if (since == 5) say("PLAN folding gear in the air: " + folds);
                steady = Math.abs(climb) < .25 ? steady + 1 : 0;
                if (since >= 125 && steady >= 80 || since == 400) go(plan.equals("turn") ? "bank-left" : "descend");
            } else if (state.startsWith("bank-") && since == 45) go(state.equals("bank-left") ? "bank-right" : "level-again");
            else if (state.equals("level-again") && since == 140) go("descend");
            else if (state.equals("descend") && (high < .15 || since > 700)) {
                say(String.format(Locale.ROOT, "PLAN down=%s at %.1f m/s, sinking %.2f m/s, nose %.1f roll %.1f", high < .15, speed, -climb, nose, roll));
                go(high < .15 ? "roll-out" : "never-down");
            }
        } else if (state.equals("roll-out") || state.equals("never-off") || state.equals("never-down")) {
            elevator = within(2 * (1 - nose) - 12 * noseRate, -15, 15);
            aileron = within(-1.5 * roll - 10 * rollRate, -20, 20);
            rudder = within(2 * yaw + side + 8 * yawRate, -20, 20);
            brake = since > 20 ? 1 : 0;
            if (since > 300) go("end");
        } else if (state.equals("spin-up") || state.equals("to-its-place") || state.equals("hover") || state.equals("tail-to-the-wall") || state.equals("forward") || state.equals("let-down") || state.equals("shut-down")) {
            // a helicopter: the throttle for its height, a leaning rotor for its place
            double wantedHigh = state.equals("let-down") ? high - 1 : 5;
            double wantedClimb = state.equals("let-down") ? (high > 1.5 ? -1 : -.5) : within((wantedHigh - high) * .5, -1, 1.5);
            double wantedZ = state.equals("tail-to-the-wall") ? 979 : 992;
            if (high > .3 || !state.equals("spin-up")) {
                power = within(power + .004 * (wantedClimb - climb), 0, 1);
                throttle = within(power + .08 * (wantedClimb - climb), 0, 1);
            } else {
                throttle = power = within(since / 600.0, 0, 1);
            }
            double wantedAhead = within((wantedZ - z) * .4, -1.2, 1.2), wantedRight = within((x - line) * .4, -1.2, 1.2);
            double wantedNose = within(-2 * (wantedAhead - ahead), -6, 6), wantedRoll = within(2 * (wantedRight - right), -6, 6);
            if (high > .3) {
                // Immersive Vehicles alone turns at once with the stick; a body with weight needs the turn stopped
                double slow = String.valueOf(System.getenv("TRY_RUN")).startsWith("iv") ? 1 : 9;
                elevator = within(.6 * (wantedNose - nose) - slow * noseRate, -20, 20);
                aileron = within(.6 * (wantedRoll - roll) - slow * rollRate, -20, 20);
                rudder = within(yaw + (slow > 1 ? 9 : 1) * yawRate, -20, 20);
            }
            if (state.equals("spin-up") && high > 4) go("to-its-place");
            else if (state.equals("to-its-place") || state.equals("forward")) { // it hovers, and comes down, only once it holds its place
                steady = Math.abs(z - wantedZ) < 1 && Math.abs(ahead) < .3 && Math.abs(right) < .3 && Math.abs(climb) < .2 ? steady + 1 : 0;
                if (steady >= 20 || since > 600) go(state.equals("forward") ? "let-down" : "hover");
            }
            else if (state.equals("spin-up") && since > 1300) go("shut-down");
            else if (state.equals("hover") && since > 150) go("tail-to-the-wall");
            else if (state.equals("tail-to-the-wall") && since > 300) go("forward");
            else if (state.equals("let-down") && (high < .1 || since > 500)) go("shut-down");
            else if (state.equals("shut-down")) {
                throttle = 0;
                brake = since > 20 ? 1 : 0; // skids slide like a wheel rolls until somebody brakes, by Immersive Vehicles alone too
                if (since > 200) go("end");
            }
        } else if (state.equals("end")) {
            brake = 1;
            if (since == 2) {
                say("PLAN highest " + top + " ends " + high + " up, nose " + nose + " roll " + roll + " yaw " + yaw);
                phase("end", tick);
            }
        }
        if (since % 10 == 0 && !state.equals("end")) {
            say(String.format(Locale.ROOT, "FLY %s t=%d x=%.2f high=%.2f z=%.2f nose=%.1f roll=%.1f yaw=%.1f speed=%.1f climb=%.2f thr=%.2f el=%.1f ail=%.1f rud=%.1f", state, since, x, high, z, nose, roll, yaw, speed, climb, throttle, elevator, aileron, rudder));
        }
        if (since % 25 == 0) {
            for (APart part : craft.allParts) {
                if (part instanceof minecrafttransportsimulator.entities.instances.PartPropeller propeller) {
                    say(String.format(Locale.ROOT, "PROP %s rotor=%s diameter=%s rpm=%.1f pitch=%.2f pull-speed=%.3f air-speed=%.3f thr=%.2f factor=%.4f mass=%.0f", part.definition.systemName, propeller.definition.propeller.isRotor, propeller.definition.propeller.diameter,
                            number(propeller, "currentRPM"), number(propeller, "currentPitch"), number(propeller, "desiredLinearVelocity"), number(propeller, "airstreamLinearVelocity"), throttle, craft.speedFactor, craft.currentMass));
                } else if (part instanceof PartEngine engine) {
                    say(String.format(Locale.ROOT, "ENG running=%s rpm=%.0f own-motion=%.3f vehicle-motion=%.3f", engine.running, engine.rpm, engine.motion.length(), craft.motion.length()));
                }
            }
        }
        craft.parkingBrakeVar.setTo(0, false);
        craft.throttleVar.setTo(throttle, false);
        craft.brakeVar.setTo(brake, false);
        craft.elevatorInputVar.setTo(elevator, false);
        craft.aileronInputVar.setTo(aileron, false);
        craft.rudderInputVar.setTo(rudder, false);
        lastX = x;
        lastY = y;
        lastZ = z;
        lastNose = nose;
        lastRoll = roll;
        lastYaw = yaw;
    }

    /** After its chunk was unloaded and loaded again the second one is another object: it stands 40 blocks ahead. */
    private boolean isSecond(EntityVehicleF_Physics found) {
        return found == second || "dense".equals(System.getenv("TRY_AIR_PLAN")) && found.position.z > 1005;
    }

    private static final boolean AGAIN = "1".equals(System.getenv("TRY_AGAIN")); // a second start of the server, with nobody on it

    private void before(ServerTickEvent.Pre event) {
        if (AGAIN) return;
        before = began;
        began = System.nanoTime();
        if (air) {
            for (EntityVehicleF_Physics found : WrapperWorld.getWrapperFor(event.getServer().overworld()).getEntitiesOfType(EntityVehicleF_Physics.class)) {
                if (isSecond(found)) continue;
                pilot(found);
            }
        }
    }

    private void after(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        double work = (System.nanoTime() - began) / 1e6;
        double gap = before == 0 ? 0 : (began - before) / 1e6;
        tick++;
        if ((AGAIN || tick % 5 == 0) && new java.io.File("qa-rejoin").exists()) {
            for (EntityVehicleF_Physics one : WrapperWorld.getWrapperFor(server.overworld()).getEntitiesOfType(EntityVehicleF_Physics.class)) {
                say(String.format(Locale.ROOT, "REJOINTICK %d %d %s %.4f %.4f %.4f %.3f %.3f %d tows=%d towed=%b trailers=%d loading=%b", server.getTickCount(), server.overworld().players().size(), one.definition.systemName + (one.position.z > 1005 && (System.getenv("TRY_TRAILER") == null || System.getenv("TRY_TRAILER").isEmpty()) ? "-2" : "-1"),
                        one.position.x, one.position.y, one.position.z, Math.toDegrees(Math.asin(within(one.orientation.m12, -1, 1))), Math.toDegrees(Math.atan2(one.orientation.m10, one.orientation.m11)), one.allParts.size(), one.towingConnections.size(), one.towedByConnection != null, one.towingConnections.stream().map(c -> c.towedVehicle).distinct().count(), one.towingConnections.stream().anyMatch(c -> c.towedVehicle == null)));
            }
            if (tick % 100 == 0) say("REJOINTICK " + server.getTickCount() + " " + server.overworld().players().size() + " alive");
        }
        if (AGAIN) return;
        String phase = refitAt > 0 && tick - refitAt < 130 ? "tow+" + (tick - refitAt) : state.startsWith("on-") && since < 12 || state.startsWith("off-") && (since < 12 || since >= 148) ? state + "+" + since : "";
        if (!phase.isEmpty()) say(String.format(Locale.ROOT, "WORK %s server=%d %.3f ms", phase, server.getTickCount(), work));
        int count = 0;
        EntityVehicleF_Physics car = null;
        EntityVehicleF_Physics trailer = null;
        for (EntityVehicleF_Physics found : WrapperWorld.getWrapperFor(server.overworld()).getEntitiesOfType(EntityVehicleF_Physics.class)) {
            if (found.definition.motorized.isTrailer || (found.definition.packID + ":" + found.definition.systemName).equals(System.getenv("TRY_TRAILER"))) {
                trailer = found;
                continue;
            }
            if (isSecond(found)) continue;
            count++;
            car = found;
        }
        if (car == null) {
            return;
        }
        age++;
        if (age >= 20 && age <= 40 && age % 5 == 0) {
            fit(car);
        }
        String tow = System.getenv("TRY_TRAILER");
        if (tow != null && !tow.isEmpty()) {
            if (age == 50) {
                bringTrailer(car, tow, server);
            }
            if (age >= 55 && age <= 70 && age % 5 == 0 && trailer != null) {
                fit(trailer);
            }
            if (age > 50 && age <= 200 && trailer != null && car.towingConnections.isEmpty()) {
                couple(car, trailer);
            }
            if (!apart && new java.io.File("qa-uncouple").exists()) {
                apart = true;
                int held = car.towingConnections.size();
                if (trailer != null && new java.io.File("qa-gone").exists()) {
                    try {
                        say("boxes gone at tick " + tick + ": " + Class.forName("io.github.brooswitminecraft.div.PhysicsBridge").getMethod("divtLoseBoxes", EntityVehicleF_Physics.class).invoke(null, trailer));
                    } catch (ReflectiveOperationException error) {
                        throw new IllegalStateException(error);
                    }
                }
                if (held > 0) {
                    car.disconnectTrailer(0);
                }
                if (trailer != null) { // as somebody would before letting it go on a slope
                    say("parking brake of the one let go was " + trailer.parkingBrakeVar.isActive);
                    trailer.parkingBrakeVar.setTo(1, false);
                }
                say("uncoupled at tick " + tick + ": " + held + " before, " + car.towingConnections.size() + " after");
            }
            if (!again && trailer != null && new java.io.File("qa-recouple").exists()) {
                again = true;
                say("gap before coupling again: " + gap(car, trailer));
                couple(car, trailer);
                boolean own = !car.towingConnections.isEmpty();
                if (!own) {
                    car.connectTrailer(connection(car, trailer, null), false);
                }
                trailer.parkingBrakeVar.setTo(0, false);
                say("recoupled at tick " + tick + (own ? " the way a player does: " : " directly, as Immersive Vehicles refused: ") + held(car));
            }
            if (!other && trailer != null && new java.io.File("qa-rehook").exists() && !car.towingConnections.isEmpty()) {
                other = true;
                String was = held(car) + " gap " + gap(car, trailer);
                car.disconnectTrailer(0);
                car.connectTrailer(connection(car, trailer, "tow_wheel"), false);
                trailer.parkingBrakeVar.setTo(0, false);
                say("hook changed at tick " + tick + ": " + was + " -> " + held(car));
            }
            if (refitAt == 0 && trailer != null && new java.io.File("qa-refit").exists()) {
                refitAt = tick;
                double last = trailer.partsInSlots.stream().filter(QuadTrace::stands).mapToDouble(part -> part.placementDefinition.pos.z).min().orElse(0);
                for (APart part : new java.util.ArrayList<>(trailer.partsInSlots)) {
                    if (stands(part) && part.placementDefinition.pos.z < last + .1) {
                        say("REFITTOW " + tick + " takes off " + part.definition.systemName + " at z " + part.placementDefinition.pos.z + ", gap " + gap(car, trailer));
                        trailer.removePart(part, false, false);
                    }
                }
            }
            if (refitAt > 0 && (tick == refitAt + 100 || tick == refitAt + 105)) {
                fit(trailer);
                say("REFITTOW " + tick + " puts it on again: " + trailer.partsInSlots.stream().filter(QuadTrace::stands).count() + " wheels, gap " + gap(car, trailer));
            }
            if (refitAt > 0 && tick % 2 == 0 && tick < refitAt + 220) {
                say(String.format(Locale.ROOT, "TOWGAP %d %.4f held=%d", tick - refitAt, gap(car, trailer), car.towingConnections.size()));
            }
            if (age == 120 && trailer != null) {
                describe(trailer);
            }
        }
        jolt(car, server);
        if ("1".equals(System.getenv("TRY_SEEN"))) {
            seen(server, car);
            if (trailer != null) {
                seen(server, trailer);
            }
        }
        if (age == (air ? 385 : 80)) {
            seat(car, server);
            hulls();
        }
        if (age == 120) {
            describe(car);
        }
        PartEngine engine = car.engines.isEmpty() ? null : car.engines.get(0);
        var o = car.orientation;
        out.println(String.format(Locale.ROOT, "%d,%d,%.1f,%.1f,%d,%.4f,%.4f,%.4f,%.2f,%.2f,%.4f,%.1f,%.4f,%.2f,%.2f,%s,%.0f,%.0f,%.0f,%.3f,%d,%.1f,%.2f%s",
                tick, (began - born) / 1000000, gap, work, count, car.position.x, car.position.y, car.position.z,
                Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, o.m12)))), Math.toDegrees(Math.atan2(o.m10, o.m11)), o.m11,
                Math.toDegrees(Math.atan2(o.m02, o.m22)), car.axialVelocity, car.throttleVar.currentValue, car.brakeVar.currentValue,
                car.parkingBrakeVar.isActive, engine == null ? 0 : engine.currentGearVar.currentValue, engine == null ? 0 : engine.rpm,
                number(engine, "engineTargetRPM"), number(engine, "engineForceValue"),
                car.groundDeviceCollective.groundedGroundDevices.size(), car.currentMass, steer(car), towed(car, trailer)));
        out.flush();
    }

    private int refitAt;

    private static boolean stands(APart part) {
        return part != null && part.placementDefinition.types.stream().anyMatch(type -> type.startsWith("ground_"));
    }

    private static void seen(MinecraftServer server, EntityVehicleF_Physics one) {
        say(String.format(Locale.ROOT, "SEENTICK world=%d %s %.4f %.4f %.4f %.3f %.3f %.3f", server.overworld().getGameTime(), one.definition.systemName, one.position.x, one.position.y, one.position.z,
                one.orientation.angles.x, one.orientation.angles.y, one.orientation.angles.z));
    }

    private double[] was;

    /** Whatever stands around a vehicle whose speed changes by more than 3 m/s from one tick to the next. */
    private void jolt(EntityVehicleF_Physics car, MinecraftServer server) {
        double[] now = {car.position.x, car.position.y, car.position.z, 0, 0, 0};
        if (was != null) {
            double change = 0;
            for (int i = 0; i < 3; i++) {
                now[3 + i] = 20 * (now[i] - was[i]);
                change += (now[3 + i] - was[3 + i]) * (now[3 + i] - was[3 + i]);
            }
            if (change > 9 && age > 90) {
                var level = server.overworld();
                var around = new net.minecraft.world.phys.AABB(now[0] - 7, now[1] - 3, now[2] - 7, now[0] + 7, now[1] + 4, now[2] + 7);
                StringBuilder seen = new StringBuilder();
                for (var entity : level.getEntities((net.minecraft.world.entity.Entity) null, around, any -> true)) {
                    seen.append(String.format(Locale.ROOT, " %s(%.1f %.1f %.1f)", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()), entity.getX(), entity.getY(), entity.getZ()));
                }
                int blocks = 0;
                StringBuilder above = new StringBuilder();
                for (var place : net.minecraft.core.BlockPos.betweenClosed((int) Math.floor(around.minX), 160, (int) Math.floor(around.minZ), (int) Math.floor(around.maxX), 164, (int) Math.floor(around.maxZ))) {
                    if (!level.getBlockState(place).isAir() && blocks++ < 12) {
                        above.append(" ").append(place.getX()).append(",").append(place.getY()).append(",").append(place.getZ()).append("=").append(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(place).getBlock()));
                    }
                }
                say(String.format(Locale.ROOT, "JOLT tick %d at %.2f %.2f %.2f from (%.2f %.2f %.2f) to (%.2f %.2f %.2f) m/s, entities:%s blocks above the floor: %d%s", tick, now[0], now[1], now[2], was[3], was[4], was[5], now[3], now[4], now[5], seen, blocks, above));
            }
        }
        was = now;
    }

    private static String towed(EntityVehicleF_Physics car, EntityVehicleF_Physics trailer) {
        if (trailer == null) {
            return ",0,0,0,0,0,0,1,0,0,0";
        }
        var o = trailer.orientation;
        return String.format(Locale.ROOT, ",%d,%.4f,%.4f,%.4f,%.2f,%.2f,%.4f,%.1f,%d,%.1f", car.towingConnections.size(), trailer.position.x, trailer.position.y, trailer.position.z,
                Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, o.m12)))), Math.toDegrees(Math.atan2(o.m10, o.m11)), o.m11,
                Math.toDegrees(Math.atan2(o.m02, o.m22)), trailer.groundDeviceCollective.groundedGroundDevices.size(), trailer.currentMass);
    }

    /** The hitch of the truck and the hookup of the trailer that carry the same type: {group on the truck, truck point, trailer point}. */
    private static Object[] match(EntityVehicleF_Physics car, minecrafttransportsimulator.jsondefs.JSONVehicle trailer) {
        for (int group = 0; group < car.definition.connectionGroups.size(); group++) {
            for (var hitch : car.definition.connectionGroups.get(group).connections) {
                for (var other : trailer.connectionGroups) {
                    for (var hookup : other.connections) {
                        if (hitch.type.equals(hookup.type) && (hitch.type.startsWith("trailer") || hitch.type.equals("tow_bumper"))) {
                            return new Object[] {group, hitch.pos, hookup.pos};
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Blocks between the truck's hitch and the hook of its type on the other one. */
    private static double gap(EntityVehicleF_Physics car, EntityVehicleF_Physics trailer) {
        Object[] pair = match(car, trailer.definition);
        Point3D hitch = ((Point3D) pair[1]).copy();
        hitch.rotate(car.orientation);
        hitch.add(car.position);
        Point3D hook = ((Point3D) pair[2]).copy();
        hook.rotate(trailer.orientation);
        hook.add(trailer.position);
        hook.subtract(hitch);
        return Math.sqrt(hook.x * hook.x + hook.y * hook.y + hook.z * hook.z);
    }

    private static String held(EntityVehicleF_Physics car) {
        if (car.towingConnections.isEmpty()) {
            return "nothing";
        }
        var one = car.towingConnections.get(0);
        return "mounted=" + one.hitchConnection.mounted + " restricted=" + one.hitchConnection.restricted + " " + one.hitchConnection.type + " at " + one.hitchConnection.pos + " holds " + one.hookupConnection.type + " at " + one.hookupConnection.pos;
    }

    /** The truck's own hitch with the hook of that type on the other one, or the hook it already takes when there is none. */
    private static minecrafttransportsimulator.baseclasses.TowingConnection connection(EntityVehicleF_Physics car, EntityVehicleF_Physics trailer, String wanted) {
        Object[] pair = match(car, trailer.definition);
        int[] hitch = place(car, (Point3D) pair[1], null);
        int[] hook = wanted == null ? null : place(trailer, null, wanted);
        if (hook == null) {
            hook = place(trailer, (Point3D) pair[2], null);
        }
        return new minecrafttransportsimulator.baseclasses.TowingConnection(car, hitch[0], hitch[1], trailer, hook[0], hook[1]);
    }

    private static int[] place(EntityVehicleF_Physics vehicle, Point3D at, String type) {
        for (int group = 0; group < vehicle.definition.connectionGroups.size(); group++) {
            var own = vehicle.definition.connectionGroups.get(group).connections;
            for (int i = 0; i < own.size(); i++) {
                if (at != null ? own.get(i).pos == at : own.get(i).type.equals(type)) {
                    return new int[] {group, i};
                }
            }
        }
        return null;
    }

    private void bringTrailer(EntityVehicleF_Physics car, String name, MinecraftServer server) {
        for (AItemPack<?> item : items(name.split(":")[0])) {
            if (item instanceof minecrafttransportsimulator.items.instances.ItemVehicle vehicle && vehicle.definition.systemName.equals(name.split(":")[1])) {
                Object[] pair = match(car, vehicle.definition);
                if (pair == null) {
                    say("nothing couples " + name);
                    return;
                }
                var player = WrapperPlayer.getWrapperFor(server.getPlayerList().getPlayers().get(0));
                EntityVehicleF_Physics made = new EntityVehicleF_Physics(car.world, player, vehicle, null);
                Point3D at = ((Point3D) pair[1]).copy();
                at.subtract((Point3D) pair[2]);
                at.rotate(car.orientation);
                at.add(car.position);
                made.position.set(at);
                made.prevPosition.set(at);
                made.orientation.set(car.orientation);
                made.prevOrientation.set(car.orientation);
                car.world.spawnEntity(made);
                made.addPartsPostAddition(player, null);
                couple(car, made);
                say("trailer " + name + " at " + at.x + " " + at.y + " " + at.z + " truck at " + car.position.x + " " + car.position.y + " " + car.position.z);
                return;
            }
        }
        say("no trailer named " + name);
    }

    private void couple(EntityVehicleF_Physics car, EntityVehicleF_Physics trailer) {
        Object[] pair = match(car, trailer.definition);
        for (Class<?> type = car.getClass(); type != null; type = type.getSuperclass()) {
            for (var method : type.getDeclaredMethods()) {
                if (method.getName().equals("handleConnectionRequest")) {
                    try {
                        method.setAccessible(true);
                        method.invoke(car, car, pair[0]);
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        say("coupling failed: " + error + " " + error.getCause());
                    }
                }
            }
        }
        if (!car.towingConnections.isEmpty() || age % 25 == 0) {
            say("coupled: " + car.towingConnections.size() + " at age " + age);
        }
    }

    private static double steer(EntityVehicleF_Physics car) {
        for (Class<?> type = car.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() == ComputedVariable.class && field.getName().toLowerCase(Locale.ROOT).equals("rudderanglevar")) {
                    try {
                        field.setAccessible(true);
                        return ((ComputedVariable) field.get(car)).currentValue;
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        return Double.NaN;
                    }
                }
            }
        }
        return Double.NaN;
    }

    /** A vehicle from the creative tab may come without parts: add the ones its own pack names as defaults, also on the parts themselves. */
    private static void fit(EntityVehicleF_Physics car) {
        fit(car, car.definition.packID);
        for (APart part : new java.util.ArrayList<>(car.allParts)) {
            fit(part, car.definition.packID);
        }
    }

    private static void fit(minecrafttransportsimulator.entities.components.AEntityF_Multipart<?> host, String own) {
        if (host.definition.parts == null) {
            return;
        }
        for (int slot = 0; slot < host.definition.parts.size(); slot++) {
            JSONPartDefinition place = host.definition.parts.get(slot);
            boolean needed = place.isController || place.types.stream().anyMatch(type -> type.startsWith("ground_") || type.startsWith("engine_") || type.startsWith("propeller"));
            if (host.partsInSlots.get(slot) != null || !needed && place.defaultPart == null) {
                continue;
            }
            String name = place.defaultPart;
            boolean done = false;
            if (name != null && name.contains(":")) {
                for (AItemPack<?> item : items(name.split(":")[0])) {
                    if (!done && item instanceof AItemPart part && part.definition.systemName.equals(name.split(":")[1]) && part.isPartValidForPackDef(place, host.subDefinition, false)) {
                        done = host.addPartFromStack(part.getNewStack(null), null, slot, false, false) != null;
                    }
                }
                say("fitted " + name + " in slot " + slot + " of " + host.definition.systemName + ": " + done);
            }
            if (done || !needed) {
                continue;
            }
            boolean rolls = place.types.stream().anyMatch(type -> type.startsWith("ground_wheel"));
            AItemPart best = null; // sold without wheels or seats: the first medium wheel, or else the first part that fits
            String wanted = System.getenv("DIVT_WHEEL") == null || System.getenv("DIVT_WHEEL").isEmpty() ? "wheelmedium" : System.getenv("DIVT_WHEEL");
            for (String pack : List.of(own, "unuparts", "mtsofficialpack")) {
                for (AItemPack<?> item : items(pack)) {
                    if (item instanceof AItemPart part && part.isPartValidForPackDef(place, host.subDefinition, true)
                            && !(rolls && part.definition.systemName.contains("pontoon"))
                            && (best == null || part.definition.systemName.contains(wanted) && !best.definition.systemName.contains(wanted))) {
                        best = part;
                    }
                }
                if (best != null) {
                    break;
                }
            }
            boolean fits = best != null && host.addPartFromStack(best.getNewStack(null), null, slot, false, false) != null;
            say("no default for slot " + slot + " " + place.types + " of " + host.definition.systemName + ", chose " + (best == null ? "nothing" : best.definition.systemName) + ": " + fits);
        }
    }

    /** A pack that isn't installed has no items; Immersive Vehicles throws for it. */
    private static List<AItemPack<?>> items(String pack) {
        try {
            List<AItemPack<?>> found = new java.util.ArrayList<>();
            for (var item : PackParser.getAllItemsForPack(pack, true)) {
                found.add(item);
            }
            return found;
        } catch (NullPointerException absent) {
            return List.of();
        }
    }

    private static void seat(EntityVehicleF_Physics car, MinecraftServer server) {
        for (APart part : car.allParts) {
            if (part instanceof PartSeat seat && seat.placementDefinition.isController) {
                boolean sat = seat.setRider(WrapperPlayer.getWrapperFor(server.getPlayerList().getPlayers().get(0)), true);
                say("driver seated: " + sat);
                return;
            }
        }
        say("no driver seat");
    }

    private static double number(Object from, String name) {
        try {
            Field field = from.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return ((Number) field.get(from)).doubleValue();
        } catch (ReflectiveOperationException | RuntimeException error) {
            return Double.NaN;
        }
    }

    /** The live numbers that decide the forces, once. */
    private static void describe(EntityVehicleF_Physics car) {
        say("vehicle " + car.definition.packID + ":" + car.definition.systemName + " mass " + car.getMass() + variables(car, car.getClass()));
        for (APart part : car.allParts) {
            Point3D at = part.localOffset;
            String more = part instanceof PartGroundDevice || part instanceof PartEngine ? variables(part, part.getClass()) : "";
            if (part instanceof PartGroundDevice wheel) {
                more += " height=" + wheel.getHeight() + " width=" + wheel.getWidth() + " spare=" + wheel.isSpare;
            }
            if (part instanceof PartEngine engine) {
                more += " gearRatios=" + engine.definition.engine.gearRatios;
            }
            say("part " + part.getClass().getSimpleName() + " " + part.definition.systemName + " mass " + part.getMass() + " at " + at.x + " " + at.y + " " + at.z + " really " + really(car, part) + (part.partOn == null ? "" : " on " + part.partOn.definition.systemName + " turned " + part.partOn.localOrientation.angles) + more);
        }
    }

    /** Where the part really is in the vehicle's own frame, from the world positions Immersive Vehicles itself draws. */
    private static String really(EntityVehicleF_Physics car, APart part) {
        Point3D at = part.position.copy().subtract(car.position);
        at.reOrigin(car.orientation);
        return String.format(Locale.ROOT, "%.4f %.4f %.4f", at.x, at.y, at.z);
    }

    private static String variables(Object from, Class<?> type) {
        StringBuilder text = new StringBuilder();
        for (; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                try {
                    if (field.getType() == ComputedVariable.class) {
                        field.setAccessible(true);
                        ComputedVariable value = (ComputedVariable) field.get(from);
                        if (value != null && value.currentValue != 0) {
                            text.append(String.format(Locale.ROOT, " %s=%.4f", field.getName(), value.currentValue));
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException error) {
                    text.append(" ").append(field.getName()).append("=?");
                }
            }
        }
        return text.toString();
    }

    /** Which solid boxes each vehicle has, by what Immersive Vehicles lets them collide with. Numbers only. */
    private static void hulls() {
        var seen = new java.util.HashSet<String>();
        for (String pack : List.of("mtsofficialpack", "unucivil", "iv_tcp_v3_civil", "iv_tcp_v3_utility", "belroftmotors")) {
            for (AItemPack<?> item : items(pack)) {
                if (!(item.definition instanceof minecrafttransportsimulator.jsondefs.JSONVehicle car) || car.collisionGroups == null || !seen.add(pack + car.systemName)) {
                    continue;
                }
                var lows = new java.util.TreeMap<String, String>();
                boolean trailer = car.motorized != null && car.motorized.isTrailer;
                for (var group : car.collisionGroups) {
                    double low = 1e9, high = -1e9, rear = 1e9, front = -1e9;
                    for (var box : group.collisions) {
                        low = Math.min(low, box.pos.y - box.height / 2);
                        high = Math.max(high, box.pos.y + box.height / 2);
                        rear = Math.min(rear, box.pos.z - box.width / 2);
                        front = Math.max(front, box.pos.z + box.width / 2);
                    }
                    String kind = (group.collisionTypes == null ? "null" : new java.util.TreeSet<>(group.collisionTypes.stream().map(type -> type.name().substring(0, 2)).toList()).toString()) + (group.animations == null || group.animations.isEmpty() ? "" : "a");
                    lows.merge(kind, String.format(Locale.ROOT, "%.2f..%.2f/%.1f..%.1f", low, high, rear, front), (a, b) -> trailer ? a + " " + b : Double.parseDouble(a.substring(0, a.indexOf(".."))) <= Double.parseDouble(b.substring(0, b.indexOf(".."))) ? a : b);
                }
                say("hulls " + (trailer ? "TRAILER " : "") + pack + ":" + car.systemName + " " + lows);
            }
        }
    }

    private static void say(String text) {
        System.out.println("QUAD " + text);
    }
}
