package io.github.brooswitminecraft.divqa;

/**
 * The decisions behind {@code /divqa drive}, as plain Java so they can be unit tested without
 * Immersive Vehicles or Minecraft on the classpath. {@link QaDriver} reads the vehicle, feeds the
 * readings in here and carries out what comes back through IV's own variables.
 *
 * <p>One session is one fixed throttle hold, forward or in reverse: it holds for {@code ticks}
 * server ticks, then stops. It stops early if the driver gets out, the engine stops, the driver
 * brakes, the gear leaves the drive's direction, or (when a distance limit is set) the car has moved
 * that far in a straight line from where the drive started. Once stopped it
 * waits for the car to come to rest (or gives up after {@link #SETTLE_LIMIT} ticks) so the log can
 * record where it ended.
 */
final class DriveSession {
 static final double DEFAULT_THROTTLE = 0.3;
 static final int DEFAULT_TICKS = 100;
 static final int MAX_TICKS = 400;
 /** Ticks to wait after the stop for the car to come to rest before logging the end pose anyway. */
 static final int SETTLE_LIMIT = 200;
 /** Speed in blocks per tick under which the car counts as stopped. */
 static final double REST_SPEED = 0.01;
 /** Range of the optional distance limit, in blocks; 0 means no limit. */
 static final double MIN_DISTANCE = 0.5;
 static final double MAX_DISTANCE = 256;

 /** Which way the drive goes; {@link #sign} is the sign IV's gear must have while it holds. */
 enum Direction {
  FORWARD(1, "first"), REVERSE(-1, "reverse");
  final int sign;
  final String gearName;
  Direction(int sign, String gearName) { this.sign = sign; this.gearName = gearName; }
 }

 /**
  * One tick's readings of the vehicle and its driver. {@code gearSign} is the sign of every engine's
  * gear when they agree, 0 otherwise. {@code distance} is the straight-line distance in blocks from
  * where the drive started.
  */
 record Reading(boolean driverSeated, boolean engineRunning, boolean brakeOn, boolean parkingBrakeOn, double speed,
   int gearSign, double distance) {}

 enum Action {
  /** Keep the throttle at the session's value. */
  HOLD,
  /** Set the throttle to 0 and apply the brake; {@link Step#reason} says why. */
  STOP,
  /** Stopped; waiting for the car to come to rest. Do nothing. */
  SETTLE,
  /** At rest (or gave up waiting): log the end pose. {@link Step#reason} is "rest" or "timeout". */
  FINISHED,
  /** The session is over. Do nothing. */
  NONE
 }

 record Step(Action action, String reason, int heldTicks) {}

 private enum Phase { HOLDING, SETTLING, DONE }

 final Direction direction;
 final double throttle;
 final int ticks;
 /** Straight-line distance in blocks at which the hold stops; 0 for no limit. */
 final double maxDistance;
 private Phase phase = Phase.HOLDING;
 private int held;
 private int settled;

 private DriveSession(Direction direction, double throttle, int ticks, double maxDistance) {
  this.direction = direction;
  this.throttle = throttle;
  this.ticks = ticks;
  this.maxDistance = maxDistance;
 }

 /** A forward drive with no distance limit, as {@code /divqa drive [throttle] [ticks]}. */
 static DriveSession of(double throttle, int ticks) {
  return of(Direction.FORWARD, throttle, ticks, 0);
 }

 /**
  * Null when the values are out of range: throttle must be in (0, 1], ticks in [1, MAX_TICKS], and
  * maxDistance either 0 (no limit) or in [MIN_DISTANCE, MAX_DISTANCE].
  */
 static DriveSession of(Direction direction, double throttle, int ticks, double maxDistance) {
  if (direction == null || !(throttle > 0 && throttle <= 1) || ticks < 1 || ticks > MAX_TICKS) return null;
  if (!(maxDistance == 0 || (maxDistance >= MIN_DISTANCE && maxDistance <= MAX_DISTANCE))) return null;
  return new DriveSession(direction, throttle, ticks, maxDistance);
 }

 int heldTicks() { return held; }
 boolean holding() { return phase == Phase.HOLDING; }
 boolean over() { return phase == Phase.DONE; }

 /** Ends the hold early ({@code /divqa stop}); the session then settles like any other stop. */
 void forceStop() {
  if (phase == Phase.HOLDING) phase = Phase.SETTLING;
 }

 /** Call once per server tick while the session exists. */
 Step step(Reading r) {
  switch (phase) {
   case HOLDING -> {
    String reason = !r.driverSeated() ? "dismount"
      : !r.engineRunning() ? "engine"
      : (r.brakeOn() || r.parkingBrakeOn()) ? "brake"
      : r.gearSign() != direction.sign ? "gear"
      : (maxDistance > 0 && r.distance() >= maxDistance) ? "distance"
      : held >= ticks ? "interval"
      : null;
    if (reason != null) {
     phase = Phase.SETTLING;
     return new Step(Action.STOP, reason, held);
    }
    held++;
    return new Step(Action.HOLD, null, held);
   }
   case SETTLING -> {
    settled++;
    if (Math.abs(r.speed()) < REST_SPEED) {
     phase = Phase.DONE;
     return new Step(Action.FINISHED, "rest", held);
    }
    if (settled >= SETTLE_LIMIT) {
     phase = Phase.DONE;
     return new Step(Action.FINISHED, "timeout", held);
    }
    return new Step(Action.SETTLE, null, held);
   }
   default -> {
    return new Step(Action.NONE, null, held);
   }
  }
 }

 /** What the vehicle looks like when {@code /divqa drive} or {@code /divqa reverse} is run. */
 record Precheck(boolean inControllerSeat, int engines, boolean allEnginesRunning, double lowestGear,
   boolean parkingBrakeOn, boolean brakeOn, boolean sessionActive) {}

 /**
  * Null when a forward drive can start, otherwise the reason it can't, worded for the person in the
  * seat. A neutral gear is fine: the drive shifts into first itself.
  */
 static String refusal(Precheck p) {
  return refusal(p, Direction.FORWARD);
 }

 /**
  * Null when a drive in {@code direction} can start, otherwise the reason it can't. A forward drive
  * keeps its original rule: from neutral or a forward gear only. A reverse drive starts from neutral,
  * reverse, or a forward gear (it shifts down through neutral with IV's own shifts, which refuse
  * while the car is still moving forward).
  */
 static String refusal(Precheck p, Direction direction) {
  String common = commonRefusal(p);
  if (common != null || direction == Direction.REVERSE) return common;
  if (p.lowestGear() < 0) return "The car is in reverse. Run /divqa neutral, then /divqa drive again.";
  return null;
 }

 private static String commonRefusal(Precheck p) {
  if (p.sessionActive()) return "A drive is already running. /divqa stop ends it.";
  if (!p.inControllerSeat()) return "Sit in the vehicle's driver seat first (the one that shows the gauges).";
  if (p.engines() == 0) return "This vehicle has no engine.";
  if (!p.allEnginesRunning()) return "The engine isn't running. Run /divqa start, wait for \"Engine running\", then run the drive again.";
  if (p.parkingBrakeOn()) return "The parking brake is on. Run /divqa start (it releases it the way IV's autostart does), then try again.";
  if (p.brakeOn()) return "The brake is on. With IV's simpleThrottle setting on (its default), IV holds the brake whenever the car"
    + " is stopped and W is up. In the test client, set controlSettings.simpleThrottle to false in config/mtsconfigclient.json,"
    + " restart the client, then try again.";
  return null;
 }
}
