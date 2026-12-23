package io.github.brooswitminecraft.div;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * QA-only (PR #65 seam investigation, never merged): the wheel suspension query against the
 * layered sandstone ramp's seam with FIXED, pre-generated collision boxes - no world, no terrain
 * generation. The boxes are the ones Layered Block Slopes built for the seam probe's ramp
 * (layered_sandstone 4/8/12/16 on a stone floor, then stone bricks), copied from the probe's
 * "RAMP cell" log. The ray is cast with vanilla's own block traversal
 * ({@link BlockGetter#traverseBlocks}) and per-cell {@link VoxelShape#clip}, which is exactly
 * what {@code level.clip(ClipContext.Block.COLLIDER, Fluid.NONE)} does for these blocks (their
 * interaction shape is empty and no fluid is involved). Rays start where PhysicsBridge.stepGround
 * starts them (wheel centre plus half the suspension travel along the car's up axis) and run
 * radius + travel along -up, over a sweep of seam positions, start heights (including starts
 * already inside the ramp) and pitches. Each result is checked against the boxes by sampling the
 * segment, so the test proves whether an inside start or a skipped surface can produce a miss.
 */
class FixedSeamShapeQueryTest {
    private static final double S = 1.0 / 16.0;

    /** Collision boxes of the cell at (any x, y, z): floor y=0 stone, ramp cells at y=1. */
    private static final java.util.Map<Long, VoxelShape> SHAPES = new java.util.HashMap<>();

    static VoxelShape shapeAt(BlockPos pos) {
        long key = ((long) pos.getY() << 32) ^ (pos.getZ() & 0xffffffffL);
        VoxelShape cached = SHAPES.get(key);
        if (cached != null) return cached;
        VoxelShape built = buildShape(pos);
        SHAPES.put(key, built);
        return built;
    }

    static VoxelShape buildShape(BlockPos pos) {
        int y = pos.getY(), z = pos.getZ();
        if (y == 0) return Shapes.block();
        if (y != 1) return Shapes.empty();
        return switch (z) {
            case 0 -> union(box(0, 0, 0, 1, 0.0833, 1), box(0, 0, 0.333, 1, 0.2083, 1), box(0, 0, 0.667, 1, 0.3333, 1), box(0.333, 0, 0.333, 0.667, 0.25, 0.667));
            case 1 -> union(box(0, 0, 0, 1, 0.4167, 1), box(0, 0, 0.333, 1, 0.5, 1), box(0, 0, 0.667, 1, 0.5833, 1));
            case 2 -> union(box(0, 0, 0, 1, 0.6667, 1), box(0, 0, 0.333, 1, 0.75, 1), box(0, 0, 0.667, 1, 0.8333, 1));
            case 3 -> union(box(0, 0, 0, 1, 0.9167, 1), box(0, 0, 0.333, 1, 0.9583, 1), box(0, 0, 0.667, 1, 1.0, 1), box(0.333, 0, 0.333, 0.667, 1.0, 0.667));
            default -> z >= 4 ? Shapes.block() : Shapes.empty();
        };
    }

    private static VoxelShape box(double x0, double y0, double z0, double x1, double y1, double z1) { return Shapes.box(x0, y0, z0, x1, y1, z1); }

    private static VoxelShape union(VoxelShape... shapes) {
        VoxelShape out = Shapes.empty();
        for (VoxelShape s : shapes) out = Shapes.or(out, s);
        return out;
    }

    /** level.clip's own algorithm for these blocks. */
    static BlockHitResult clip(Vec3 from, Vec3 to) {
        return BlockGetter.traverseBlocks(from, to, null, (c, pos) -> shapeAt(pos).clip(from, to, pos), c -> {
            Vec3 d = from.subtract(to);
            return BlockHitResult.miss(to, Direction.getNearest(d.x, d.y, d.z), BlockPos.containing(to));
        });
    }

    private static final java.util.Map<Long, List<AABB>> BOXES = new java.util.HashMap<>();

    static List<AABB> boxesAt(BlockPos pos) {
        long key = ((long) pos.getY() << 32) ^ (pos.getZ() & 0xffffffffL);
        return BOXES.computeIfAbsent(key, k -> shapeAt(pos).toAabbs());
    }

    static boolean solidAt(Vec3 p) {
        BlockPos pos = BlockPos.containing(p);
        for (AABB b : boxesAt(pos)) {
            double lx = p.x - pos.getX(), ly = p.y - pos.getY(), lz = p.z - pos.getZ();
            if (lx >= b.minX - 1e-9 && lx <= b.maxX + 1e-9 && ly >= b.minY - 1e-9 && ly <= b.maxY + 1e-9 && lz >= b.minZ - 1e-9 && lz <= b.maxZ + 1e-9) return true;
        }
        return false;
    }

    static double surfaceTop(double x, double z) {
        double best = Double.NaN;
        for (int y = 0; y <= 1; y++) {
            BlockPos pos = BlockPos.containing(x, y, z);
            for (AABB b : boxesAt(pos)) {
                double lx = x - pos.getX(), lz = z - pos.getZ();
                if (lx >= b.minX && lx <= b.maxX && lz >= b.minZ && lz <= b.maxZ) best = Double.isNaN(best) ? y + b.maxY : Math.max(best, y + b.maxY);
            }
        }
        return best;
    }

    @Test
    void wheelQueryNeverMissesTheFixedSeamShapes() throws IOException {
        double travel = 0.3;
        double[] radii = {0.25, 0.33};
        double[] xs = {0.406, 0.5, 0.594, 1.0};
        int casts = 0, insideStarts = 0, insideHits = 0, misses = 0;
        int missFromInside = 0, missThroughBox = 0, hitInAir = 0, insideStartNotInsideHit = 0;
        List<String> examples = new ArrayList<>();
        for (double r : radii) for (double x : xs) for (int iz = -32; iz <= 2 * 64; iz++) {
            double z = iz / 64.0;
            double surf = surfaceTop(x, z);
            // Where the wheel's ray starts relative to the surface under it: from deep inside the
            // ramp (the car sagging into it) to well above (the wheel hanging at full droop).
            for (int ia = -60; ia <= 70; ia += 5) {
                double startAbove = ia / 100.0;
                for (int pd = -20; pd <= 20; pd += 4) {
                    double p = Math.toRadians(pd);
                    Vec3 down = new Vec3(0, -Math.cos(p), -Math.sin(p)); // nose-up pitch tilts -up toward -z
                    double length = r + travel;
                    Vec3 start = new Vec3(x, surf + startAbove, z), end = start.add(down.scale(length));
                    BlockHitResult hit = clip(start, end);
                    casts++;
                    double firstSolid = Double.NaN;
                    for (int k = 0; k <= 600; k++) {
                        double t = k / 600.0;
                        if (solidAt(start.add(down.scale(length * t)))) { firstSolid = t; break; }
                    }
                    boolean startInside = firstSolid == 0.0;
                    boolean miss = hit.getType() == HitResult.Type.MISS;
                    if (startInside) insideStarts++;
                    if (miss) misses++;
                    else if (hit.isInside()) insideHits++;
                    String bad = null;
                    if (miss && startInside) { missFromInside++; bad = "MISS_FROM_INSIDE"; }
                    else if (miss && !Double.isNaN(firstSolid) && firstSolid < 1 - 1e-3) { missThroughBox++; bad = "MISS_THROUGH_BOX"; }
                    else if (!miss && Double.isNaN(firstSolid)) { hitInAir++; bad = "HIT_IN_AIR"; }
                    else if (startInside && !hit.isInside() && hit.getLocation().distanceTo(start) > 0.002) { insideStartNotInsideHit++; bad = "INSIDE_START_HIT_LATER"; }
                    if (bad != null && examples.size() < 40)
                        examples.add(String.format(Locale.ROOT, "%s r=%.2f x=%.4f z=%.4f surface=%.4f startAbove=%.2f pitch=%d%s", bad, r, x, z, surf, startAbove, pd,
                                miss ? "" : String.format(Locale.ROOT, " hit=(%.4f,%.4f,%.4f) inside=%s", hit.getLocation().x, hit.getLocation().y, hit.getLocation().z, hit.isInside())));
                }
            }
        }
        String summary = String.format(Locale.ROOT,
                "FIXEDSEAM casts=%d insideStarts=%d insideHits=%d misses=%d missFromInside=%d missThroughBox=%d hitInAir=%d insideStartHitLater=%d%n",
                casts, insideStarts, insideHits, misses, missFromInside, missThroughBox, hitInAir, insideStartNotInsideHit)
                + String.join(System.lineSeparator(), examples) + System.lineSeparator();
        Path out = Path.of("build", "fixed-seam-shape-query.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, summary);
        System.out.println(summary);
        assertEquals(0, missFromInside, summary);
        assertEquals(0, missThroughBox, summary);
        assertEquals(0, hitInAir, summary);
    }
}
