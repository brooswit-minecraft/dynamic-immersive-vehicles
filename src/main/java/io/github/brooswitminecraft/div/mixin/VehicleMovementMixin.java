package io.github.brooswitminecraft.div.mixin;
import io.github.brooswitminecraft.div.BodyPoseDiagnostics;
import io.github.brooswitminecraft.div.BodyTiltSuppression;
import io.github.brooswitminecraft.div.PhysicsBridge;
import io.github.brooswitminecraft.div.VehicleMotionDiagnostics;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(targets="minecrafttransportsimulator.entities.instances.AEntityVehicleD_Moving", remap=false)
public abstract class VehicleMovementMixin {
 @Shadow @Final private Point3D motionApplied;
 @Shadow @Final private Point3D serverDeltaM;
 @Shadow @Final private Point3D serverDeltaR;
 @Shadow @Final private Point3D clientDeltaM;
 @Shadow @Final private Point3D clientDeltaR;
 @Inject(method="performGroundOperations", at=@At("HEAD"), cancellable=true)
 private void div$ground(CallbackInfo ci) {
  if (PhysicsBridge.active((EntityVehicleF_Physics)(Object)this)) ci.cancel();
 }
 @Inject(method="moveVehicle", at=@At("HEAD"), cancellable=true)
 private void div$move(CallbackInfo ci) {
  EntityVehicleF_Physics vehicle = (EntityVehicleF_Physics)(Object)this;
  boolean divActive = PhysicsBridge.active(vehicle);
  // Client only: lets the renderer skip IV's motion-derived body tilt while DIV drives this
  // vehicle's orientation (BodyTiltSuppression). Records the same decision this hook acts on.
  if (vehicle.world.isClient()) BodyTiltSuppression.recordClientOwnership(vehicle, divActive);
  if (!divActive) return;
  if (vehicle.world.isClient()) {
   Point3D clientDeltaMBefore = VehicleMotionDiagnostics.ENABLED ? clientDeltaM.copy() : null;
   Point3D clientDeltaRBefore = VehicleMotionDiagnostics.ENABLED ? clientDeltaR.copy() : null;
   Point3D bodyPoseClientDeltaRBefore = BodyPoseDiagnostics.ENABLED ? clientDeltaR.copy() : null;
   // Consume the existing IV movement stream instead of running a second physics solver.
   motionApplied.set(serverDeltaM).subtract(clientDeltaM);
   vehicle.position.add(motionApplied);
   vehicle.motion.set(motionApplied).scale(1 / vehicle.speedFactor);
   Point3D rotationApplied = serverDeltaR.copy().subtract(clientDeltaR);
   vehicle.orientation.angles.add(rotationApplied);
   vehicle.orientation.updateToAngles();
   clientDeltaM.set(serverDeltaM);
   clientDeltaR.set(serverDeltaR);
   if (BodyPoseDiagnostics.ENABLED) BodyPoseDiagnostics.logClientTick(vehicle, serverDeltaR, bodyPoseClientDeltaRBefore, rotationApplied);
   if (VehicleMotionDiagnostics.ENABLED) {
    int packetsArrivedThisTick = VehicleMotionDiagnostics.drainPacketArrivals(vehicle.uniqueUUID);
    VehicleMotionDiagnostics.logClientMove(vehicle.uniqueUUID, packetsArrivedThisTick, serverDeltaM, serverDeltaR,
      clientDeltaMBefore, clientDeltaRBefore, motionApplied, rotationApplied,
      vehicle.position, vehicle.orientation.angles);
   }
  } else {
   if (BodyPoseDiagnostics.ENABLED) BodyPoseDiagnostics.driveTick(vehicle);
   Point3D before = vehicle.position.copy();
   PhysicsBridge.step(vehicle);
   motionApplied.set(vehicle.position).subtract(before);
   vehicle.addToServerDeltas(null, null, 0);
   if (BodyPoseDiagnostics.ENABLED) BodyPoseDiagnostics.logServerTick(vehicle, serverDeltaR);
   if (VehicleMotionDiagnostics.ENABLED) {
    VehicleMotionDiagnostics.logServerMove(vehicle.uniqueUUID, before, vehicle.position, motionApplied);
   }
  }
  ci.cancel();
 }

 // Fires once per real PacketVehicleServerMovement#handle call on the client (confirmed by
 // decompiling that packet: it calls this exact method with a non-null motion) - a genuine
 // network-delta arrival, distinct from this project's own server-side bookkeeping call
 // immediately above (addToServerDeltas(null, null, 0)), which the null check excludes. This is
 // the actual per-packet arrival count review 58408 asked for, not an inference from whether
 // motionApplied came out non-zero (which a tick with two opposite-signed arrivals could make
 // read as zero even though two packets really landed).
 @Inject(method="addToServerDeltas", at=@At("HEAD"))
 private void div$recordServerDelta(Point3D motion, Point3D rotation, double parentDelta, CallbackInfo ci) {
  if (!VehicleMotionDiagnostics.ENABLED || motion == null) return;
  EntityVehicleF_Physics vehicle = (EntityVehicleF_Physics)(Object)this;
  if (vehicle.world.isClient()) VehicleMotionDiagnostics.recordPacketArrival(vehicle.uniqueUUID);
 }
}
