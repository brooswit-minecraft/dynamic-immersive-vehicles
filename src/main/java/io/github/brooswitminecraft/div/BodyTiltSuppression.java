package io.github.brooswitminecraft.div;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.entities.components.AEntityD_Definable;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.jsondefs.AJSONMultiModelProvider;
import minecrafttransportsimulator.jsondefs.JSONAnimatedObject;
import minecrafttransportsimulator.jsondefs.JSONAnimationDefinition;
import minecrafttransportsimulator.jsondefs.JSONVariableModifier;
import minecrafttransportsimulator.rendering.DurationDelayClock;

/**
 * Client-side only: while DIV drives a vehicle's orientation, IV's motion-derived body tilt is not
 * drawn on that vehicle's chassis/body root object. See {@link BodyTiltFilter} for which animations count
 * and why.
 *
 * <p>What stays exactly as IV draws it: every other model object's animations, motion-driven or not
 * (gauges, antennas, steering, doors and so on); the root's own non-tilt animations (translations,
 * visibility, yaw, other variables); parts such as wheels, which
 * are separate entities with their own switchboxes; the camera code; every vehicle DIV is not
 * driving; and the server, so the physics, collision and part positions DIV reads never change.
 * Anything a pack attaches to a tilted object with {@code applyAfter} follows that object's new,
 * untilted pose, as IV intends for attachments.
 *
 * <p>{@code -Ddiv.keepIvBodyTilt=true} turns this off and restores IV's own drawing exactly.
 */
public final class BodyTiltSuppression {
 /** Opt-out: draw IV's own body tilt even on vehicles DIV drives. */
 public static final boolean KEEP_IV_BODY_TILT = Boolean.getBoolean("div.keepIvBodyTilt");

 /** Chassis/body root object names ({@code -Ddiv.bodyTiltObjects}, default body and chassis). */
 public static final Set<String> BODY_ROOT_NAMES = BodyTiltFilter.bodyRootNames(System.getProperty("div.bodyTiltObjects"));

 private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

 /** Client vehicles whose orientation DIV drove on their latest client tick. Render thread only. */
 private static final Map<EntityVehicleF_Physics, Boolean> CLIENT_OWNED = new WeakHashMap<>();

 /** Per definition: the exact animation objects that are IV body tilt. Render thread only. */
 private static final Map<AJSONMultiModelProvider, Set<JSONAnimationDefinition>> TILT_BY_DEFINITION = new WeakHashMap<>();

 private BodyTiltSuppression() {}

 /** Called once per client tick from the movement hook with that tick's DIV ownership. */
 public static void recordClientOwnership(EntityVehicleF_Physics vehicle, boolean divDrivesOrientation) {
  if (divDrivesOrientation) CLIENT_OWNED.put(vehicle, Boolean.TRUE);
  else CLIENT_OWNED.remove(vehicle);
 }

 /**
  * True when this rotation step should contribute nothing: DIV drives this client vehicle and the
  * animation is one of its own model objects' motion-derived tilts.
  */
 public static boolean suppress(AEntityD_Definable<?> entity, DurationDelayClock clock) {
  if (KEEP_IV_BODY_TILT) return false;
  if (!(entity instanceof EntityVehicleF_Physics vehicle)) return false;
  if (vehicle.world == null || !vehicle.world.isClient()) return false;
  if (!CLIENT_OWNED.containsKey(vehicle)) return false;
  if (vehicle.definition == null || clock == null || clock.animation == null) return false;
  return tiltAnimations(vehicle.definition).contains(clock.animation);
 }

 static Set<JSONAnimationDefinition> tiltAnimations(AJSONMultiModelProvider definition) {
  Set<JSONAnimationDefinition> cached = TILT_BY_DEFINITION.get(definition);
  if (cached == null) {
   List<String> report = new ArrayList<>();
   cached = classify(definition, BODY_ROOT_NAMES, report);
   TILT_BY_DEFINITION.put(definition, cached);
   LOG.info("[DIV body tilt] {}:{} {}: {}", definition.packID, definition.systemName,
     KEEP_IV_BODY_TILT ? "kept (div.keepIvBodyTilt=true)" : "not drawn while DIV drives it",
     report.isEmpty() ? "no chassis/body root object (" + String.join("/", new java.util.TreeSet<>(BODY_ROOT_NAMES)) + ") with motion-derived pitch/roll found" : String.join(", ", report));
  }
  return cached;
 }

 /**
  * The chassis/body root's own rotations that are body tilt, as an identity set of the exact
  * {@link JSONAnimationDefinition} objects IV's switchbox clocks hold. Only root objects
  * ({@link BodyTiltFilter#isBodyRoot}) are looked at; every other object is left alone.
  *
  * @param report receives one "object(variable)" entry per picked animation, and one
  *     "object skipped: applyAfter X" entry for a listed name that is not a root
  */
 static Set<JSONAnimationDefinition> classify(AJSONMultiModelProvider definition, Set<String> rootNames, List<String> report) {
  Set<JSONAnimationDefinition> picked = Collections.newSetFromMap(new IdentityHashMap<>());
  if (definition == null || definition.rendering == null || definition.rendering.animatedObjects == null) return picked;
  Map<String, List<String>> inputs = modifierInputs(definition.variableModifiers);
  for (JSONAnimatedObject object : definition.rendering.animatedObjects) {
   if (object == null || object.animations == null) continue;
   if (!BodyTiltFilter.isBodyRoot(object.objectName, object.applyAfter, rootNames)) {
    if (report != null && object.objectName != null && object.applyAfter != null
      && rootNames.contains(object.objectName.toLowerCase(java.util.Locale.ROOT))) {
     report.add(object.objectName + " skipped: applyAfter " + object.applyAfter);
    }
    continue;
   }
   for (JSONAnimationDefinition animation : object.animations) {
    if (animation == null || animation.axis == null) continue;
    Point3D axis = animation.axis;
    boolean rotation = animation.animationType == JSONAnimationDefinition.AnimationComponentType.ROTATION;
    if (BodyTiltFilter.isBodyTilt(rotation, animation.variable, axis.x, axis.y, axis.z, inputs)) {
     picked.add(animation);
     if (report != null) report.add(object.objectName + "(" + animation.variable + ")");
    }
   }
  }
  return picked;
 }

 /** For each variable a modifier writes, every variable that modifier's animations read. */
 static Map<String, List<String>> modifierInputs(List<JSONVariableModifier> modifiers) {
  Map<String, List<String>> inputs = new HashMap<>();
  if (modifiers == null) return inputs;
  for (JSONVariableModifier modifier : modifiers) {
   if (modifier == null || modifier.variable == null || modifier.animations == null) continue;
   List<String> reads = inputs.computeIfAbsent(BodyTiltFilter.baseName(modifier.variable), k -> new ArrayList<>());
   for (JSONAnimationDefinition animation : modifier.animations) {
    if (animation != null && animation.variable != null) reads.add(animation.variable);
   }
  }
  return inputs;
 }
}
