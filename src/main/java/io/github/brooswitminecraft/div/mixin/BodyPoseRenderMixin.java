package io.github.brooswitminecraft.div.mixin;
import io.github.brooswitminecraft.div.BodyPoseDiagnostics;
import minecrafttransportsimulator.entities.components.AEntityC_Renderable;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-only, opt-in ({@code -Ddiv.debugBodyPose=true}): brackets IV's per-entity render call so
 * {@link BodyPoseDiagnostics} can log one frame line per opaque pass of the selected vehicle -
 * IV's previous/current orientation, the interpolated orientation it draws with, and the body
 * animation collected by {@link BodyAnimationMixin} in between. Reads only; changes nothing.
 *
 * <p>{@code require = 0}: this targets IV internals read from upstream source, not from the pinned
 * jar, so a signature mismatch leaves the trace silent instead of stopping the client. If no
 * {@code frame} line appears while {@code tick side=client} lines do, this hook did not bind.
 */
@Mixin(value=AEntityC_Renderable.class, remap=false)
public abstract class BodyPoseRenderMixin {
 private static Boolean div$animationHookApplied;

 @Inject(method="render", at=@At("HEAD"), require=0)
 private void div$bodyPoseFrameStart(boolean blendingEnabled, float partialTicks, CallbackInfo ci) {
  if (!BodyPoseDiagnostics.ENABLED || blendingEnabled) return;
  if ((Object)this instanceof EntityVehicleF_Physics vehicle) BodyPoseDiagnostics.beginFrame(vehicle);
 }

 @Inject(method="render", at=@At("RETURN"), require=0)
 private void div$bodyPoseFrameEnd(boolean blendingEnabled, float partialTicks, CallbackInfo ci) {
  if (!BodyPoseDiagnostics.ENABLED || blendingEnabled) return;
  if ((Object)this instanceof EntityVehicleF_Physics vehicle) BodyPoseDiagnostics.endFrame(vehicle, partialTicks, div$animationHookApplied());
 }

 /** Whether {@link BodyAnimationMixin}'s redirect was merged into IV's class (it is {@code require = 0}). */
 private static boolean div$animationHookApplied() {
  if (div$animationHookApplied == null) {
   boolean found = false;
   try {
    for (var method : Class.forName("minecrafttransportsimulator.rendering.RenderableModelObject").getDeclaredMethods()) {
     if (method.getName().contains("div$bodyAnimation")) { found = true; break; }
    }
   } catch (ReflectiveOperationException | LinkageError e) {
    found = false;
   }
   div$animationHookApplied = found;
  }
  return div$animationHookApplied;
 }
}
