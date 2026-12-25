package io.github.brooswitminecraft.div;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.jsondefs.JSONAnimatedObject;
import minecrafttransportsimulator.jsondefs.JSONAnimationDefinition;
import minecrafttransportsimulator.jsondefs.JSONAnimationDefinition.AnimationComponentType;
import minecrafttransportsimulator.jsondefs.JSONRendering;
import minecrafttransportsimulator.jsondefs.JSONVariableModifier;
import minecrafttransportsimulator.jsondefs.JSONVehicle;
import minecrafttransportsimulator.baseclasses.AnimationSwitchbox;
import minecrafttransportsimulator.entities.components.AEntityD_Definable;
import minecrafttransportsimulator.rendering.DurationDelayClock;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression for review 6472434252 on PR #64: only IV's motion-derived body pitch/roll is dropped
 * on a DIV-driven vehicle; steering, doors, yaw, translations and unrelated variables stay.
 * Uses the real IV JSON definition types, no live world.
 */
class BodyTiltFilterTest {
 private static final Map<String, List<String>> NONE = Map.of();

 @Test void pitchAndRollAxesCountYawDoesNot() {
  assertTrue(BodyTiltFilter.isPitchOrRollAxis(1, 0, 0));
  assertTrue(BodyTiltFilter.isPitchOrRollAxis(0, 0, -4));
  assertTrue(BodyTiltFilter.isPitchOrRollAxis(0.7, 0.2, 0.7));
  assertFalse(BodyTiltFilter.isPitchOrRollAxis(0, 1, 0));
  assertFalse(BodyTiltFilter.isPitchOrRollAxis(0.2, 1, 0.2));
  assertFalse(BodyTiltFilter.isPitchOrRollAxis(0, 0, 0));
 }

 @Test void motionVariablesAndInvertedFormsCount() {
  for (String v : BodyTiltFilter.MOTION_VARIABLES) {
   assertTrue(BodyTiltFilter.isMotionDerived(v, NONE), v);
   assertTrue(BodyTiltFilter.isMotionDerived("!" + v, NONE), "!" + v);
  }
  for (String v : List.of("rudder", "door", "speed", "pitch", "roll", "slip_understeer", "turn_coordinator", "tick")) {
   assertFalse(BodyTiltFilter.isMotionDerived(v, NONE), v);
  }
  assertFalse(BodyTiltFilter.isMotionDerived(null, NONE));
 }

 @Test void packVariablesFollowTheirModifiersAndCyclesEnd() {
  Map<String, List<String>> inputs = Map.of(
    "body_roll", List.of("roll_smooth"),
    "roll_smooth", List.of("!slip"),
    "loop_a", List.of("loop_b"),
    "loop_b", List.of("loop_a"),
    "door_angle", List.of("door"));
  assertTrue(BodyTiltFilter.isMotionDerived("body_roll", inputs));
  assertTrue(BodyTiltFilter.isMotionDerived("!body_roll", inputs));
  assertFalse(BodyTiltFilter.isMotionDerived("loop_a", inputs));
  assertFalse(BodyTiltFilter.isMotionDerived("door_angle", inputs));
 }

 @Test void onlyRotationsAreBodyTilt() {
  assertTrue(BodyTiltFilter.isBodyTilt(true, "acceleration", 1, 0, 0, NONE));
  assertFalse(BodyTiltFilter.isBodyTilt(false, "acceleration", 1, 0, 0, NONE));
 }

 private static JSONAnimationDefinition anim(AnimationComponentType type, String variable, double x, double y, double z) {
  var a = new JSONAnimationDefinition();
  a.animationType = type;
  a.variable = variable;
  a.axis = new Point3D(x, y, z);
  return a;
 }

 private static JSONAnimatedObject object(String name, JSONAnimationDefinition... animations) {
  return object(name, null, animations);
 }

 private static JSONAnimatedObject object(String name, String applyAfter, JSONAnimationDefinition... animations) {
  var o = new JSONAnimatedObject();
  o.objectName = name;
  o.applyAfter = applyAfter;
  o.animations = new ArrayList<>(List.of(animations));
  return o;
 }

 /**
  * Review 5027113044 on PR #69: the same motion variables on objects other than the chassis/body
  * root are independent details and must keep animating; a follower attached with applyAfter
  * keeps its own animation and only inherits the root's corrected pose.
  */
 @Test void sameVariableOnNonBodyObjectsIsKept() {
  var bodyPitch = anim(AnimationComponentType.ROTATION, "acceleration", -20, 0, 0);
  var bodyRoll = anim(AnimationComponentType.ROTATION, "slip", 0, 0, 3);
  var gaugeNeedle = anim(AnimationComponentType.ROTATION, "load_factor", 0, 0, -90);
  var antennaSway = anim(AnimationComponentType.ROTATION, "acceleration", -30, 0, 0);
  var mirrorWobble = anim(AnimationComponentType.ROTATION, "slip", 0, 0, 2);
  var spoilerFollower = anim(AnimationComponentType.ROTATION, "acceleration", 10, 0, 0);

  var vehicle = new JSONVehicle();
  vehicle.rendering = new JSONRendering();
  vehicle.rendering.animatedObjects = List.of(
    object("Body", bodyPitch, bodyRoll),
    object("gauge_gforce", gaugeNeedle),
    object("antenna", antennaSway),
    object("mirror_l", mirrorWobble),
    object("spoiler", "Body", spoilerFollower));

  Set<JSONAnimationDefinition> picked = BodyTiltSuppression.classify(vehicle, BodyTiltFilter.DEFAULT_BODY_ROOT_NAMES, new ArrayList<>());
  assertEquals(2, picked.size());
  assertTrue(picked.contains(bodyPitch));
  assertTrue(picked.contains(bodyRoll));
  assertFalse(picked.contains(gaugeNeedle));
  assertFalse(picked.contains(antennaSway));
  assertFalse(picked.contains(mirrorWobble));
  assertFalse(picked.contains(spoilerFollower));
 }

