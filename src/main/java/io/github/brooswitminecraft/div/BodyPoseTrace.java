package io.github.brooswitminecraft.div;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Pure helpers (no Minecraft or IV types) for the opt-in body-pose ownership trace. The question
 * it answers: does anything besides DIV's physics pose rotate the rendered vehicle body? See
 * {@link BodyPoseDiagnostics} for where each line is logged and what it reads.
 *
 * <p>Flags, all read once from system properties and all off by default:
 * <ul>
 *  <li>{@code -Ddiv.debugBodyPose=true} turns the trace on.</li>
 *  <li>{@code -Ddiv.debugBodyPoseVehicle=<packID:systemName or entity UUID>} is required; nothing
 *  is traced without it.</li>
 *  <li>{@code -Ddiv.debugBodyPoseTicks=<n>} tick budget per side, starting on that side's first
 *  throttled tick (default 200, max 2400). Frame lines log while the client window is open.</li>
 *  <li>{@code -Ddiv.debugBodyPoseSuppressBodyAnimation=true} renderer-only: the selected vehicle's
 *  own main model is drawn without its JSON animation matrices. Parts (wheels, seats, engines)
 *  keep theirs, and nothing on the server or in physics changes.</li>
 *  <li>{@code -Ddiv.debugBodyPoseSuppressObjects=a,b} optional: suppress only these main-model
 *  object names instead of all of them.</li>
 *  <li>{@code -Ddiv.debugBodyPoseObject=<name>} optional: sample this one main-model object by
 *  name on every frame (for the Mercedes, {@code body}), and build {@code renderedBodyAngles} from
 *  it instead of from whichever object has the largest animation that frame.</li>
 * </ul>
 */
public final class BodyPoseTrace {
 private BodyPoseTrace() {}

 public static final String ENABLED_PROPERTY = "div.debugBodyPose";
 public static final String VEHICLE_PROPERTY = "div.debugBodyPoseVehicle";
 public static final String TICKS_PROPERTY = "div.debugBodyPoseTicks";
 public static final String SUPPRESS_PROPERTY = "div.debugBodyPoseSuppressBodyAnimation";
 public static final String SUPPRESS_OBJECTS_PROPERTY = "div.debugBodyPoseSuppressObjects";
 public static final String SAMPLE_OBJECT_PROPERTY = "div.debugBodyPoseObject";
 static final int DEFAULT_TICKS = 200;
 static final int MAX_TICKS = 2400;
 /** An animation rotation whose largest axis angle is at or below this (degrees) counts as none. */
 static final double IDENTITY_EPSILON_DEG = 0.01;

 /** Resolved flags. */
 public record Config(boolean enabled, String vehicle, int ticks, boolean suppressBodyAnimation, Set<String> suppressObjects,
   String sampleObject) {
  public static Config from(Function<String, String> properties) {
   boolean enabled = Boolean.parseBoolean(properties.apply(ENABLED_PROPERTY));
   String vehicle = trimToNull(properties.apply(VEHICLE_PROPERTY));
   boolean suppress = Boolean.parseBoolean(properties.apply(SUPPRESS_PROPERTY));
   return new Config(enabled, vehicle, parseTicks(properties.apply(TICKS_PROPERTY)), suppress,
     parseObjects(properties.apply(SUPPRESS_OBJECTS_PROPERTY)), trimToNull(properties.apply(SAMPLE_OBJECT_PROPERTY)));
  }
  /** True when the trace is on but no vehicle is selected; the caller logs one warning. */
  public boolean missingSelector() { return enabled && vehicle == null; }
  public boolean selects(String packAndSystemKey, String entityUuid) {
   return enabled && vehicle != null && (vehicle.equals(packAndSystemKey) || vehicle.equalsIgnoreCase(entityUuid));
  }
  /** True when this main-model object of a selected vehicle should be drawn without its animation. */
  public boolean suppresses(String packAndSystemKey, String entityUuid, String objectName) {
   return suppressBodyAnimation && selects(packAndSystemKey, entityUuid)
     && (suppressObjects.isEmpty() || suppressObjects.contains(objectName));
  }
 }

 static String trimToNull(String raw) {
  if (raw == null) return null;
  String trimmed = raw.trim();
  return trimmed.isEmpty() ? null : trimmed;
 }

 static int parseTicks(String raw) {
  if (raw == null) return DEFAULT_TICKS;
  try {
   int parsed = Integer.parseInt(raw.trim());
   return parsed > 0 && parsed <= MAX_TICKS ? parsed : DEFAULT_TICKS;
  } catch (NumberFormatException e) {
   return DEFAULT_TICKS;
  }
 }

