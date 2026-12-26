package io.github.brooswitminecraft.div.mixin;
import io.github.brooswitminecraft.div.BodyTiltSuppression;
import io.github.brooswitminecraft.div.MovedByRebuild;
import io.github.brooswitminecraft.div.PhysicsBridge;
import io.github.brooswitminecraft.div.StreamedMotion;
import io.github.brooswitminecraft.div.VehicleMotionDiagnostics;
import minecrafttransportsimulator.baseclasses.Point3D;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(targets="minecrafttransportsimulator.entities.instances.AEntityVehicleD_Moving", remap=false)
public abstract class VehicleMovementMixin implements MovedByRebuild {
 @Shadow @Final private Point3D motionApplied;
 @Shadow @Final private Point3D serverDeltaM;
 @Shadow @Final private Point3D serverDeltaR;
 @Shadow @Final private Point3D clientDeltaM;
 @Shadow @Final private Point3D clientDeltaR;
 @Unique private final StreamedMotion div$streamed = new StreamedMotion();
 /** Movement of this tick that a rebuilt physics body already made, not yet sent to clients. */
 @Unique private final Point3D div$rebuildMotion = new Point3D();
 @Override public void div$movedByRebuild(double x, double y, double z) { div$rebuildMotion.add(x, y, z); }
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
  if (!divActive) {
   div$streamed.forget();
   // Handed back to Immersive Vehicles in the very tick a new body was due: that body's last movement
   // was never sent, and Immersive Vehicles now moves the vehicle itself. So it starts from where
   // clients last saw it, or it would stand elsewhere on their screens from now on.
   vehicle.position.subtract(div$rebuildMotion);
   div$rebuildMotion.set(0, 0, 0);
   return;
  }
  if (vehicle.world.isClient()) {
   Point3D clientDeltaMBefore = VehicleMotionDiagnostics.ENABLED ? clientDeltaM.copy() : null;
   Point3D clientDeltaRBefore = VehicleMotionDiagnostics.ENABLED ? clientDeltaR.copy() : null;
   // Consume the existing IV movement stream instead of running a second physics solver.
   motionApplied.set(serverDeltaM).subtract(clientDeltaM);
   vehicle.position.add(motionApplied);
   // The speed Immersive Vehicles reads for its keys and gauges, steady over uneven packet arrivals.
   div$streamed.tick();
   vehicle.motion.set(div$streamed.x, div$streamed.y, div$streamed.z).scale(1 / vehicle.speedFactor);
   Point3D rotationApplied = serverDeltaR.copy().subtract(clientDeltaR);
   vehicle.orientation.angles.add(rotationApplied);
   vehicle.orientation.updateToAngles();
   clientDeltaM.set(serverDeltaM);
   clientDeltaR.set(serverDeltaR);
   if (VehicleMotionDiagnostics.ENABLED) {
    int packetsArrivedThisTick = VehicleMotionDiagnostics.drainPacketArrivals(vehicle.uniqueUUID);
    VehicleMotionDiagnostics.logClientMove(vehicle.uniqueUUID, packetsArrivedThisTick, serverDeltaM, serverDeltaR,
      clientDeltaMBefore, clientDeltaRBefore, motionApplied, rotationApplied,
      vehicle.position, vehicle.orientation.angles);
   }
  } else {
   Point3D before = vehicle.position.copy();
   PhysicsBridge.step(vehicle);
   motionApplied.set(vehicle.position).subtract(before).add(div$rebuildMotion);
   div$rebuildMotion.set(0, 0, 0);
   vehicle.addToServerDeltas(null, null, 0);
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
  if (motion == null) return;
  EntityVehicleF_Physics vehicle = (EntityVehicleF_Physics)(Object)this;
  if (!vehicle.world.isClient()) return;
  div$streamed.arrived(motion.x, motion.y, motion.z);
  if (VehicleMotionDiagnostics.ENABLED) VehicleMotionDiagnostics.recordPacketArrival(vehicle.uniqueUUID);
 }
}