 @Test void bodyThatIsAttachedToSomethingElseIsNotARoot() {
  var attachedPitch = anim(AnimationComponentType.ROTATION, "acceleration", -20, 0, 0);
  var vehicle = new JSONVehicle();
  vehicle.rendering = new JSONRendering();
  vehicle.rendering.animatedObjects = List.of(object("body", "frame", attachedPitch));
  List<String> report = new ArrayList<>();
  assertTrue(BodyTiltSuppression.classify(vehicle, BodyTiltFilter.DEFAULT_BODY_ROOT_NAMES, report).isEmpty());
  assertEquals(List.of("body skipped: applyAfter frame"), report);
 }

 @Test void configuredRootNamesReplaceTheDefaults() {
  assertEquals(BodyTiltFilter.DEFAULT_BODY_ROOT_NAMES, BodyTiltFilter.bodyRootNames(null));
  assertEquals(BodyTiltFilter.DEFAULT_BODY_ROOT_NAMES, BodyTiltFilter.bodyRootNames(" , "));
  Set<String> names = BodyTiltFilter.bodyRootNames(" Shell, cab ");
  assertEquals(Set.of("shell", "cab"), names);
  assertTrue(BodyTiltFilter.isBodyRoot("SHELL", null, names));
  assertFalse(BodyTiltFilter.isBodyRoot("body", null, names));
  assertFalse(BodyTiltFilter.isBodyRoot("cab", "shell", names));
  assertFalse(BodyTiltFilter.isBodyRoot(null, null, names));
 }

 @Test void carDefinitionKeepsEverythingButMotionTilt() {
  var bodyPitch = anim(AnimationComponentType.ROTATION, "acceleration", -20, 0, 0);
  var bodyRoll = anim(AnimationComponentType.ROTATION, "body_roll", 0, 0, 3);
  var bodySquat = anim(AnimationComponentType.TRANSLATION, "acceleration", 0, -0.1, 0);
  var bodyYawFromSlip = anim(AnimationComponentType.ROTATION, "slip", 0, 2, 0);
  var bodyRollFromRoad = anim(AnimationComponentType.ROTATION, "roll", 0, 0, 1);
  var steering = anim(AnimationComponentType.ROTATION, "rudder", 0, 0, 1);
  var door = anim(AnimationComponentType.ROTATION, "door", 0, 60, 0);
  var hood = anim(AnimationComponentType.ROTATION, "hood", 45, 0, 0);
  var visibility = anim(AnimationComponentType.VISIBILITY, "slip", 0, 0, 0);

  var modifier = new JSONVariableModifier();
  modifier.variable = "body_roll";
  modifier.animations = List.of(anim(AnimationComponentType.TRANSLATION, "slip", 0, 1, 0));

  var vehicle = new JSONVehicle();
  vehicle.variableModifiers = List.of(modifier);
  vehicle.rendering = new JSONRendering();
  vehicle.rendering.animatedObjects = List.of(
    object("body", bodyPitch, bodyRoll, bodySquat, bodyYawFromSlip, bodyRollFromRoad, visibility),
    object("steering_wheel", steering),
    object("door_l", door),
    object("hood", hood),
    object("empty"));

  List<String> report = new ArrayList<>();
  Set<JSONAnimationDefinition> picked = BodyTiltSuppression.classify(vehicle, BodyTiltFilter.DEFAULT_BODY_ROOT_NAMES, report);

  assertEquals(2, picked.size());
  assertTrue(picked.contains(bodyPitch));
  assertTrue(picked.contains(bodyRoll));
  assertEquals(List.of("body(acceleration)", "body(body_roll)"), report);
  // Identity, not equality: a structurally equal copy is not the switchbox's animation.
  assertFalse(picked.contains(anim(AnimationComponentType.ROTATION, "acceleration", -20, 0, 0)));
 }

 @Test void missingRenderingPicksNothing() {
  assertTrue(BodyTiltSuppression.classify(new JSONVehicle(), BodyTiltFilter.DEFAULT_BODY_ROOT_NAMES, new ArrayList<>()).isEmpty());
  assertTrue(BodyTiltSuppression.classify(null, BodyTiltFilter.DEFAULT_BODY_ROOT_NAMES, null).isEmpty());
 }

 /**
  * The client hook (BodyTiltMixin) only binds on a real client, which CI does not launch, so pin
  * the exact pinned-IV signatures it and BodyTiltSuppression rely on here instead.
  */
 @Test void pinnedIvStillHasTheHookedSignatures() throws Exception {
  Method runRotation = AnimationSwitchbox.class.getMethod("runRotation", DurationDelayClock.class, float.class);
  assertEquals(void.class, runRotation.getReturnType());
  Method read = AEntityD_Definable.class.getMethod("getAnimatedVariableValue", DurationDelayClock.class, double.class, float.class);
  assertEquals(double.class, read.getReturnType());
  assertFalse(Modifier.isStatic(read.getModifiers()));
  assertEquals(JSONAnimationDefinition.class, DurationDelayClock.class.getField("animation").getType());
 }
}
