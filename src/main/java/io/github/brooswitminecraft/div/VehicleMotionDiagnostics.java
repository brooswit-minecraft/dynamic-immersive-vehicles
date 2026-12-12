package io.github.brooswitminecraft.div;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;
import minecrafttransportsimulator.baseclasses.Point3D;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MINECRAFT-638: opt-in diagnostic for the "jerky car body/camera during normal driving" report.
 * Off by default; enabled only via {@code -Ddiv.debugMotion=true}. Three call sites feed this:
 *
 * <ul>
 *  <li>{@code VehicleMovementMixin#div$recordServerDelta} (an {@code @Inject} on IV's own
 *  {@code addToServerDeltas}, called once per real {@code PacketVehicleServerMovement} the client
 *  receives - confirmed by decompiling that packet's {@code handle}) increments a per-entity
 *  arrival counter whenever a non-null motion delta lands on the client side (this project's own
 *  server-side {@code addToServerDeltas(null,null,0)} reset call is excluded by the null check,
 *  so this counts real network arrivals, not our own bookkeeping call).</li>
 *  <li>{@code VehicleMovementMixin#div$move}'s client branch drains that counter once per tick
 *  (review 58408: "cannot count/coherently distinguish 1/0/2 packet arrivals" - this is the fix:
 *  an explicit {@code packetsArrivedThisTick}, not an inference from net applied motion, which a
 *  pair of opposite-signed arrivals could make read as zero even though two packets landed).</li>
 *  <li>{@code VehicleMotionCameraMixin} ({@code @Inject} on IV's {@code CameraSystem.adjustCamera},
 *  {@code RETURN}) logs the ridden entity's own {@code prevPosition}/{@code position} and
 *  {@code prevOrientation}/{@code orientation} (the exact fields the renderer interpolates by
 *  {@code partialTicks} - these are not a reconstruction, they are what the render call itself
 *  just read), the entity's own {@code riderCameraPosition}/{@code prevRiderCameraPosition}, AND
 *  the final camera position/orientation {@code adjustCamera} computed into its own out-params -
 *  the actual rendered chassis pose and the actual final seat-camera transform, same-tick-pair/
 *  {@code partialTicks} timeline as the physics-tick log above, with no external video sync
 *  needed (review 58408's second finding). Each line also carries a monotonic {@code frameSeq}/
 *  {@code frameNanoTime} (review 58416: a bare one-off {@code nanoTime()} with no running
 *  sequence could not prove consecutive lines were actually consecutive, so the frame-stall
 *  branch - one frame's gap from the previous being anomalously large even with steady ticks -
 *  was not actually testable) so a capture can compute inter-frame gaps and detect a stall
 *  directly from the log, independent of any external recording.</li>
 * </ul>
 *
 * <p>Bounded by a total remaining-TICK budget (like {@code GroundContactDiagnostics}'
 * {@code debugGroundContactTicksRemaining}), not per-entity, since the intended capture is one
 * single bounded flat run with one vehicle (brief: "one bounded flat capture"). Budget size is
 * configurable via {@code -Ddiv.debugMotionTicks=<n>} (default 1200 = one minute at 20 TPS).
 * Camera-frame logging is gated on that same window (so it only runs during the intended capture)
 * but does not itself consume ticks from the budget - it runs far more often than 20/s (once per
 * render frame) and bounding it to the tick budget would exhaust the budget on frame count instead
 * of tick count, defeating the "-Ddiv.debugMotionTicks=<n> ticks" sizing contract. Zero overhead
 * when disabled: every entry point's one {@code ENABLED} check short-circuits before touching the
 * logger, the counter map, or any passed-in value.
 */
public final class VehicleMotionDiagnostics {
 public static final boolean ENABLED = Boolean.getBoolean("div.debugMotion");
 private static final int TOTAL_TICKS = Integer.getInteger("div.debugMotionTicks", 1200);
 private static final Logger LOGGER = LogUtils.getLogger();
 private static volatile int ticksRemaining = TOTAL_TICKS;
 private static final Map<UUID, AtomicInteger> pendingArrivals = new ConcurrentHashMap<>();
 // MINECRAFT-638 review 58416: frame logs need a monotonic sequence/time so a frame-stall (one
 // frame's gap from the previous being anomalously large, even with steady server/client ticks)
 // is actually testable from the log - a bare per-call System.nanoTime() with no running
 // sequence cannot be told apart from an out-of-order or dropped log line. frameSequence is a
 // single incrementing counter (not per-entity: one capture drives one camera at a time) so
 // consecutive lines are provably consecutive; frameNanoTime is System.nanoTime() (monotonic,
 // immune to wall-clock adjustments, unlike currentTimeMillis) so consecutive frames' time gap is
 // directly computable from the log alone.
 private static final AtomicLong frameSequence = new AtomicLong();
 private VehicleMotionDiagnostics() {}

 /** Called from the {@code addToServerDeltas} inject whenever a real (non-null-motion) server
  * movement packet lands on the client for this entity. Public: called from
  * {@code mixin.VehicleMovementMixin}, a different package. */
 public static void recordPacketArrival(UUID entityId) {
  if (!ENABLED) return;
  pendingArrivals.computeIfAbsent(entityId, k -> new AtomicInteger()).incrementAndGet();
 }

 /** Reads and resets this entity's arrival count since the last call - the exact "1/0/2 packets
  * this tick" value review 58408 asked for. Public: called from
  * {@code mixin.VehicleMovementMixin}, a different package. */
 public static int drainPacketArrivals(UUID entityId) {
  if (!ENABLED) return 0;
  AtomicInteger counter = pendingArrivals.get(entityId);
  return counter == null ? 0 : counter.getAndSet(0);
 }

 /** Client-side: the delta this tick actually applied to the chassis, and the pose that resulted,
  * against the server delta that drove it, the delta already on record before this tick, and the
  * real packet-arrival count this tick (see {@link #drainPacketArrivals}).
  * Public: called from {@code mixin.VehicleMovementMixin}, a different package. */
 public static void logClientMove(UUID entityId, int packetsArrivedThisTick, Point3D serverDeltaM, Point3D serverDeltaR,
     Point3D clientDeltaMBefore, Point3D clientDeltaRBefore, Point3D motionApplied,
     Point3D rotationApplied, Point3D positionAfter, Point3D orientationAfter) {
  if (!ENABLED || ticksRemaining <= 0) return;
  ticksRemaining--;
  LOGGER.info("[DIV debugMotion] entity="+entityId+" side=client packetsArrivedThisTick="+packetsArrivedThisTick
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
  LOGGER.info("[DIV debugMotion] entity="+entityId+" side=server positionBefore="+positionBefore
    +" positionAfter="+positionAfter+" motionApplied="+motionApplied+" ticksRemaining="+ticksRemaining);
 }

 /** Client-side, once per render frame while the capture window above is open (see class doc for
  * why this does not itself spend the tick budget): the ridden entity's own interpolation inputs
  * (what the renderer is about to lerp by {@code partialTicks}) and the final camera transform
  * {@code CameraSystem.adjustCamera} just computed. Public: called from
  * {@code mixin.VehicleMotionCameraMixin}, a different package. */
 public static void logCameraFrame(UUID playerId, float partialTicks,
     Point3D chassisPrevPosition, Point3D chassisPosition, Point3D chassisPrevAngles, Point3D chassisAngles,
     Point3D seatCameraPrevPosition, Point3D seatCameraPosition,
     Point3D finalCameraPosition, Point3D finalCameraAngles) {
  if (!ENABLED || ticksRemaining <= 0) return;
  LOGGER.info("[DIV debugMotion] side=client frame frameSeq="+frameSequence.getAndIncrement()+" frameNanoTime="+System.nanoTime()
    +" player="+playerId+" partialTicks="+partialTicks
    +" chassisPrevPosition="+chassisPrevPosition+" chassisPosition="+chassisPosition
    +" chassisPrevAngles="+chassisPrevAngles+" chassisAngles="+chassisAngles
    +" seatCameraPrevPosition="+seatCameraPrevPosition+" seatCameraPosition="+seatCameraPosition
    +" finalCameraPosition="+finalCameraPosition+" finalCameraAngles="+finalCameraAngles);
 }
}
