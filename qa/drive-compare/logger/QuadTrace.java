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

    private void before(ServerTickEvent.Pre event) {
        before = began;
        began = System.nanoTime();
    }

    private void after(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        double work = (System.nanoTime() - began) / 1e6;
        double gap = before == 0 ? 0 : (began - before) / 1e6;
        tick++;
        int count = 0;
        EntityVehicleF_Physics car = null;
        EntityVehicleF_Physics trailer = null;
        for (EntityVehicleF_Physics found : WrapperWorld.getWrapperFor(server.overworld()).getEntitiesOfType(EntityVehicleF_Physics.class)) {
            if (found.definition.motorized.isTrailer) {
                trailer = found;
                continue;
            }
            count++;
            car = found;
        }
        if (car == null) {
            return;
        }
        age++;
        if (age == 20) {
            fit(car);
        }
        String tow = System.getenv("TRY_TRAILER");
        if (tow != null && !tow.isEmpty()) {
            if (age == 50) {
                bringTrailer(car, tow, server);
            }
            if (age == 60 && trailer != null) {
                fit(trailer);
            }
            if (age >= 75 && age <= 200 && age % 5 == 0 && trailer != null && car.towingConnections.isEmpty()) {
                couple(car, trailer);
            }
            if (age == 120 && trailer != null) {
                describe(trailer);
            }
        }
        if (age == 80) {
            seat(car, server);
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
                        if (hitch.type.equals(hookup.type) && hitch.type.startsWith("trailer")) {
                            return new Object[] {group, hitch.pos, hookup.pos};
                        }
                    }
                }
            }
        }
        return null;
    }

    private static void bringTrailer(EntityVehicleF_Physics car, String name, MinecraftServer server) {
        for (AItemPack<?> item : PackParser.getAllItemsForPack(name.split(":")[0], true)) {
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
                say("trailer " + name + " at " + at.x + " " + at.y + " " + at.z + " truck at " + car.position.x + " " + car.position.y + " " + car.position.z);
                return;
            }
        }
        say("no trailer named " + name);
    }

    private static void couple(EntityVehicleF_Physics car, EntityVehicleF_Physics trailer) {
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
        say("coupled: " + car.towingConnections.size());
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

    /** A vehicle from the creative tab may come without parts: add the ones its own pack names as defaults. */
    private static void fit(EntityVehicleF_Physics car) {
        for (int slot = 0; slot < car.definition.parts.size(); slot++) {
            JSONPartDefinition place = car.definition.parts.get(slot);
            boolean needed = place.isController || place.types.stream().anyMatch(type -> type.startsWith("ground_") || type.startsWith("engine_"));
            if (car.partsInSlots.get(slot) != null || !needed) {
                continue;
            }
            String name = place.defaultPart;
            if (name == null || !name.contains(":")) { // a car sold without wheels or seats: the first medium wheel or seat of its own pack that fits
                AItemPart best = null;
                for (String pack : List.of(car.definition.packID, "mtsofficialpack")) {
                    for (AItemPack<?> item : PackParser.getAllItemsForPack(pack, true)) {
                        if (item instanceof AItemPart part && part.isPartValidForPackDef(place, car.subDefinition, true)
                                && (best == null || part.definition.systemName.contains("wheelmedium") && !best.definition.systemName.contains("wheelmedium"))) {
                            best = part;
                        }
                    }
                    if (best != null) {
                        break;
                    }
                }
                boolean fits = best != null && car.addPartFromStack(best.getNewStack(null), null, slot, false, false) != null;
                say("no default for slot " + slot + " " + place.types + ", chose " + (best == null ? "nothing" : best.definition.systemName) + ": " + fits);
                continue;
            }
            boolean done = false;
            for (AItemPack<?> item : PackParser.getAllItemsForPack(name.split(":")[0], true)) {
                if (!done && item instanceof AItemPart part && part.definition.systemName.equals(name.split(":")[1]) && part.isPartValidForPackDef(place, car.subDefinition, false)) {
                    done = car.addPartFromStack(part.getNewStack(null), null, slot, false, false) != null;
                }
            }
            say("fitted " + name + " in slot " + slot + ": " + done);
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
            say("part " + part.getClass().getSimpleName() + " " + part.definition.systemName + " mass " + part.getMass() + " at " + at.x + " " + at.y + " " + at.z + more);
        }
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

    private static void say(String text) {
        System.out.println("QUAD " + text);
    }
}
