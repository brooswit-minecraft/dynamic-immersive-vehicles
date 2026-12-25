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
import java.util.concurrent.CompletableFuture;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.RegisterEvent;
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
    private int same;
    private String last;

    public QuadTrace(IEventBus bus) throws IOException {
        bus.addListener(RegisterEvent.class, event -> event.register(Registries.CHUNK_GENERATOR,
                ResourceLocation.fromNamespaceAndPath("sickostest", "grades"), () -> Grades.CODEC));
        out = new PrintWriter("quad-trace.csv", "UTF-8");
        out.println("tick,ms,gapMs,workMs,vehicles,x,y,z,noseUp,rollDeg,upY,yaw,speed,throttle,brake,parked,gear,rpm,target,force,grounded,mass,steer");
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
        if (tick % 100 == 0) {
            ground(server.overworld());
        }
        int count = 0;
        EntityVehicleF_Physics car = null;
        for (EntityVehicleF_Physics found : WrapperWorld.getWrapperFor(server.overworld()).getEntitiesOfType(EntityVehicleF_Physics.class)) {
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
        if (age == 80) {
            seat(car, server);
        }
        if (age == 120) {
            describe(car);
        }
        PartEngine engine = car.engines.isEmpty() ? null : car.engines.get(0);
        var o = car.orientation;
        out.println(String.format(Locale.ROOT, "%d,%d,%.1f,%.1f,%d,%.4f,%.4f,%.4f,%.2f,%.2f,%.4f,%.1f,%.4f,%.2f,%.2f,%s,%.0f,%.0f,%.0f,%.3f,%d,%.1f,%.2f",
                tick, (began - born) / 1000000, gap, work, count, car.position.x, car.position.y, car.position.z,
                Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, o.m12)))), Math.toDegrees(Math.atan2(o.m10, o.m11)), o.m11,
                Math.toDegrees(Math.atan2(o.m02, o.m22)), car.axialVelocity, car.throttleVar.currentValue, car.brakeVar.currentValue,
                car.parkingBrakeVar.isActive, engine == null ? 0 : engine.currentGearVar.currentValue, engine == null ? 0 : engine.rpm,
                number(engine, "engineTargetRPM"), number(engine, "engineForceValue"),
                car.groundDeviceCollective.groundedGroundDevices.size(), car.currentMass, steer(car)));
        out.flush();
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

    /** The top of what a body can really stand on, along the middle of the lane and both sides of it. */
    private void ground(ServerLevel level) {
        StringBuilder all = new StringBuilder();
        for (int x : new int[] {168, 170, 172, 174}) {
            StringBuilder lane = new StringBuilder();
            for (int z = 992; z < 1152; z++) {
                BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(x, 0, z);
                if (!level.isLoaded(at)) {
                    say("GROUND unloaded " + z);
                    return;
                }
                double top = Double.NaN;
                for (int y = 185; y > 150; y--) {
                    BlockState state = level.getBlockState(at.setY(y));
                    VoxelShape shape = state.getCollisionShape(level, at);
                    if (!shape.isEmpty()) {
                        top = y + shape.max(net.minecraft.core.Direction.Axis.Y);
                        break;
                    }
                }
                lane.append(String.format(Locale.ROOT, "%.4f ", top - 160));
            }
            all.append("PROFILE x=" + x + " " + lane + "\n");
        }
        String hash = Integer.toHexString(all.toString().hashCode());
        same = hash.equals(last) ? same + 1 : 0;
        last = hash;
        if (same == 6) {
            all.toString().lines().forEach(QuadTrace::say);
        }
        say("GROUND " + hash);
    }

    private static void say(String text) {
        System.out.println("QUAD " + text);
    }

    /** Land as a generator makes it, whole blocks only: flat, 1 up in 10 for 60 blocks, flat, 1 up in 5 for 40 blocks, flat. */
    static final class Grades extends ChunkGenerator {
        static final MapCodec<Grades> CODEC = BiomeSource.CODEC.fieldOf("biome_source").xmap(Grades::new, land -> land.biomeSource);

        Grades(BiomeSource biomes) {
            super(biomes);
        }

        /** The first free y of the column. */
        static int height(int z) {
            int tenth = Math.clamp(Math.floorDiv(z - 1000, 10) + (z >= 1000 ? 1 : 0), 0, 6);
            int fifth = Math.clamp(Math.floorDiv(z - 1080, 5) + (z >= 1080 ? 1 : 0), 0, 8);
            return 160 + tenth + fifth;
        }

        private static BlockState block(int y, int height) {
            return (y == height - 1 ? Blocks.GRASS_BLOCK : y >= height - 4 ? Blocks.DIRT : Blocks.STONE).defaultBlockState();
        }

        @Override
        protected MapCodec<? extends ChunkGenerator> codec() {
            return CODEC;
        }

        @Override
        public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState random, StructureManager structures, ChunkAccess chunk) {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int z = chunk.getPos().getMinBlockZ(); z <= chunk.getPos().getMaxBlockZ(); z++) {
                int height = height(z);
                for (int x = chunk.getPos().getMinBlockX(); x <= chunk.getPos().getMaxBlockX(); x++) {
                    for (int y = chunk.getMinBuildHeight(); y < height; y++) {
                        chunk.setBlockState(at.set(x, y, z), block(y, height), false);
                    }
                }
            }
            return CompletableFuture.completedFuture(chunk);
        }

        @Override
        public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes, StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {
        }

        @Override
        public void buildSurface(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk) {
        }

        @Override
        public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        }

        @Override
        public void createStructures(RegistryAccess registries, ChunkGeneratorStructureState state, StructureManager structures, ChunkAccess chunk, StructureTemplateManager templates) {
        }

        @Override
        public void spawnOriginalMobs(WorldGenRegion level) {
        }

        @Override
        public int getGenDepth() {
            return 384;
        }

        @Override
        public int getSeaLevel() {
            return 63;
        }

        @Override
        public int getMinY() {
            return -64;
        }

        @Override
        public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
            return height(z);
        }

        @Override
        public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
            int height = height(z);
            BlockState[] column = new BlockState[height - level.getMinBuildHeight()];
            for (int i = 0; i < column.length; i++) {
                column[i] = block(level.getMinBuildHeight() + i, height);
            }
            return new NoiseColumn(level.getMinBuildHeight(), column);
        }

        @Override
        public void addDebugScreenInfo(List<String> lines, RandomState random, BlockPos at) {
        }
    }
}
