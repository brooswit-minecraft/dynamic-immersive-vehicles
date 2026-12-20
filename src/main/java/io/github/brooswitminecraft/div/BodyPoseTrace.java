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
 *  <li>{@code -Ddiv.debugBodyPoseDrive=<throttle>,<ticks>} optional, QA only: once per vehicle per
 *  launch, a real player in the driver seat taps gas once with no brake on, and the server then
 *  holds the throttle at {@code <throttle>} (0 to 1) for {@code <ticks>} ticks (default 100, max
 *  400). It stops early on dismount or on any brake, and sets the throttle to 0 when it stops.
 *  Needs the trace on and the vehicle selected; it changes nothing else.</li>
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
 public static final String DRIVE_PROPERTY = "div.debugBodyPoseDrive";
 static final int DEFAULT_DRIVE_TICKS = 100;
 static final int MAX_DRIVE_TICKS = 400;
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

 /** A parsed {@code -Ddiv.debugBodyPoseDrive} value: the throttle to hold and for how many ticks. */
 public record Drive(double throttle, int ticks) {
  /**
   * Parses {@code <throttle>} or {@code <throttle>,<ticks>}. Returns null when the flag is absent
   * or malformed (throttle outside (0, 1], ticks outside [1, 400]), so a bad value never drives.
   */
  public static Drive parse(String raw) {
   String value = trimToNull(raw);
   if (value == null) return null;
   String[] parts = value.split(",", -1);
   if (parts.length > 2) return null;
   try {
    double throttle = Double.parseDouble(parts[0].trim());
    if (!(throttle > 0 && throttle <= 1)) return null;
    int ticks = DEFAULT_DRIVE_TICKS;
    if (parts.length == 2) {
     ticks = Integer.parseInt(parts[1].trim());
     if (ticks < 1 || ticks > MAX_DRIVE_TICKS) return null;
    }
    return new Drive(throttle, ticks);
   } catch (NumberFormatException e) {
    return null;
   }
  }
 }

 /**
  * One vehicle's QA throttle hold, run once per launch. Waits for one deliberate gas tap from a
  * real driver with no brake on, holds the throttle for a fixed number of ticks, then stops for
  * good. It stops early on dismount or brake. Pure: the caller reads the inputs and applies the
  * throttle.
  */
 public static final class DriveHold {
  public enum State { WAITING, HOLDING, DONE }
  /** What the caller should do this tick. START and HOLD set the hold throttle; STOP sets 0. */
  public enum Action { NONE, IGNORED, START, HOLD, STOP }
  public record Step(Action action, String reason, int heldTicks) {}

  private final int ticks;
  private State state = State.WAITING;
  private int held;
  private boolean ignoredBrakeTap;

  public DriveHold(int ticks) { this.ticks = ticks; }

  /**
   * Call once per server tick, before physics.
   *
   * @param driver true when a real player sits in the controlling seat
   * @param braking true when the brake or the parking brake is on
   * @param throttle the vehicle's throttle as it stands this tick, before the hold touches it
   */
  public Step step(boolean driver, boolean braking, double throttle) {
   switch (state) {
    case WAITING:
     if (!driver || throttle <= 0) return new Step(Action.NONE, null, 0);
     if (braking) {
      // A tap with the brake on does not start the hold; report it once so QA knows why.
      if (ignoredBrakeTap) return new Step(Action.NONE, null, 0);
      ignoredBrakeTap = true;
      return new Step(Action.IGNORED, "brake", 0);
     }
     state = State.HOLDING;
     held = 1;
     return new Step(Action.START, "tap", held);
    case HOLDING:
     if (!driver) return stop("dismount");
     if (braking) return stop("brake");
     if (held >= ticks) return stop("interval");
     held++;
     return new Step(Action.HOLD, null, held);
    default:
     return new Step(Action.NONE, null, held);
   }
  }

  private Step stop(String reason) {
   state = State.DONE;
   return new Step(Action.STOP, reason, held);
  }

  public State state() { return state; }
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
