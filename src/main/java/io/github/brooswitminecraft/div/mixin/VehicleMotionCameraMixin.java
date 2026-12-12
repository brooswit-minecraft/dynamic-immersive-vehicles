package io.github.brooswitminecraft.div.mixin;
import io.github.brooswitminecraft.div.VehicleMotionDiagnostics;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.baseclasses.RotationMatrix;
import minecrafttransportsimulator.entities.components.AEntityB_Existing;
import minecrafttransportsimulator.mcinterface.IWrapperPlayer;
import minecrafttransportsimulator.systems.CameraSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * MINECRAFT-638, client-only (review 58408: "does not capture rendered chassis/final seat-camera
 * transforms or frame timestamps; log nanoTime alone cannot synchronize an ordinary separate
 * video"). {@code CameraSystem.adjustCamera} is called once per render frame with the exact
 * ridden entity and {@code partialTicks}, and mutates {@code position}/{@code orientation} into
 * the final camera transform the frame actually renders - logging that at {@code RETURN}, along
 * with the ridden entity's own {@code prevPosition}/{@code position} and {@code
 * prevOrientation}/{@code orientation} (what the renderer is about to interpolate between) and
 * its already-computed {@code prevRiderCameraPosition}/{@code riderCameraPosition}, needs no
 * external recording or wall-clock sync at all: {@code partialTicks} plus the same prev/current
 * pair the per-tick physics log in {@code VehicleMovementMixin} already reports IS the shared
 * timeline (see {@link VehicleMotionDiagnostics} class doc for the full three-call-site picture).
 */
@Mixin(value=CameraSystem.class, remap=false)
public abstract class VehicleMotionCameraMixin {
 @Inject(method="adjustCamera", at=@At("RETURN"))
 private static void div$logCameraAdjust(IWrapperPlayer player, Point3D position, RotationMatrix orientation,
     float partialTicks, CallbackInfoReturnable<Boolean> cir) {
  if (!VehicleMotionDiagnostics.ENABLED) return;
  AEntityB_Existing ridden = player.getEntityRiding();
  if (ridden == null) return;
  VehicleMotionDiagnostics.logCameraFrame(player.getID(), partialTicks,
    ridden.prevPosition, ridden.position, ridden.prevOrientation.angles, ridden.orientation.angles,
    ridden.prevRiderCameraPosition, ridden.riderCameraPosition, position, orientation.angles);
 }
}
