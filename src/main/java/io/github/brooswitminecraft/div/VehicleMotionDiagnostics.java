package io.github.brooswitminecraft.div;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;
import minecrafttransportsimulator.baseclasses.Point3D;
import java.util.UUID;

/**
 * MINECRAFT-638: opt-in diagnostic for the "jerky car body/camera during normal driving" report.
 * Off by default; enabled only via {@code -Ddiv.debugMotion=true}. Logs, once per client tick on
 * the owning side of {@code VehicleMovementMixin#div$move}, exactly the values the ticket's
 * diagnostic pass needs to compare: the server-authoritative delta just received
 * ({@code serverDeltaM}/{@code serverDeltaR}), the delta already applied on this side before this
 * tick ({@code clientDeltaM}/{@code clientDeltaR}, captured BEFORE the mixin overwrites them so a
 * tick where the server delta did not advance since last tick is visible as a zero
 * {@code motionApplied} rather than silently indistinguishable from "no new line at all"), and the
 * resulting world-space chassis pose. {@code System.nanoTime()} is logged alongside so a capture
 * can be time-correlated against Tayne's separate screen recording of the rendered body/seat
 * camera - this class has no rendering/camera access of its own and makes no claim about either.
 *
 * <p>Bounded by a total remaining-tick budget (like {@code GroundContactDiagnostics}'
 * {@code debugGroundContactTicksRemaining}), not per-entity, since the intended capture is one
 * single bounded flat run with one vehicle (brief: "one bounded flat capture"). Budget size is
 * configurable via {@code -Ddiv.debugMotionTicks=<n>} (default 1200 = one minute at 20 TPS) so a
 * capture can be sized to the run without editing code. Zero overhead when disabled: the one
 * {@code ENABLED} check short-circuits before touching the logger or any passed-in value.
 */
public final class VehicleMotionDiagnostics {
 public static final boolean ENABLED = Boolean.getBoolean("div.debugMotion");
 private static final int TOTAL_TICKS = Integer.getInteger("div.debugMotionTicks", 1200);
 private static final Logger LOGGER = LogUtils.getLogger();
 private static volatile int ticksRemaining = TOTAL_TICKS;
 private VehicleMotionDiagnostics() {}

 /** Client-side: the delta this tick actually applied to the chassis, and the pose that resulted,
  * against the server delta that drove it and the delta already on record before this tick.
  * Public: called from {@code mixin.VehicleMovementMixin}, a different package. */
 public static void logClientMove(UUID entityId, Point3D serverDeltaM, Point3D serverDeltaR,
     Point3D clientDeltaMBefore, Point3D clientDeltaRBefore, Point3D motionApplied,
     Point3D rotationApplied, Point3D positionAfter, Point3D orientationAfter) {
  if (!ENABLED || ticksRemaining <= 0) return;
  ticksRemaining--;
  LOGGER.info("[DIV debugMotion] entity="+entityId+" side=client nanoTime="+System.nanoTime()
    +" serverDeltaM="+serverDeltaM+" serverDeltaR="+serverDeltaR
    +" clientDeltaMBefore="+clientDeltaMBefore+" clientDeltaRBefore="+clientDeltaRBefore
    +" motionApplied="+motionApplied+" rotationApplied="+rotationApplied
    +" positionAfter="+positionAfter+" orientationAfter="+orientationAfter
    +" ticksRemaining="+ticksRemaining);
 }

 /** Server-side: the real physics step's own position delta for the same tick, so a client-side
  * stall/catch-up pattern can be checked against whether the server body itself ever stalled.
  * Public: called from {@code mixin.VehicleMovementMixin}, a different package. */
 public static void logServerMove(UUID entityId, Point3D positionBefore, Point3D positionAfter, Point3D motionApplied) {
  if (!ENABLED || ticksRemaining <= 0) return;
  ticksRemaining--;
  LOGGER.info("[DIV debugMotion] entity="+entityId+" side=server nanoTime="+System.nanoTime()
    +" positionBefore="+positionBefore+" positionAfter="+positionAfter+" motionApplied="+motionApplied
    +" ticksRemaining="+ticksRemaining);
 }
}