 static Set<String> parseObjects(String raw) {
  if (raw == null) return Set.of();
  Set<String> names = new LinkedHashSet<>();
  for (String part : raw.split(",")) {
   String name = part.trim();
   if (!name.isEmpty()) names.add(name);
  }
  return Collections.unmodifiableSet(names);
 }

 /** Per (vehicle, side) tick budget: waits for the first throttled tick, then traces {@code ticks} ticks. */
 public static final class Window {
  private final int ticks;
  private boolean started;
  private int traced;
  public Window(int ticks) { this.ticks = ticks; }
  /** Call once per tick. Returns the 0-based traced tick index, or -1 to skip. */
  public int next(boolean throttleApplied) {
   if (!started) { if (!throttleApplied) return -1; started = true; }
   if (traced >= ticks) return -1;
   return traced++;
  }
  /** True between the first throttled tick and the end of the budget. */
  public boolean open() { return started && traced < ticks; }
  public boolean finished() { return started && traced >= ticks; }
 }

 /**
  * Collects the animation rotations of one vehicle's main-model objects during one render pass,
  * and the largest rotation each object showed across the whole run.
  */
 public static final class FrameAccumulator {
  private int animatedObjects;
  private int suppressedObjects;
  private String maxObject;
  private double maxDeg;
  private double[] maxAngles;
  private boolean maxSuppressed;
  private final Map<String, Double> runMaxDeg = new LinkedHashMap<>();
  private final String sampleObject;
  private boolean sampleSeen;
  private double[] sampleAngles;
  private boolean sampleSuppressed;

  public FrameAccumulator() { this(null); }
  /** @param sampleObject the one object name to record every frame, identity included, or null */
  public FrameAccumulator(String sampleObject) { this.sampleObject = sampleObject; }

  public void reset() {
   animatedObjects = 0;
   suppressedObjects = 0;
   maxObject = null;
   maxDeg = 0;
   maxAngles = null;
   maxSuppressed = false;
   sampleSeen = false;
   sampleAngles = null;
   sampleSuppressed = false;
  }

  /**
   * Records one object's animation rotation (IV angles in degrees: x pitch, y yaw, z roll).
   * Returns true when this object is now the frame's largest non-identity rotation.
   */
  public boolean offer(String objectName, double x, double y, double z, boolean suppressed) {
   if (suppressed) suppressedObjects++;
   if (objectName != null && objectName.equals(sampleObject)) {
    sampleSeen = true;
    sampleAngles = new double[] {x, y, z};
    sampleSuppressed = suppressed;
   }
   double deg = largestAxisDeg(x, y, z);
   if (deg <= IDENTITY_EPSILON_DEG) return false;
   animatedObjects++;
   runMaxDeg.merge(objectName, deg, Math::max);
   if (maxObject != null && deg <= maxDeg) return false;
   maxObject = objectName;
   maxDeg = deg;
   maxAngles = new double[] {x, y, z};
   maxSuppressed = suppressed;
   return true;
  }

  public int animatedObjects() { return animatedObjects; }
  public int suppressedObjects() { return suppressedObjects; }
  public String maxObject() { return maxObject; }
  public double maxDeg() { return maxDeg; }
  public double[] maxAngles() { return maxAngles; }
  public boolean maxSuppressed() { return maxSuppressed; }
  public String sampleObject() { return sampleObject; }
  /** True when the sampled object was drawn (with any animation, even identity) this frame. */
  public boolean sampleSeen() { return sampleSeen; }
  public double[] sampleAngles() { return sampleAngles; }
  public boolean sampleSuppressed() { return sampleSuppressed; }
  /** Every object that ever showed a non-identity animation rotation, with its largest angle. */
  public Map<String, Double> runMaxDeg() { return Collections.unmodifiableMap(runMaxDeg); }
 }

 static double largestAxisDeg(double x, double y, double z) {
  return Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
 }

 /** Fixed-precision angle triple, (x,y,z) in degrees. */
 public static String angles(double x, double y, double z) {
  return "(" + num(x) + "," + num(y) + "," + num(z) + ")";
 }

 public static String num(double value) {
  return String.format(Locale.ROOT, "%.4f", value);
 }

 /** {@code name:deg,name:deg} in first-seen order, or {@code none}. */
 public static String summary(Map<String, Double> runMaxDeg) {
  if (runMaxDeg.isEmpty()) return "none";
  StringBuilder out = new StringBuilder();
  for (Map.Entry<String, Double> entry : runMaxDeg.entrySet()) {
   if (out.length() > 0) out.append(',');
   out.append(entry.getKey()).append(':').append(num(entry.getValue()));
  }
  return out.toString();
 }
}
