package io.github.brooswitminecraft.div.mixin;
import io.github.brooswitminecraft.div.VehicleMotionDiagnostics;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.baseclasses.RotationMatrix;
import minecrafttransportsimulator.entities.components.AEntityB_Existing;
import minecrafttransportsimulator.entities.instances.APart;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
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
 * the final camera transform the frame actually renders; its own boolean return says whether IV
 * actually applied that camera this call.
 *
 * <p>Review 58427's preflight finding: {@code player.getEntityRiding()} is the {@code PartSeat}
 * the player is seated in, NOT the owning vehicle - a prior revision of this mixin logged the
 * seat's own pose labeled as the chassis pose. {@code APart#vehicleOn} is the real owning-vehicle
 * reference; this version logs the vehicle's own {@code prevPosition}/{@code position} and
 * {@code prevOrientation}/{@code orientation} (what the renderer is about to interpolate by
 * {@code partialTicks}) separately from the seat's own pose and its already-computed {@code
 * prevRiderCameraPosition}/{@code riderCameraPosition}, so the two are never conflated again. The
 * logged vehicle UUID is the vehicle's own {@code uniqueUUID} - the same one
 * {@code VehicleMovementMixin}'s per-tick log uses - so the two logs join directly.
 */
@Mixin(value=CameraSystem.class, remap=false)
public abstract class VehicleMotionCameraMixin {
 @Inject(method="adjustCamera", at=@At("RETURN"))
 private static void div$logCameraAdjust(IWrapperPlayer player, Point3D position, RotationMatrix orientation,
     float partialTicks, CallbackInfoReturnable<Boolean> cir) {
  if (!VehicleMotionDiagnostics.ENABLED) return;
  AEntityB_Existing ridden = player.getEntityRiding();
  if (!(ridden instanceof APart)) return;
  EntityVehicleF_Physics vehicle = ((APart) ridden).vehicleOn;
  if (vehicle == null || !VehicleMotionDiagnostics.frameBudgetOpen(vehicle.uniqueUUID)) return;
  VehicleMotionDiagnostics.logCameraFrame(player.getID(), partialTicks, cir.getReturnValue(),
    vehicle.uniqueUUID, vehicle.prevPosition, vehicle.position, vehicle.prevOrientation.angles, vehicle.orientation.angles,
    ridden.uniqueUUID, ridden.prevPosition, ridden.position,
    ridden.prevRiderCameraPosition, ridden.riderCameraPosition, position, orientation.angles);
 }
}
