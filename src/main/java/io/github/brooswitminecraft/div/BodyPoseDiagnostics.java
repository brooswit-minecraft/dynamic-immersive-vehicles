package io.github.brooswitminecraft.div;

import com.mojang.logging.LogUtils;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.baseclasses.RotationMatrix;
import minecrafttransportsimulator.baseclasses.TransformationMatrix;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.mcinterface.IWrapperPlayer;
import org.slf4j.Logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Opt-in, QA-only trace of who rotates the rendered vehicle body. Off by default; see
 * {@link BodyPoseTrace} for the flags. Every entry point returns at its first {@code ENABLED}
 * check when the trace is off.
 *
 * <p>What writes the vehicle's orientation (traced in code, main a6afc0b):
 * <ul>
 *  <li>Server: {@code PhysicsBridge.Body#step} copies the Sable pose into {@code v.orientation}
 *  every tick. IV's own rotation writers live in {@code AEntityVehicleD_Moving#moveVehicle},
 *  which {@code VehicleMovementMixin#div$move} cancels for every DIV vehicle.</li>
 *  <li>Client: {@code VehicleMovementMixin#div$move} adds the received server rotation delta to
 *  {@code orientation.angles}. IV's {@code AEntityB_Existing#update} copied the old orientation
 *  into {@code prevOrientation} earlier in the same tick.</li>
 *  <li>Render: IV draws the vehicle at {@code getInterpolatedOrientation(prev, current,
 *  partialTicks)}, then multiplies each main-model object by its own JSON animation matrix
 *  ({@code RenderableModelObject#render}). That per-object matrix is the only IV body
 *  animation left for a DIV vehicle, and it is what the suppression flag removes.</li>
 * </ul>
 *
 * <p>Lines, all tagged {@code [DIV debugBodyPose]}:
 * <ul>
 *  <li>{@code tick side=server}: solver pose as synced into the vehicle this tick, the previous
 *  tick's pose, the Euler delta IV sends, and the cumulative sent delta.</li>
 *  <li>{@code tick side=client}: the cumulative received delta, the client's own cumulative
 *  delta before this tick, the rotation applied, and IV's previous/current orientation.</li>
 *  <li>{@code frame}: once per opaque render pass, IV's previous/current orientation, the
 *  interpolated orientation IV draws with, the largest main-model animation rotation and the
 *  resulting rendered body orientation, with {@code partialTicks}, a frame sequence and
 *  {@code nanoTime}. In a single-player run both sides share one JVM, so {@code nanoTime}
 *  orders server ticks, client ticks and frames on one clock.</li>
 *  <li>{@code drive}: only with {@code -Ddiv.debugBodyPoseDrive}, when the QA throttle hold starts,
 *  ignores a tap made with the brake on, or stops (with the reason: interval, dismount or brake).</li>
 * </ul>
 */
public final class BodyPoseDiagnostics {
 public static final BodyPoseTrace.Config CONFIG = BodyPoseTrace.Config.from(System::getProperty);
 public static final boolean ENABLED = CONFIG.enabled();
 private static final Logger LOGGER = LogUtils.getLogger();
 private static final String TAG = "[DIV debugBodyPose] ";
 private static final AtomicBoolean MISSING_SELECTOR_WARNED = new AtomicBoolean();
 private static final Map<String, BodyPoseTrace.Window> WINDOWS = new ConcurrentHashMap<>();
 private static final Map<String, Boolean> SUMMARY_LOGGED = new ConcurrentHashMap<>();
 private static final AtomicLong FRAME_SEQUENCE = new AtomicLong();
 // Render-thread state for the one opaque pass in progress. IV renders on the client main thread.
 private static EntityVehicleF_Physics frameVehicle;
 private static final BodyPoseTrace.FrameAccumulator FRAME = new BodyPoseTrace.FrameAccumulator(CONFIG.sampleObject());
 private static RotationMatrix frameMaxRotation;
 private static RotationMatrix frameSampleRotation;
 /** QA throttle hold, or null when {@code -Ddiv.debugBodyPoseDrive} is absent, malformed or the trace is off. */
 public static final BodyPoseTrace.Drive DRIVE = ENABLED ? BodyPoseTrace.Drive.parse(System.getProperty(BodyPoseTrace.DRIVE_PROPERTY)) : null;
 private static final Map<String, BodyPoseTrace.DriveHold> DRIVES = new ConcurrentHashMap<>();
 private static final AtomicBoolean BAD_DRIVE_WARNED = new AtomicBoolean();

 private BodyPoseDiagnostics() {}

 static String key(EntityVehicleF_Physics v) {
  return v.definition == null ? "unknown" : v.definition.packID + ":" + v.definition.systemName;
 }

 private static boolean selected(EntityVehicleF_Physics v) {
  if (CONFIG.missingSelector() && MISSING_SELECTOR_WARNED.compareAndSet(false, true)) {
   LOGGER.warn(TAG + "-D" + BodyPoseTrace.ENABLED_PROPERTY + "=true needs -D" + BodyPoseTrace.VEHICLE_PROPERTY
     + "=<packID:systemName or entity UUID>; tracing nothing");
  }
  return CONFIG.selects(key(v), String.valueOf(v.uniqueUUID));
 }

 private static BodyPoseTrace.Window window(EntityVehicleF_Physics v, String side) {
  return WINDOWS.computeIfAbsent(v.uniqueUUID + ":" + side, k -> {
   LOGGER.info(TAG + "armed entity=" + v.uniqueUUID + " key=" + key(v) + " side=" + side + " ticks=" + CONFIG.ticks()
     + " suppressBodyAnimation=" + CONFIG.suppressBodyAnimation()
     + " suppressObjects=" + (CONFIG.suppressObjects().isEmpty() ? "all" : String.join(",", CONFIG.suppressObjects()))
     + " sampleObject=" + (CONFIG.sampleObject() == null ? "none" : CONFIG.sampleObject())
     + " (starts on first throttle)");
   return new BodyPoseTrace.Window(CONFIG.ticks());
  });
 }

 private static boolean throttled(EntityVehicleF_Physics v) {
  return v.throttleVar != null && v.throttleVar.currentValue > 0;
 }

 private static String angles(Point3D p) {
  return BodyPoseTrace.angles(p.x, p.y, p.z);
 }

 /**
  * Server, in {@code div$move} before {@code PhysicsBridge.step}. Runs the one-shot QA throttle
  * hold for the selected vehicle. Does nothing unless the trace is on, the vehicle is selected and
  * {@code -Ddiv.debugBodyPoseDrive} parsed. Only {@code throttleVar} is written, and only while
  * the hold runs plus once to 0 when it stops.
  */
 public static void driveTick(EntityVehicleF_Physics v) {
  if (!ENABLED) return;
  if (DRIVE == null) {
   if (System.getProperty(BodyPoseTrace.DRIVE_PROPERTY) != null && BAD_DRIVE_WARNED.compareAndSet(false, true)) {
    LOGGER.warn(TAG + "ignoring -D" + BodyPoseTrace.DRIVE_PROPERTY + "=" + System.getProperty(BodyPoseTrace.DRIVE_PROPERTY)
      + ": expected <throttle 0..1>[,<ticks 1.." + BodyPoseTrace.MAX_DRIVE_TICKS + ">]; no throttle hold");
   }
   return;
  }
  if (v.throttleVar == null || !selected(v)) return;
  BodyPoseTrace.DriveHold hold = DRIVES.computeIfAbsent(String.valueOf(v.uniqueUUID), k -> {
   LOGGER.info(TAG + "drive armed entity=" + v.uniqueUUID + " key=" + key(v) + " throttle=" + BodyPoseTrace.num(DRIVE.throttle())
     + " ticks=" + DRIVE.ticks() + " (starts on one gas tap from a player driver with no brake on)");
   return new BodyPoseTrace.DriveHold(DRIVE.ticks());
  });
  if (hold.state() == BodyPoseTrace.DriveHold.State.DONE) return;
  boolean driver = v.getController() instanceof IWrapperPlayer;
  boolean braking = v.brakeVar.currentValue > 0 || v.parkingBrakeVar.isActive;
  double throttleBefore = v.throttleVar.currentValue;
  BodyPoseTrace.DriveHold.Step step = hold.step(driver, braking, throttleBefore);
  switch (step.action()) {
   case START:
    v.throttleVar.setTo(DRIVE.throttle(), true);
    LOGGER.info(TAG + "drive start entity=" + v.uniqueUUID + " ticksExisted=" + v.ticksExisted + " nanoTime=" + System.nanoTime()
      + " tapThrottle=" + BodyPoseTrace.num(throttleBefore) + " holdThrottle=" + BodyPoseTrace.num(DRIVE.throttle())
      + " ticks=" + DRIVE.ticks() + " gear=" + gear(v) + " axialVelocity=" + BodyPoseTrace.num(v.axialVelocity));
    break;
   case HOLD:
    v.throttleVar.setTo(DRIVE.throttle(), true);
    break;
   case STOP:
    v.throttleVar.setTo(0, true);
    LOGGER.info(TAG + "drive stop entity=" + v.uniqueUUID + " reason=" + step.reason() + " heldTicks=" + step.heldTicks()
      + " ticksExisted=" + v.ticksExisted + " nanoTime=" + System.nanoTime() + " gear=" + gear(v)
      + " axialVelocity=" + BodyPoseTrace.num(v.axialVelocity) + " indicatedSpeed=" + BodyPoseTrace.num(v.indicatedSpeed));
    break;
   case IGNORED:
    LOGGER.info(TAG + "drive waiting entity=" + v.uniqueUUID + " ignoredTap=" + step.reason()
      + " (release the brake or parking brake, then tap gas once)");
    break;
   default:
    break;
  }
 }

 private static String gear(EntityVehicleF_Physics v) {
  return v.engines.isEmpty() ? "none" : BodyPoseTrace.num(v.engines.get(0).currentGearVar.currentValue);
 }

 /** Server, after {@code PhysicsBridge.step} and {@code addToServerDeltas} in {@code div$move}. */
 public static void logServerTick(EntityVehicleF_Physics v, Point3D serverDeltaR) {
  if (!ENABLED || !selected(v)) return;
  int tick = window(v, "server").next(throttled(v));
  if (tick < 0) return;
  Point3D tickDeltaR = v.orientation.angles.copy().subtract(v.prevOrientation.angles).clamp180();
  LOGGER.info(TAG + "tick side=server entity=" + v.uniqueUUID + " traceTick=" + tick + " ticksExisted=" + v.ticksExisted
    + " nanoTime=" + System.nanoTime() + " throttle=" + BodyPoseTrace.num(v.throttleVar.currentValue)
    + " velocity=" + BodyPoseTrace.num(v.velocity)
    + " solverAngles=" + angles(v.orientation.angles) + " prevAngles=" + angles(v.prevOrientation.angles)
    + " tickDeltaR=" + angles(tickDeltaR) + " serverDeltaR=" + angles(serverDeltaR));
 }

 /** Client, after {@code div$move} applied the received rotation delta. */
 public static void logClientTick(EntityVehicleF_Physics v, Point3D serverDeltaR, Point3D clientDeltaRBefore, Point3D rotationApplied) {
  if (!ENABLED || !selected(v)) return;
  BodyPoseTrace.Window window = window(v, "client");
  int tick = window.next(throttled(v));
  if (tick >= 0) {
   LOGGER.info(TAG + "tick side=client entity=" + v.uniqueUUID + " traceTick=" + tick + " ticksExisted=" + v.ticksExisted
     + " nanoTime=" + System.nanoTime() + " throttle=" + BodyPoseTrace.num(v.throttleVar.currentValue)
     + " velocity=" + BodyPoseTrace.num(v.velocity)
     + " serverDeltaR=" + angles(serverDeltaR) + " clientDeltaRBefore=" + angles(clientDeltaRBefore)
     + " rotationApplied=" + angles(rotationApplied)
     + " prevAngles=" + angles(v.prevOrientation.angles) + " currAngles=" + angles(v.orientation.angles));
  }
  if (window.finished() && SUMMARY_LOGGED.putIfAbsent(v.uniqueUUID + ":client", Boolean.TRUE) == null) {
   LOGGER.info(TAG + "summary entity=" + v.uniqueUUID + " key=" + key(v)
     + " suppressBodyAnimation=" + CONFIG.suppressBodyAnimation()
     + " animatedObjectsSeen=" + BodyPoseTrace.summary(FRAME.runMaxDeg()));
  }
 }

 /** Client render thread, HEAD of IV's {@code AEntityC_Renderable#render} for an opaque pass. */
 public static void beginFrame(EntityVehicleF_Physics v) {
  if (!ENABLED) return;
  frameVehicle = null;
  if (!selected(v)) return;
  BodyPoseTrace.Window window = WINDOWS.get(v.uniqueUUID + ":client");
  if (window == null || !window.open()) return;
  frameVehicle = v;
  FRAME.reset();
  frameMaxRotation = null;
  frameSampleRotation = null;
 }

 /**
  * Client render thread, from the redirect around IV's per-object animation multiply. Records the
  * object's animation rotation while a traced frame is open, and returns true when the selected
  * vehicle's object should be drawn without its animation matrix.
  */
 public static boolean onBodyAnimation(EntityVehicleF_Physics v, String objectName, TransformationMatrix animation, boolean blendingEnabled) {
  if (!ENABLED || !selected(v)) return false;
  boolean suppress = CONFIG.suppresses(key(v), String.valueOf(v.uniqueUUID), objectName);
  if (!blendingEnabled && frameVehicle == v) {
   RotationMatrix rotation = new RotationMatrix().set(animation);
   Point3D a = rotation.convertToAngles();
   if (FRAME.offer(objectName, a.x, a.y, a.z, suppress)) frameMaxRotation = rotation;
   if (objectName != null && objectName.equals(CONFIG.sampleObject())) frameSampleRotation = rotation;
  }
  return suppress;
 }

 /** Client render thread, RETURN of IV's {@code AEntityC_Renderable#render} for an opaque pass. */
 public static void endFrame(EntityVehicleF_Physics v, float partialTicks, boolean animationHookApplied) {
  if (!ENABLED || frameVehicle != v) return;
  frameVehicle = null;
  RotationMatrix interpolated = new RotationMatrix();
  v.getInterpolatedOrientation(interpolated, partialTicks);
  Point3D interpAngles = new RotationMatrix().set(interpolated).convertToAngles().copy();
  // What the body object is drawn at: the entity orientation times that object's own animation
  // rotation, unless that object's animation was suppressed this run. The object is the named
  // sample object when -Ddiv.debugBodyPoseObject is set, otherwise the frame's largest animation.
  RotationMatrix rendered = new RotationMatrix().set(interpolated);
  if (CONFIG.sampleObject() != null) {
   if (frameSampleRotation != null && !FRAME.sampleSuppressed()) rendered.multiply(frameSampleRotation);
  } else if (frameMaxRotation != null && !FRAME.maxSuppressed()) {
   rendered.multiply(frameMaxRotation);
  }
  Point3D renderedAngles = rendered.convertToAngles();
  double[] max = FRAME.maxAngles();
  double[] sample = FRAME.sampleAngles();
  String sampleFields = CONFIG.sampleObject() == null ? "" : " sampleObject=" + CONFIG.sampleObject()
    + " sampleSeen=" + FRAME.sampleSeen()
    + " sampleAngles=" + (sample == null ? "none" : BodyPoseTrace.angles(sample[0], sample[1], sample[2]))
    + " sampleSuppressed=" + FRAME.sampleSuppressed();
  LOGGER.info(TAG + "frame frameSeq=" + FRAME_SEQUENCE.getAndIncrement() + " nanoTime=" + System.nanoTime()
    + " entity=" + v.uniqueUUID + " ticksExisted=" + v.ticksExisted + " partialTicks=" + BodyPoseTrace.num(partialTicks)
    + " prevAngles=" + angles(v.prevOrientation.angles) + " currAngles=" + angles(v.orientation.angles)
    + " interpAngles=" + angles(interpAngles)
    + " animatedObjects=" + FRAME.animatedObjects()
    + " animMaxObject=" + (FRAME.maxObject() == null ? "none" : FRAME.maxObject())
    + " animMaxAngles=" + (max == null ? "none" : BodyPoseTrace.angles(max[0], max[1], max[2]))
    + sampleFields
    + " renderedBodyAngles=" + angles(renderedAngles)
    + " bodyAnimationSuppressed=" + CONFIG.suppressBodyAnimation() + " suppressedObjects=" + FRAME.suppressedObjects()
    + " animationHookApplied=" + animationHookApplied);
 }
}
