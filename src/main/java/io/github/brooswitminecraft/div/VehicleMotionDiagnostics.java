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
 * Off by default; enabled only via {@code -Ddiv.debugMotion=true}. Call sites feed this:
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
 *  {@code RETURN}) logs the OWNING VEHICLE's own {@code prevPosition}/{@code position} and
 *  {@code prevOrientation}/{@code orientation} (what the renderer interpolates by
 *  {@code partialTicks}), the SEAT's own pose and {@code riderCameraPosition}/
 *  {@code prevRiderCameraPosition} (John's preflight, comment 58427: {@code
 *  player.getEntityRiding()} is the {@code PartSeat}, NOT the owning vehicle - a prior revision
 *  mislabeled the seat's own pose as the chassis pose; {@code APart#vehicleOn} is the real
 *  owning-vehicle reference, logged here separately from the seat so the two are never conflated
 *  again), the final camera position/orientation {@code adjustCamera} computed into its own
 *  out-params, AND whether IV actually applied that camera ({@code adjustCamera}'s own boolean
 *  return) - the actual rendered chassis pose and the actual final seat-camera transform,
 *  same-tick-pair/{@code partialTicks} timeline as the physics-tick log above, with no external
 *  video sync needed (review 58408's second finding). Each line also carries a monotonic
 *  {@code frameSeq}/{@code frameNanoTime} (review 58416: a bare one-off {@code nanoTime()} with
 *  no running sequence could not prove consecutive lines were actually consecutive, so the
 *  frame-stall branch was not actually testable) so a capture can compute inter-frame gaps and
 *  detect a stall directly from the log. The logged vehicle UUID is the same {@code uniqueUUID}
 *  the physics-tick log uses, so the two logs join directly (comment 58427's "verify the frame
 *  vehicle UUID joins the tick entity UUID").</li>
 *  <li>{@code VehicleMotionArmMixin} ({@code @Inject} on IV's {@code PartSeat#setRider}, RETURN)
 *  calls {@link #armVehicle} when a rider is actually added, giving the boarded vehicle a fresh
 *  budget at that exact moment (review 58450).</li>
 * </ul>
 *
 * <p>Review 58458's finding: {@code logClientMove}/{@code logServerMove} had no {@code
 * System.nanoTime()} at all (only {@code frameNanoTime} did), so a tick row and a frame row could
 * not be time-aligned within the same integrated JVM run; both now carry their own {@code
 * tickNanoTime}. Separately, {@code CameraSystem.adjustCamera} multiplies its {@code orientation}
 * out-param's rotation matrix in place but does NOT refresh that object's own cached {@code
 * .angles} Point3D - IV's own renderer only calls {@code convertToAngles()} (which refreshes that
 * cache) AFTER {@code adjustCamera} returns, i.e. after this mixin's hook already ran. Reading
 * {@code orientation.angles} directly at that point returned the PRIOR frame's cached angles, not
 * the angles the matrix this frame actually computes - useless for diagnosing jerk.
 * {@code VehicleMotionCameraMixin} now derives {@code finalCameraAngles} from a scratch copy of
 * the matrix ({@code new RotationMatrix().set(orientation).convertToAngles()}), never calling
 * {@code convertToAngles()} on the real camera object, so the real camera's own cache is never
 * mutated by this diagnostic.
 *
 * <p>Bounded by a remaining-TICK budget PER (entity UUID, side) - review 58427's second finding:
 * a single shared counter meant one active vehicle (client tick + server tick, both decrementing
 * the same counter) exhausted a nominal "1200 ticks = 60s at 20 TPS" budget in ~30s, and the
 * budget never reset on a car swap (a different vehicle's first tick found the shared counter
 * already spent). Keying by {@code entityId+":"+side} (the same keying {@code
 * GroundContactDiagnostics} already uses) gives each vehicle's own side its own budget, with no
 * cross-vehicle or cross-side interference. {@code VehicleMotionArmMixin} explicitly (re)arms a
 * vehicle's budget to a fresh {@code TOTAL_TICKS} at the moment a rider actually boards it
 * ({@code PartSeat#setRider}) - review 58450's follow-up finding: arming lazily on first TICK
 * (rather than on boarding) let a preloaded/idling fixture spend its whole budget before anyone
 * ever got in it, with two preloaded cars both able to expire before the second drive; boarding
 * is the moment a capture is actually about to start. {@link #consumeTick} still lazily creates a
 * budget on first tick as a fallback for a vehicle somehow ticking with no boarding event.
 * {@code ticksRemaining}/{@code vehicleTicksRemaining} on every log line (review 58450: the
 * per-key refactor had dropped this, removing the only way to tell "budget ran out mid-run" from
 * "nothing happened") let an operator verify a vehicle's own remaining budget directly from the
 * log, before and during a capture. Budget size is configurable via
 * {@code -Ddiv.debugMotionTicks=<n>} (default 1200 = one minute at 20 TPS) per (entity, side).
 * Camera-frame logging is gated on the ridden vehicle's own CLIENT-side budget (so it only runs
 * during that vehicle's intended capture window) but does not itself consume ticks from that
 * budget - it runs far more often than 20/s (once per render frame) and bounding it to the tick
 * budget would exhaust the budget on frame count instead of tick count, defeating the
 * "-Ddiv.debugMotionTicks=<n> ticks" sizing contract. Zero overhead when disabled: every entry
 * point's one {@code ENABLED} check short-circuits before touching the logger, any map, or any
 * passed-in value.
 */
public final class VehicleMotionDiagnostics {
 public static final boolean ENABLED = Boolean.getBoolean("div.debugMotion");
 private static final int TOTAL_TICKS = Integer.getInteger("div.debugMotionTicks", 1200);
 private static final Logger LOGGER = LogUtils.getLogger();
 private static final Map<UUID, AtomicInteger> pendingArrivals = new ConcurrentHashMap<>();
 // Keyed by entity UUID AND side together (review 58427): a single shared counter let one active
 // vehicle's client tick and server tick both decrement the SAME budget every game tick (exhausting
 // a nominal 1200-tick/60s budget in ~30s), and never reset when a different vehicle's first tick
 // found it already spent. Each (entity, side) key gets its own fresh AtomicInteger, created lazily
 // at TOTAL_TICKS on that key's first tick - a car swap is itself the rearm, for free.
 private static final Map<String, AtomicInteger> ticksRemainingByKey = new ConcurrentHashMap<>();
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

 private static String sideKey(UUID entityId, boolean isClient) { return entityId + ":" + (isClient ? "client" : "server"); }

 /** Consumes one tick of this (entity, side)'s own budget; returns the remaining count AFTER this
  * tick (negative once exhausted), for both the proceed-or-not check and the log line's own
  * {@code ticksRemaining} field (review 58450: the per-key refactor dropped that field entirely,
  * removing the operator's only way to tell "budget ran out mid-run" from "nothing happened").
  * Lazily creates a fresh {@code TOTAL_TICKS} budget for a key seen for the first time - a
  * fallback only; the normal path is {@link #armVehicle} arming it explicitly on boarding. */
 private static int consumeTick(UUID entityId, boolean isClient) {
  AtomicInteger counter = ticksRemainingByKey.computeIfAbsent(sideKey(entityId, isClient), k -> new AtomicInteger(TOTAL_TICKS));
  return counter.decrementAndGet();
 }

 /** Explicitly (re)arms both sides' budgets for this vehicle to a fresh {@code TOTAL_TICKS},
  * called on actual boarding (review 58450: the lazy first-tick arm let a preloaded/idling
  * fixture spend its whole budget before anyone ever got in it, and two preloaded cars could both
  * expire before the second drive) - boarding is the moment a capture is actually about to start,
  * not whenever the entity first happens to tick. Public: called from
  * {@code mixin.VehicleMotionArmMixin}, a different package. */
 public static void armVehicle(UUID vehicleId) {
  if (!ENABLED) return;
  ticksRemainingByKey.put(sideKey(vehicleId, true), new AtomicInteger(TOTAL_TICKS));
  ticksRemainingByKey.put(sideKey(vehicleId, false), new AtomicInteger(TOTAL_TICKS));
 }

 /** True while the given vehicle's own CLIENT-side tick budget is still open (or not yet started -
  * a vehicle with no client tick logged yet has spent nothing). Does not itself consume budget;
  * see the class doc for why frame logging must not spend ticks. Public: called from
  * {@code mixin.VehicleMotionCameraMixin}, a different package. */
 public static boolean frameBudgetOpen(UUID vehicleId) {
  if (!ENABLED) return false;
  AtomicInteger counter = ticksRemainingByKey.get(sideKey(vehicleId, true));
  return counter == null || counter.get() > 0;
 }

 /** Non-consuming read of this vehicle's own remaining client-side tick budget, for the frame
  * log's own {@code vehicleTicksRemaining} field (review 58450) - {@code TOTAL_TICKS} if nothing
  * has armed/ticked it yet, matching {@link #frameBudgetOpen}'s "not yet started" treatment. */
 private static int remainingClientTicks(UUID vehicleId) {
  AtomicInteger counter = ticksRemainingByKey.get(sideKey(vehicleId, true));
  return counter == null ? TOTAL_TICKS : counter.get();
 }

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
  if (!ENABLED) return;
  int ticksRemaining = consumeTick(entityId, true);
  if (ticksRemaining < 0) return;
  LOGGER.info("[DIV debugMotion] entity="+entityId+" side=client tickNanoTime="+System.nanoTime()
    +" packetsArrivedThisTick="+packetsArrivedThisTick
    +" serverDeltaM="+serverDeltaM+" serverDeltaR="+serverDeltaR
    +" clientDeltaMBefore="+clientDeltaMBefore+" clientDeltaRBefore="+clientDeltaRBefore
    +" motionApplied="+motionApplied+" rotationApplied="+rotationApplied
    +" positionAfter="+positionAfter+" orientationAfter="+orientationAfter+" ticksRemaining="+ticksRemaining);
 }

 /** Server-side: the real physics step's own position delta for the same tick, so a client-side
  * stall/catch-up pattern can be checked against whether the server body itself ever stalled.
  * Public: called from {@code mixin.VehicleMovementMixin}, a different package. */
 public static void logServerMove(UUID entityId, Point3D positionBefore, Point3D positionAfter, Point3D motionApplied) {
  if (!ENABLED) return;
  int ticksRemaining = consumeTick(entityId, false);
  if (ticksRemaining < 0) return;
  LOGGER.info("[DIV debugMotion] entity="+entityId+" side=server tickNanoTime="+System.nanoTime()
    +" positionBefore="+positionBefore
    +" positionAfter="+positionAfter+" motionApplied="+motionApplied+" ticksRemaining="+ticksRemaining);
 }

 /** Client-side, once per render frame while the ridden vehicle's own capture window is open (see
  * {@link #frameBudgetOpen} and the class doc for why this does not itself spend the tick budget):
  * the owning vehicle's own pose, the seat's own pose/camera-position inputs (never conflated with
  * the vehicle - review 58427), whether IV actually applied the computed camera, and the final
  * camera transform {@code adjustCamera} computed. Public: called from
  * {@code mixin.VehicleMotionCameraMixin}, a different package. */
 public static void logCameraFrame(UUID playerId, float partialTicks, boolean cameraApplied,
     UUID vehicleId, Point3D vehiclePrevPosition, Point3D vehiclePosition, Point3D vehiclePrevAngles, Point3D vehicleAngles,
     UUID seatId, Point3D seatPrevPosition, Point3D seatPosition,
     Point3D seatCameraPrevPosition, Point3D seatCameraPosition,
     Point3D finalCameraPosition, Point3D finalCameraAngles) {
  if (!ENABLED) return;
  LOGGER.info("[DIV debugMotion] side=client frame frameSeq="+frameSequence.getAndIncrement()+" frameNanoTime="+System.nanoTime()
    +" player="+playerId+" partialTicks="+partialTicks+" cameraApplied="+cameraApplied
    +" vehicle="+vehicleId+" vehicleTicksRemaining="+remainingClientTicks(vehicleId)
    +" vehiclePrevPosition="+vehiclePrevPosition+" vehiclePosition="+vehiclePosition
    +" vehiclePrevAngles="+vehiclePrevAngles+" vehicleAngles="+vehicleAngles
    +" seat="+seatId+" seatPrevPosition="+seatPrevPosition+" seatPosition="+seatPosition
    +" seatCameraPrevPosition="+seatCameraPrevPosition+" seatCameraPosition="+seatCameraPosition
    +" finalCameraPosition="+finalCameraPosition+" finalCameraAngles="+finalCameraAngles);
 }
}
