package io.github.brooswitminecraft.div.mixin;
import io.github.brooswitminecraft.div.VehicleMotionDiagnostics;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import minecrafttransportsimulator.entities.instances.PartSeat;
import minecrafttransportsimulator.mcinterface.IWrapperEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * MINECRAFT-638, review 58450's follow-up finding: the diagnostic's tick budget previously armed
 * itself lazily on a vehicle's first physics tick, which happens whenever the entity starts
 * ticking (e.g. a preloaded fixture sitting in the world) - not when anyone actually boards it.
 * Two preloaded cars could both spend their whole budget idling before either drive started.
 * {@code PartSeat#setRider} is IV's own "a rider was actually added/removed" call; injecting its
 * RETURN and checking the rider argument is non-null plus the method's own success return lets
 * this re-arm the boarded vehicle's budget to a fresh window at the exact moment a capture is
 * actually about to start, rather than whenever the fixture happened to load.
 */
@Mixin(value=PartSeat.class, remap=false)
public abstract class VehicleMotionArmMixin {
 @Inject(method="setRider", at=@At("RETURN"))
 private void div$armOnBoard(IWrapperEntity rider, boolean unused, CallbackInfoReturnable<Boolean> cir) {
  if (!VehicleMotionDiagnostics.ENABLED || rider == null || !cir.getReturnValue()) return;
  EntityVehicleF_Physics vehicle = ((PartSeat)(Object)this).vehicleOn;
  if (vehicle != null) VehicleMotionDiagnostics.armVehicle(vehicle.uniqueUUID);
 }
}
