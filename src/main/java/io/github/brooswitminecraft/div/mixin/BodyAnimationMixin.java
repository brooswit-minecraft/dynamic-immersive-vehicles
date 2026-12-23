package io.github.brooswitminecraft.div.mixin;
import io.github.brooswitminecraft.div.BodyPoseDiagnostics;
import minecrafttransportsimulator.baseclasses.TransformationMatrix;
import minecrafttransportsimulator.entities.components.AEntityD_Definable;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.rendering.RenderableModelObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Client-only, opt-in ({@code -Ddiv.debugBodyPose=true}): wraps the one place IV applies a model
 * object's JSON animation matrix to its render transform ({@code RenderableModelObject#render}:
 * {@code renderable.transform.set(transform).multiply(switchbox.netMatrix)}).
 *
 * <p>For the selected vehicle's own main model it records each object's animation rotation for
 * the frame line, and with {@code -Ddiv.debugBodyPoseSuppressBodyAnimation=true} skips that
 * multiply so the object is drawn at the entity's interpolated orientation alone. This is
 * renderer-only: IV's switchboxes still run (visibility and state are unchanged), parts such as
 * wheels render through their own entity and keep their animation, the camera is computed
 * separately, and the server and physics never see it. Off, or for any other entity, the call is
 * exactly IV's own multiply.
 *
 * <p>{@code require = 0} for the same reason as {@link BodyPoseRenderMixin}; each frame line
 * reports {@code animationHookApplied} so a run can tell "not bound" from "no animated objects".
 */
@Mixin(value=RenderableModelObject.class, remap=false)
public abstract class BodyAnimationMixin {
 @Redirect(method="render",
   at=@At(value="INVOKE",
     target="Lminecrafttransportsimulator/baseclasses/TransformationMatrix;multiply(Lminecrafttransportsimulator/baseclasses/TransformationMatrix;)Lminecrafttransportsimulator/baseclasses/TransformationMatrix;",
     ordinal=0),
   require=0)
 private TransformationMatrix div$bodyAnimation(TransformationMatrix objectTransform, TransformationMatrix animation,
   AEntityD_Definable<?> entity, TransformationMatrix entityTransform, boolean blendingEnabled, float partialTicks) {
  if (BodyPoseDiagnostics.ENABLED && entity instanceof EntityVehicleF_Physics vehicle
    && BodyPoseDiagnostics.onBodyAnimation(vehicle, ((RenderableModelObject)(Object)this).renderable.vertexObject.name, animation, blendingEnabled)) {
   return objectTransform;
  }
  return objectTransform.multiply(animation);
 }
}
