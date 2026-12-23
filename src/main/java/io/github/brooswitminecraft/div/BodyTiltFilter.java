package io.github.brooswitminecraft.div;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure decision for {@link BodyTiltSuppression}: which of a vehicle's own model-object animations
 * are IV's motion-derived body tilt (a pitch or roll that IV computes from the vehicle's own
 * acceleration or sideways slip), as opposed to every other animation (steering, doors, gauges,
 * wheels and so on).
 *
 * <p>Why this exists: with DIV active, the vehicle's pitch and roll already come from the rigid-body
 * solver. Review 6472434252 on PR #64 drove the real Mercedes 230 twice on the same route: the
 * server rotation trace was identical with and without the body object's animation, but with it the
 * rendered body pitched about four times faster per second than the vehicle's own interpolated pose.
 * IV's tilt variables are first differences of DIV-written motion, so they add a second, unsmoothed
 * tilt on top of a pose that is already physical.
 *
 * <p>An animation is IV body tilt only if all of these hold:
 * <ul>
 * <li>it belongs to the vehicle's chassis/body root object: a model object whose name is one of
 *     {@link #DEFAULT_BODY_ROOT_NAMES} (or the names given in {@code -Ddiv.bodyTiltObjects}) and
 *     that has no {@code applyAfter} of its own. Gauges, antennas and other details keep their own
 *     motion-driven animations, even with the same variable (review 5027113044 on PR #69), and
 *     objects attached to the root with {@code applyAfter} still follow its corrected pose;
 * <li>it is a ROTATION (translations, visibility, scaling and the rest are untouched);
 * <li>its axis is mainly horizontal, so it pitches or rolls the object rather than yawing it;
 * <li>its variable is one of IV's own motion variables in {@link #MOTION_VARIABLES}, or a pack
 *     variable whose {@code variableModifiers} read one of them, however many levels deep.
 * </ul>
 */
public final class BodyTiltFilter {
 /**
  * IV 24.0.0 vehicle variables computed from the vehicle's own frame-to-frame motion
  * ({@code EntityVehicleF_Physics#createComputedVariable}): {@code acceleration} is
  * {@code motion.length() - prevMotion.length()}, the vertical/lateral accelerations and load factor
  * come from the per-tick {@code rotation} delta times speed, and {@code slip}/{@code slip_degrees}
  * from the side vector against velocity. Instrument-only rates ({@code turn_coordinator},
  * {@code turn_indicator}, {@code pitch_indicator}) and steering ({@code slip_understeer}) are left
  * out on purpose.
  */
 public static final Set<String> MOTION_VARIABLES = Set.of(
   "acceleration",
   "vertical_acceleration", "vertical_acceleration_scaled",
   "lateral_acceleration", "lateral_acceleration_scaled",
   "load_factor", "load_factor_scaled",
   "slip", "slip_degrees");

 /** Model object names treated as the chassis/body root when nothing else is configured. */
 public static final Set<String> DEFAULT_BODY_ROOT_NAMES = Set.of("body", "chassis");

 /**
  * Parses {@code -Ddiv.bodyTiltObjects}: a comma-separated list of object names that replaces
  * {@link #DEFAULT_BODY_ROOT_NAMES}. Blank or unset gives the defaults. Names compare without case.
  */
 public static Set<String> bodyRootNames(String configured) {
  if (configured == null || configured.isBlank()) return DEFAULT_BODY_ROOT_NAMES;
  Set<String> names = new HashSet<>();
  for (String name : configured.split(",")) {
   String trimmed = name.trim().toLowerCase(java.util.Locale.ROOT);
   if (!trimmed.isEmpty()) names.add(trimmed);
  }
  return names.isEmpty() ? DEFAULT_BODY_ROOT_NAMES : Set.copyOf(names);
 }

 /** True for a chassis/body root: a listed name (any case) with no {@code applyAfter}. */
 public static boolean isBodyRoot(String objectName, String applyAfter, Set<String> rootNames) {
  if (objectName == null || applyAfter != null) return false;
  return rootNames.contains(objectName.toLowerCase(java.util.Locale.ROOT));
 }

 /** IV's prefix for an inverted variable ({@code ComputedVariable.INVERTED_PREFIX}). */
 static final String INVERTED_PREFIX = "!";

 private BodyTiltFilter() {}

 /** The variable name without IV's inversion prefix. */
 public static String baseName(String variable) {
  if (variable == null) return null;
  String name = variable;
  while (name.startsWith(INVERTED_PREFIX)) name = name.substring(INVERTED_PREFIX.length());
  return name;
 }

 /** True when the rotation axis is mainly horizontal (pitch about X, roll about Z, or between). */
 public static boolean isPitchOrRollAxis(double x, double y, double z) {
  double horizontal = x * x + z * z;
  return horizontal > 0 && horizontal > y * y;
 }

 /**
  * True when {@code variable} is a motion variable, or a pack variable whose modifiers read one.
  *
  * @param modifierInputs for each pack variable that a {@code variableModifiers} entry writes, the
  *     variables its animations read
  */
 public static boolean isMotionDerived(String variable, Map<String, ? extends Collection<String>> modifierInputs) {
  String start = baseName(variable);
  if (start == null) return false;
  Set<String> seen = new HashSet<>();
  Deque<String> pending = new ArrayDeque<>();
  pending.add(start);
  while (!pending.isEmpty()) {
   String name = pending.poll();
   if (!seen.add(name)) continue;
   if (MOTION_VARIABLES.contains(name)) return true;
   Collection<String> inputs = modifierInputs.get(name);
   if (inputs == null) continue;
   for (String input : inputs) {
    String base = baseName(input);
    if (base != null && !seen.contains(base)) pending.add(base);
   }
  }
  return false;
 }

 /** The decision for one animation of an object already known to be the body root. */
 public static boolean isBodyTilt(boolean isRotation, String variable, double axisX, double axisY, double axisZ,
   Map<String, ? extends Collection<String>> modifierInputs) {
  return isRotation && isPitchOrRollAxis(axisX, axisY, axisZ) && isMotionDerived(variable, modifierInputs);
 }
}
