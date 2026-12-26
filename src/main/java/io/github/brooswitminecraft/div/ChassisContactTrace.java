package io.github.brooswitminecraft.div;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * MINECRAFT-629 follow-up: opt-in, read-only trace that says on one log line, per tick, whether the
 * chassis collision box is within {@value #CONTACT_GAP} m of terrain (and on which face, with what
 * normal, at which block) and what each wheel ray did on that same tick. It exists to tell the box
 * touching terrain horizontally (e.g. the bumper against the face of a rise, which the downward
 * corner probe reads as "clear") apart from a wheel that is not grounded.
 *
 * <p>What it reports is observed geometry only: box-to-block proximity. It does not see the native
 * solver's contacts or forces, and it does not say what made the vehicle slow or stop - correlate
 * the tagged face and block with the logged speed and same-tick wheel loads for that.
 *
 * <p>Off by default. It only traces when ALL of these hold:
 * <ul>
 *  <li>{@code -Ddiv.debugChassisContact=true};</li>
 *  <li>{@code -Ddiv.debugChassisContactVehicle=<packID:systemName or entity UUID>} names this
 *  vehicle (no selector means nothing is traced - there is no "trace every vehicle" mode);</li>
 *  <li>the vehicle has had throttle applied since its physics body was built (so placement and
 *  settling do not use up the window), and fewer than {@code -Ddiv.debugChassisContactTicks}
 *  (default {@value #DEFAULT_TICKS}, max {@value #MAX_TICKS}) ticks have been traced since.</li>
 * </ul>
 *
 * <p>Contact here is GEOMETRIC: the live box pose against the collision shapes of nearby blocks
 * (a separating-axis test), counted as touching within {@value #CONTACT_GAP} m. It is not the
 * native solver's own contact manifold, and no per-contact impulse is exposed to this mod, so the
 * line reports {@code impulse=unavailable} rather than guessing. Nothing here applies a force,
 * moves a body or changes rendering.
 *
 * <p>Plain JDK types only (no Minecraft/Sable/JOML), so it is unit-testable without a game
 * runtime; {@code PhysicsBridge.Body} gathers the block shapes and wheel results and passes them in.
 */
public final class ChassisContactTrace {
 private ChassisContactTrace() {}

 public static final String ENABLED_PROPERTY = "div.debugChassisContact";
 public static final String VEHICLE_PROPERTY = "div.debugChassisContactVehicle";
 public static final String TICKS_PROPERTY = "div.debugChassisContactTicks";
 static final int DEFAULT_TICKS = 200;
 static final int MAX_TICKS = 2400;
 /** Box-to-block distance (m) at or below which a pair counts as touching. */
 static final double CONTACT_GAP = 0.02;
 /** A contact whose normal is within 45 degrees of horizontal counts as a horizontal touch. */
 static final double HORIZONTAL_MAX_UP_DOT = Math.cos(Math.toRadians(45));

 /** Resolved flags. {@link #CONFIG} is read once from system properties. */
 public record Config(boolean enabled, String vehicle, int ticks) {
  public static Config from(Function<String, String> properties) {
   boolean enabled = Boolean.parseBoolean(properties.apply(ENABLED_PROPERTY));
   String vehicle = properties.apply(VEHICLE_PROPERTY);
   if (vehicle != null) { vehicle = vehicle.trim(); if (vehicle.isEmpty()) vehicle = null; }
   return new Config(enabled, vehicle, parseTicks(properties.apply(TICKS_PROPERTY)));
  }
  /** True when the trace is on but no vehicle is selected - the caller logs one warning. */
  public boolean missingSelector() { return enabled && vehicle == null; }
  public boolean selects(String packAndSystemKey, String entityUuid) {
   return enabled && vehicle != null && (vehicle.equals(packAndSystemKey) || vehicle.equalsIgnoreCase(entityUuid));
  }
 }

 public static final Config CONFIG = Config.from(System::getProperty);
 /** Set once the "enabled without a vehicle selector" warning has been logged. */
 public static final java.util.concurrent.atomic.AtomicBoolean MISSING_SELECTOR_WARNED = new java.util.concurrent.atomic.AtomicBoolean();

 static int parseTicks(String raw) {
  if (raw == null) return DEFAULT_TICKS;
  try {
   int parsed = Integer.parseInt(raw.trim());
   return parsed > 0 && parsed <= MAX_TICKS ? parsed : DEFAULT_TICKS;
  } catch (NumberFormatException e) {
   return DEFAULT_TICKS;
  }
 }

 /** Returns a window for this vehicle, or null (the default) when it is not selected. */
 public static Window windowFor(Config config, String packAndSystemKey, String entityUuid) {
  return config.selects(packAndSystemKey, entityUuid) ? new Window(config.ticks()) : null;
 }

 /** Per-body tick budget: waits for the first throttled tick, then traces {@code ticks} ticks. */
 public static final class Window {
  private final int ticks;
  private boolean started;
  private int traced;
  Window(int ticks) { this.ticks = ticks; }
  /** Call once per physics tick. Returns the 0-based traced tick index, or -1 to skip. */
  public int next(boolean throttleApplied) {
   if (!started) { if (!throttleApplied) return -1; started = true; }
   if (traced >= ticks) return -1;
   return traced++;
  }
  public boolean finished() { return started && traced >= ticks; }
 }

 /** Oriented box: world center, three orthonormal world axes (local x, y, z) and half extents. */
 public record Box(double[] center, double[][] axes, double[] half) {
  /** The box a body has at one position and orientation. */
  public static Box at(Vector3dc position, Quaterniondc orientation, Vector3dc half) {
   double[][] axes = new double[3][];
   for (int i = 0; i < 3; i++) {
    Vector3d axis = orientation.transform(new Vector3d(i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0)).normalize();
    axes[i] = new double[]{axis.x, axis.y, axis.z};
   }
   return new Box(new double[]{position.x(), position.y(), position.z()}, axes, new double[]{half.x(), half.y(), half.z()});
  }
 }
 /** One axis-aligned collision box of a block, with that block's position. */
 public record BlockBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, int bx, int by, int bz) {}
 /** Face of the chassis box a contact pushes on, in the box's own frame. */
 public enum Face { BOTTOM, TOP, PLUS_Z, MINUS_Z, PLUS_X, MINUS_X }
 /**
  * One touching box/block pair. {@code normal} points from the block into the box (the direction
  * terrain pushes the chassis), in world and box-local frames; {@code gap} is the separation along
  * that normal (negative = overlap); {@code point} is an estimate of where they touch.
  */
 public record Contact(int bx, int by, int bz, double gap, double[] normalWorld, double[] normalLocal,
   double[] pointWorld, double[] pointLocal, Face face, boolean horizontal) {}
 /** One wheel's ray result on the traced tick. {@code grounded} false covers a miss and an unloaded hit. */
 public record WheelState(double localX, double localY, double localZ, double radius, boolean grounded,
   double compression, double normal, Integer bx, Integer by, Integer bz) {
  public static WheelState notGrounded(double localX, double localY, double localZ, double radius) {
   return new WheelState(localX, localY, localZ, radius, false, Double.NaN, Double.NaN, null, null, null);
  }
 }
 /**
  * Geometric summary of one tick, never a cause. Box touches are ranked horizontal, then bottom
  * (a non-horizontal touch on the box's own {@link Face#BOTTOM}), then other (any remaining touch:
  * the roof against a ceiling, or a non-horizontal touch on a side face) - only the actual bottom
  * face ever reads as a bottom touch. Every contact stays on the line whatever the verdict.
  */
 public enum Verdict {
  NONE, BOX_HORIZONTAL_TOUCH, BOX_BOTTOM_TOUCH, BOX_OTHER_TOUCH, WHEEL_NOT_GROUNDED,
  BOX_HORIZONTAL_TOUCH_AND_WHEEL_NOT_GROUNDED, BOX_BOTTOM_TOUCH_AND_WHEEL_NOT_GROUNDED, BOX_OTHER_TOUCH_AND_WHEEL_NOT_GROUNDED,
  /** No touch found, but part of the box's terrain was not resident, so "no touch" is not known. */
  INCOMPLETE, INCOMPLETE_AND_WHEEL_NOT_GROUNDED,
  /** Where the box is could not be read, so nothing is known about what it touches. */
  POSE_UNKNOWN
 }

 /** Extra blocks around the scanned bounds that a block's collision shape may look at (neighbor-aware shapes). */
 public static final int SHAPE_HALO = 1;

 /**
  * Terrain as the trace is allowed to read it: chunks that are already resident, never a load or a
  * ticket. {@link #resident} is asked once per chunk column; {@link #shape} only for blocks in a
  * resident chunk.
  */
 public interface TerrainView {
  /** Whether chunk column (chunkX, chunkZ) is already resident. Must not load it or add a ticket. */
  boolean resident(int chunkX, int chunkZ);
  /** Collision boxes of block (x, y, z), each {minX, minY, minZ, maxX, maxY, maxZ} relative to the block. */
  List<double[]> shape(int x, int y, int z);
 }

 /** Block boxes found near a chassis box, and how many chunk columns under it or its shape halo were not resident. */
 public record TerrainScan(List<BlockBox> blocks, int unloadedChunks) {
  public boolean complete() { return unloadedChunks == 0; }
 }

 /** World-space block bounds {minX, minY, minZ, maxX, maxY, maxZ} the trace scans for one box (its AABB plus the contact gap). */
 public static int[] scanBounds(Box b) {
  double margin = CONTACT_GAP + 0.01;
  int[] out = new int[6];
  for (int i = 0; i < 3; i++) {
   double extent = 0;
   for (int k = 0; k < 3; k++) extent += b.half()[k] * Math.abs(b.axes()[k][i]);
   out[i] = (int) Math.floor(b.center()[i] - extent - margin);
   out[i + 3] = (int) Math.floor(b.center()[i] + extent + margin);
  }
  return out;
 }

 /** {@link #scanBounds} grown by {@link #SHAPE_HALO}: the only blocks a collision-shape lookup may read. */
 public static int[] haloBounds(Box b) {
  int[] s = scanBounds(b);
  return new int[]{s[0] - SHAPE_HALO, s[1] - SHAPE_HALO, s[2] - SHAPE_HALO, s[3] + SHAPE_HALO, s[4] + SHAPE_HALO, s[5] + SHAPE_HALO};
 }

 /**
  * Collision boxes of every block in {@link #scanBounds}, read through {@code view}. A chunk column
  * that is not resident is skipped whole and counted, never read, so the trace cannot cause a
  * chunk load; the caller reports such a scan as incomplete rather than as clear. Residency is
  * checked for every column under {@link #haloBounds}, not just {@link #scanBounds}: a block's
  * collision shape may look at a neighbour up to {@link #SHAPE_HALO} away, and a neighbour in a
  * missing column reads as air, so a missing halo-only column also makes the scan incomplete.
  */
 public static TerrainScan scanTerrain(Box b, TerrainView view) {
  int[] s = scanBounds(b), h = haloBounds(b);
  List<BlockBox> out = new ArrayList<>();
  int unloaded = 0;
  for (int cx = h[0] >> 4; cx <= h[3] >> 4; cx++)
   for (int cz = h[2] >> 4; cz <= h[5] >> 4; cz++) {
    if (!view.resident(cx, cz)) { unloaded++; continue; }
    if (cx < s[0] >> 4 || cx > s[3] >> 4 || cz < s[2] >> 4 || cz > s[5] >> 4) continue; // halo only: nothing to scan
    int x0 = Math.max(s[0], cx << 4), x1 = Math.min(s[3], (cx << 4) + 15);
    int z0 = Math.max(s[2], cz << 4), z1 = Math.min(s[5], (cz << 4) + 15);
    for (int x = x0; x <= x1; x++)
     for (int y = s[1]; y <= s[4]; y++)
      for (int z = z0; z <= z1; z++)
       for (double[] a : view.shape(x, y, z))
        out.add(new BlockBox(a[0] + x, a[1] + y, a[2] + z, a[3] + x, a[4] + y, a[5] + z, x, y, z));
   }
  return new TerrainScan(out, unloaded);
 }

 /** All box/block pairs touching within {@link #CONTACT_GAP}, against world up (0,1,0). */
 public static List<Contact> contacts(Box box, List<BlockBox> blocks) {
  List<Contact> out = new ArrayList<>();
  for (BlockBox b : blocks) {
   Contact c = contact(box, b);
   if (c != null) out.add(c);
  }
  return out;
 }

 static Contact contact(Box box, BlockBox b) {
  double[] bc = {(b.minX + b.maxX) * .5, (b.minY + b.maxY) * .5, (b.minZ + b.maxZ) * .5};
  double[] bh = {(b.maxX - b.minX) * .5, (b.maxY - b.minY) * .5, (b.maxZ - b.minZ) * .5};
  double[] d = sub(box.center, bc);
  double[][] world = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
  List<double[]> axes = new ArrayList<>(15);
  for (double[] w : world) axes.add(w);
  for (double[] a : box.axes) axes.add(a);
  for (double[] w : world) for (double[] a : box.axes) {
   double[] c = cross(w, a);
   double len = Math.sqrt(dot(c, c));
   if (len > 1e-6) axes.add(scale(c, 1 / len));
  }
  double bestSep = Double.NEGATIVE_INFINITY;
  double[] bestAxis = null;
  for (double[] axis : axes) {
   double rBox = 0, rBlock = 0;
   for (int i = 0; i < 3; i++) { rBox += box.half[i] * Math.abs(dot(box.axes[i], axis)); rBlock += bh[i] * Math.abs(axis[i]); }
   double sep = Math.abs(dot(d, axis)) - rBox - rBlock;
   if (sep > CONTACT_GAP) return null;
   // Prefer face axes on a near-tie so a flush face reads as that face, not a diagonal edge axis.
   if (sep > bestSep + 1e-9) { bestSep = sep; bestAxis = axis; }
  }
  double[] n = dot(d, bestAxis) < 0 ? scale(bestAxis, -1) : bestAxis.clone();
  double[] nLocal = {dot(n, box.axes[0]), dot(n, box.axes[1]), dot(n, box.axes[2])};
  double[] pointWorld = contactPoint(box, b, n);
  double[] rel = sub(pointWorld, box.center);
  double[] pointLocal = {dot(rel, box.axes[0]), dot(rel, box.axes[1]), dot(rel, box.axes[2])};
  boolean horizontal = Math.abs(n[1]) < HORIZONTAL_MAX_UP_DOT;
  return new Contact(b.bx, b.by, b.bz, bestSep, n, nLocal, pointWorld, pointLocal, face(nLocal), horizontal);
 }

 /** Box face the push lands on: terrain pushing along +local y means the box's bottom is touched. */
 static Face face(double[] nLocal) {
  int axis = 0;
  for (int i = 1; i < 3; i++) if (Math.abs(nLocal[i]) > Math.abs(nLocal[axis])) axis = i;
  boolean positivePush = nLocal[axis] > 0;
  return switch (axis) {
   case 1 -> positivePush ? Face.BOTTOM : Face.TOP;
   case 2 -> positivePush ? Face.MINUS_Z : Face.PLUS_Z;
   default -> positivePush ? Face.MINUS_X : Face.PLUS_X;
  };
 }

 /** Mean of the box corners deepest toward the block, clamped onto the block's (slightly grown) box. */
 static double[] contactPoint(Box box, BlockBox b, double[] n) {
  double[][] corners = new double[8][];
  double min = Double.POSITIVE_INFINITY;
  for (int i = 0; i < 8; i++) {
   double[] p = box.center.clone();
   for (int k = 0; k < 3; k++) {
    double s = ((i >> k) & 1) == 0 ? -1 : 1;
    p = add(p, scale(box.axes[k], s * box.half[k]));
   }
   corners[i] = p;
   min = Math.min(min, dot(p, n));
  }
  double[] sum = new double[3];
  int count = 0;
  for (double[] p : corners) if (dot(p, n) <= min + 0.01) { sum = add(sum, p); count++; }
  double[] mean = scale(sum, 1.0 / count);
  double g = CONTACT_GAP;
  return new double[]{
   clamp(mean[0], b.minX - g, b.maxX + g), clamp(mean[1], b.minY - g, b.maxY + g), clamp(mean[2], b.minZ - g, b.maxZ + g)};
 }

 public static Verdict verdict(List<Contact> contacts, List<WheelState> wheels) {
  return verdict(contacts, wheels, true);
 }

 /** As {@link #verdict(List, List)}, but with no touch found on incomplete terrain the box part is INCOMPLETE, not NONE. */
 public static Verdict verdict(List<Contact> contacts, List<WheelState> wheels, boolean terrainComplete) {
  boolean horizontal = false, bottom = false, other = false, notGrounded = false;
  for (Contact c : contacts) {
   if (c.horizontal) horizontal = true;
   else if (c.face == Face.BOTTOM) bottom = true;
   else other = true;
  }
  for (WheelState w : wheels) if (!w.grounded) notGrounded = true;
  if (horizontal) return notGrounded ? Verdict.BOX_HORIZONTAL_TOUCH_AND_WHEEL_NOT_GROUNDED : Verdict.BOX_HORIZONTAL_TOUCH;
  if (bottom) return notGrounded ? Verdict.BOX_BOTTOM_TOUCH_AND_WHEEL_NOT_GROUNDED : Verdict.BOX_BOTTOM_TOUCH;
  if (other) return notGrounded ? Verdict.BOX_OTHER_TOUCH_AND_WHEEL_NOT_GROUNDED : Verdict.BOX_OTHER_TOUCH;
  if (!terrainComplete) return notGrounded ? Verdict.INCOMPLETE_AND_WHEEL_NOT_GROUNDED : Verdict.INCOMPLETE;
  return notGrounded ? Verdict.WHEEL_NOT_GROUNDED : Verdict.NONE;
 }

 /** The single log line for one traced tick (without the logger prefix). */
 public static String line(String entity, String key, int tick, String boxLabel, double throttle, double[] localVelocity,
   List<Contact> contacts, List<WheelState> wheels) {
  return line(entity, key, tick, boxLabel, throttle, localVelocity, contacts, wheels, 0);
 }

 /** The line for a box whose place could not be read: no touch is known, and none is ruled out. */
 public static String unknownPoseLine(String entity, String key, int tick, String boxLabel, double throttle, double[] localVelocity, List<WheelState> wheels) {
  return line(entity, key, tick, boxLabel, throttle, localVelocity, List.of(), wheels, Verdict.POSE_UNKNOWN, "unread");
 }

 /** As above, with {@code unloadedChunks} from {@link TerrainScan}: any non-zero count marks the line's terrain incomplete. */
 public static String line(String entity, String key, int tick, String boxLabel, double throttle, double[] localVelocity,
   List<Contact> contacts, List<WheelState> wheels, int unloadedChunks) {
  return line(entity, key, tick, boxLabel, throttle, localVelocity, contacts, wheels, verdict(contacts, wheels, unloadedChunks == 0),
    unloadedChunks == 0 ? "complete" : "incomplete(unloadedChunks=" + unloadedChunks + ")");
 }

 private static String line(String entity, String key, int tick, String boxLabel, double throttle, double[] localVelocity,
   List<Contact> contacts, List<WheelState> wheels, Verdict verdict, String terrain) {
  StringBuilder sb = new StringBuilder();
  sb.append("chassisContact tick=").append(tick).append(" entity=").append(entity).append(" key=").append(key)
    .append(" box=").append(boxLabel).append(" verdict=").append(verdict)
    .append(" terrain=").append(terrain)
    .append(" throttle=").append(f(throttle)).append(" localVelocity=").append(v(localVelocity))
    .append(" contactSource=geometry(boxToBlockWithin").append(CONTACT_GAP).append("m) impulse=unavailable contacts=").append(contacts.size()).append(" [");
  for (int i = 0; i < contacts.size(); i++) {
   Contact c = contacts.get(i);
   if (i > 0) sb.append("; ");
   sb.append("block=").append(c.bx).append(',').append(c.by).append(',').append(c.bz)
     .append(" face=").append(c.face).append(" horizontal=").append(c.horizontal)
     .append(" gap=").append(f(c.gap)).append(" normalWorld=").append(v(c.normalWorld)).append(" normalLocal=").append(v(c.normalLocal))
     .append(" pointWorld=").append(v(c.pointWorld)).append(" pointLocal=").append(v(c.pointLocal));
  }
  sb.append("] wheels=").append(wheels.size()).append(" [");
  for (int i = 0; i < wheels.size(); i++) {
   WheelState w = wheels.get(i);
   if (i > 0) sb.append("; ");
   sb.append("wheel").append(i).append(" local=").append(v(new double[]{w.localX, w.localY, w.localZ})).append(" radius=").append(f(w.radius));
   if (w.grounded) sb.append(" grounded compression=").append(f(w.compression)).append(" normal=").append(f(w.normal))
     .append(" block=").append(w.bx).append(',').append(w.by).append(',').append(w.bz);
   else sb.append(" notGrounded(miss or unloaded)");
  }
  return sb.append(']').toString();
 }

 private static String f(double x) { return String.format(Locale.ROOT, "%.4f", x + 0.0); } // + 0.0 turns -0.0 into 0.0
 private static String v(double[] a) { return "(" + f(a[0]) + "," + f(a[1]) + "," + f(a[2]) + ")"; }
 private static double clamp(double x, double lo, double hi) { return Math.max(lo, Math.min(hi, x)); }
 private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
 private static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
 private static double[] add(double[] a, double[] b) { return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
 private static double[] scale(double[] a, double s) { return new double[]{a[0] * s, a[1] * s, a[2] * s}; }
 private static double[] cross(double[] a, double[] b) {
  return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
 }
}
