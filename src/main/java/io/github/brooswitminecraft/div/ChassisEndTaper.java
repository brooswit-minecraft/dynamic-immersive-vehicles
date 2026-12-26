package io.github.brooswitminecraft.div;
import java.util.List;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Tapered chassis ends, derived from a vehicle's own wheels and hull ({@link #derive}) unless its
 * {@code chassisEndTaper*} tuning fields say otherwise: the pure geometry/mass math behind splitting ONE chassis box into a shortened central box plus one
 * TILTED end box at the front and one at the rear, so the underside of each end rises toward
 * the bumper instead of ending in a vertical corner.
 *
 * <p><b>Why tilted boxes and not a real convex hull.</b> Sable 2.0.5 (the pinned physics
 * backend) exposes exactly one rigid-body shape to Java: {@code Rapier3D.createBox}, which
 * builds {@code SharedShape::cuboid(half_extents)} and nothing else (read directly from the
 * pinned {@code sable_rapier/src/main/rust/rapier/src/boxes.rs} at tag
 * {@code mc1.21.1-2.0.5-neoforge}). There is no convex-hull, compound or wedge entry point, and
 * one native body carries one collider. A slanted underside therefore has to be a separate box
 * whose pose is rotated about the vehicle's lateral (X) axis, joined to the central box by a
 * fixed joint with contacts between the pair disabled - the same fixed-joint mechanism the
 * shipped two-body chassis already uses. The tilted box's bottom face IS a real inclined plane
 * to Rapier's contact solver: a riser or edge that meets it gets a contact normal tilted back
 * by the taper angle (so pushing into it produces lift), not the horizontal normal a vertical
 * box face produces. This is not a raised box: the central underside stays exactly where it
 * was.
 *
 * <p><b>Geometry</b> (all in the TARGET box's own local frame: origin at its center, +X right,
 * +Y up, +Z forward - the same convention {@code PhysicsBridge.Body} uses). With target half
 * extents {@code (hx, hy, hz)}, full height {@code H = 2hy}, taper length {@code L} measured in
 * from each end and a rise {@code r} at that end:
 * <ul>
 *  <li>Central box: half extents {@code (hx, hy, hz - L)}, centered on the origin. Its center
 *  stays put, so every existing "box pose = chassis reference" assumption in
 *  {@code PhysicsBridge} still holds; only its length shrinks.</li>
 *  <li>Front end box: its bottom face runs from {@code (z = hz - L, y = -hy)} up to
 *  {@code (z = hz, y = -hy + r)}, i.e. angle {@code theta = atan(r / L)}. Its perpendicular
 *  thickness is {@code (H - r) / cos(theta)}, chosen so its top-front corner lands exactly on
 *  the target's top face, which also puts its own center at {@code y = 0}. It never leaves the
 *  original box's bounds (its front face leans back by the taper angle, so the very top of the
 *  bumper sits slightly behind the original corner; the bottom edge keeps the full length).</li>
 *  <li>Rear end box: the mirror image about {@code z = 0}, with its own rise.</li>
 * </ul>
 * A rise of {@code 0} gives an untilted end box (that end keeps its square corner).
 *
 * <p>The two ends may have their own lengths. The central box stays centered, so it is as long as
 * the longer end allows, and the space it then leaves before the shorter end is filled by one more
 * untilted box: the hull between the two tapers keeps its full height and has no gap.
 *
 * <p><b>Mass and center of mass.</b> The target's mass is preserved exactly: the two end boxes
 * (each with its filler box, if it has one) together get the tapered solid's end-segment share of it by volume, and that share is split
 * between front and rear so their first moments cancel. Every piece's center sits at
 * {@code y = 0} and the central box sits at the origin, so the assembly's center of mass is
 * exactly the target box's center - the place {@code PhysicsBridge} already assumes it is.
 * The assembly's rotational inertia is NOT preserved (the removed wedges change it slightly);
 * {@link #assemblyInertiaAboutCom} reports the real value so a receipt can show the change
 * instead of hiding it.
 *
 * <p><b>Underside raise</b> ({@code chassisEndTaperUndersideRaise}, optional, else worked out). A
 * between-axle crest can hold a low car on the middle of its underside, which no end taper
 * reaches. A raise {@code u} lifts the bottom of the WHOLE target (central box and both end
 * boxes) by {@code u} and, so every piece keeps its center at {@code y = 0} (and the assembly's
 * center of mass, every joint anchor and the "box pose = chassis reference" assumption all stay
 * exactly where they were), also brings the target's top down by {@code u}. In the two-body
 * chassis the target is the lower half, so that leaves a gap of {@code u} between the lower and
 * upper halves along the sides; the upper half, the wheels and the vehicle's looks are untouched.
 * The taper is then built on the shorter box, so each end still rises by its own rise. The ends
 * {@link #derive} works out are built on the target's own height instead ({@link Config#ownEnds}):
 * on a small, low car the shorter box leaves too little for a nose that clears a slab.
 */
public final class ChassisEndTaper {
 private ChassisEndTaper() {}

 /** Smallest central-box half length kept, in blocks. */
 public static final double MIN_CENTRAL_HALF_LENGTH = 0.05;
 /** A rise may use at most this fraction of the target box's height, so every end box keeps a
  * real thickness. */
 public static final double MAX_RISE_FRACTION = 0.9;
 /** Smallest mass any piece may carry, in kg - keeps the joint mass ratio sane. */
 public static final double MIN_PIECE_MASS_KG = 1.0;
 /** Front and rear end boxes must stay at least this far apart along Z, in blocks, because they
  * are not jointed to each other and would otherwise collide with each other. */
 public static final double MIN_END_BOX_GAP = 0.01;
 /** An underside raise may use at most this fraction of the target box's height (half of what is
  * left once the top comes down by the same amount). At a quarter an ordinary car whose axles are
  * 3.2 blocks apart still touched the edge at the top of a slab slope, and hung there when it came slowly. */
 public static final double MAX_UNDERSIDE_RAISE_FRACTION = 0.35;
 private static final double EPS = 1e-9;

 /** Resolved per-vehicle request. Lengths are measured in from each end; rises are at the
  * very ends. All in blocks (metres).
  * @param ownEnds the ends that rise start from the target box's own underside and keep its whole
  *         height, instead of starting from the raised underside on the lower box. A raise then takes
  *         nothing away from how high they can come. An end that stays square is raised either way. */
 public record Config(double frontLength, double rearLength, double frontRise, double rearRise, double undersideRaise, boolean ownEnds) {
  /** Both ends start from the raised underside. */
  public Config(double frontLength, double rearLength, double frontRise, double rearRise, double undersideRaise) { this(frontLength, rearLength, frontRise, rearRise, undersideRaise, false); }
  /** Both ends the same length. */
  public Config(double length, double frontRise, double rearRise, double undersideRaise) { this(length, length, frontRise, rearRise, undersideRaise); }
  /** No underside raise. */
  public Config(double length, double frontRise, double rearRise) { this(length, frontRise, rearRise, 0); }
  double longest() { return Math.max(frontLength, rearLength); }
  public Config {
   if (!(Double.isFinite(undersideRaise) && undersideRaise >= 0)) throw new IllegalArgumentException("chassisEndTaperUndersideRaise must be >= 0");
   for (double length : new double[]{frontLength, rearLength}) if (!(Double.isFinite(length) && length > 0)) throw new IllegalArgumentException("chassisEndTaperLength must be > 0");
   if (!(Double.isFinite(frontRise) && frontRise >= 0)) throw new IllegalArgumentException("chassisEndTaperFrontRise must be >= 0");
   if (!(Double.isFinite(rearRise) && rearRise >= 0)) throw new IllegalArgumentException("chassisEndTaperRearRise must be >= 0");
   if (frontRise == 0 && rearRise == 0 && undersideRaise == 0) throw new IllegalArgumentException("at least one chassisEndTaper rise must be > 0");
  }
 }

 /** Riser the derived ends must get over, in blocks: a slab, the step an ordinary block ramp is
  * made of. */
 public static final double DERIVED_STEP = 0.5;
 /** Slope the derived ends must clear past the wheel, rise over run: one slab per block. */
 public static final double DERIVED_SLOPE = 0.5;
 /** What the hull's ends come down when a wheel is driven into a slope, in blocks: a spring that
  * carries the standing vehicle is half pressed, and this is the other half at the default travel.
  * The nose meets the slope in that moment, before the vehicle has tipped up. */
 public static final double DERIVED_SPRING_GIVE = 0.15;
 /** The edge of a step this high meets the upright front of a derived end, or passes under it and
  * meets the tires, never the slope's own last part. In blocks. */
 public static final double DERIVED_WALL = 1;
 /** A derived rise uses at most this fraction of the target box's height. */
 public static final double DERIVED_MAX_RISE_FRACTION = 0.85;
 /** A derived taper is at most this fraction of the target box's half length. */
 public static final double DERIVED_MAX_LENGTH_FRACTION = 0.8;
 /** Less rise than this isn't worth two more bodies. */
 public static final double DERIVED_MIN_RISE = 0.05;
 /** Steepest derived underside, rise over run (about 56 degrees). Steeper is nearly a wall again. */
 public static final double DERIVED_MAX_STEEPNESS = 1.5;
 /** Wheels whose axles are this close along the vehicle, in blocks, stand on the same axle. */
 public static final double DERIVED_SAME_AXLE = 0.1;
 /** How far behind the front axle the front's slope begins at most, as a part of the wheelbase. Further
  * back its low end would itself come down on the slope's foot. */
 public static final double DERIVED_BACK = 0.25;
 /** How far below a step's edge the front's slope may be where the tire begins before it starts further
  * back, in blocks. Less than that the tires and springs take. */
 public static final double DERIVED_TOO_LOW = 0.1;
 /** The shortest box between two ends of unequal length when the front starts further back: a thinner
  * one would weigh next to nothing. */
 private static final double DERIVED_LEAST_FILLER = 0.1;
 /** Two ends whose lengths differ by less than this ratio get the shorter one's length. */
 public static final double DERIVED_SAME_LENGTH = 0.75;

 /**
  * The taper a vehicle needs so its wheels, not the square corner of its hull box, are what meets
  * a ramp. A pack draws one box around the whole body, bumper to bumper and as low as its lowest
  * point; the real car's nose curves up, the box's doesn't, so the box hits the first slab while
  * the front axle is still behind it and the car stops dead.
  *
  * <p>All positions in one frame, in blocks: the hull box's ends along Z and its underside, each
  * wheel's axle Z, lowest point and radius. At each end where the hull reaches past the last axle,
  * the underside at the very end has to clear a {@link #DERIVED_STEP} riser plus whatever a
  * {@link #DERIVED_SLOPE} slope climbs between the tire's own leading edge and the hull's end;
  * the rise is what the ground clearance leaves of that with the springs pressed
  * ({@link #DERIVED_SPRING_GIVE}), bounded by the box. An end that clears it
  * already stays square. Each end is worked out by itself and never starts past its own axle. The
  * hull between the axles only comes up where a crest would catch it ({@link #derivedRaise}).
  *
  * <p>When the axles are close together, like most trailers', the hull rests on them and on one of
  * its ends. That end keeps its square corner and only the other one is worked out. While a truck
  * holds such a trailer by its hook, the hull rests on the axles and the hook instead, so then both
  * ends are worked out: a square nose under the hook would lie on the road, take the weight off the
  * truck's rear wheels and stop both at the foot of a ramp.
  *
  * @param hookZ where the hook a truck holds this vehicle by is, {@code NaN} when nothing holds it.
  *         A hook between the axles carries neither end and changes nothing
  * @return {@code null} when nothing is needed, or when the axles are close together under the
  *         hull's middle and no hook holds it, where it may tip either way
  */
 public static Config derive(double hullRear, double hullFront, double hullBottom, double targetHeight,
   double[] axleZ, double[] wheelBottom, double[] radius, double hookZ) {
  double half = (hullFront - hullRear) / 2;
  if (axleZ.length < 2 || !(half > 0 && targetHeight > 0)) return null;
  double foremost = Double.NEGATIVE_INFINITY, rearmost = Double.POSITIVE_INFINITY;
  for (double z : axleZ) { foremost = Math.max(foremost, z); rearmost = Math.min(rearmost, z); }
  // Axles close together don't carry both ends. The hull's weight, taken at its middle, then leans on
  // the end away from them, as an uncoupled trailer does on its nose: that end has to stay as it is.
  // The other end only hangs behind the wheels and scrapes the ground when a truck pulls the nose
  // up a ramp, so it is worked out like any other. With the weight between the axles, neither is sure.
  // A hook ahead of or behind the axles carries that end instead.
  boolean carriesBoth = foremost - rearmost >= half / 2 || hookZ > foremost || hookZ < rearmost;
  double middle = (hullFront + hullRear) / 2;
  boolean restsOnFront = !carriesBoth && foremost < middle - DERIVED_SAME_AXLE, restsOnRear = !carriesBoth && rearmost > middle + DERIVED_SAME_AXLE;
  if (!carriesBoth && !restsOnFront && !restsOnRear) return null;
  double[] mirrored = new double[axleZ.length];
  for (int i = 0; i < mirrored.length; i++) mirrored[i] = -axleZ[i];
  String divtBack = System.getenv("DIVT_BACK"); // throwaway: which nose this drive has
  double room = (divtBack == null || divtBack.isEmpty() ? DERIVED_BACK : Double.parseDouble(divtBack)) * (foremost - rearmost);
  var front = restsOnFront ? null : derivedEnd(hullFront, foremost, hullBottom, targetHeight, half, room, axleZ, wheelBottom, radius);
  var rear = restsOnRear ? null : derivedEnd(-hullRear, -rearmost, hullBottom, targetHeight, half, room, mirrored, wheelBottom, radius);
  double raise = foremost - rearmost >= half / 2 ? derivedRaise(hullBottom, targetHeight, axleZ, wheelBottom) : 0;
  if (front == null && rear == null && !(raise > 0)) return null;
  double ground = Double.POSITIVE_INFINITY;
  for (double bottom : wheelBottom) ground = Math.min(ground, bottom);
  double clearance = hullBottom - ground;
  double frontLength = front != null ? front.length : rear != null ? rear.length : half / 4, rearLength = rear != null ? rear.length : frontLength;
  if (front != null && front.back > front.length) {
   // Best is a middle raised as a whole with two long, even slopes up from it. Only a hull with room
   // for that can do it and still end its nose above a step.
   var even = rear == null || !"1".equals(System.getenv("DIVT_EVEN")) ? null : longEvenEnds(front, rear, clearance, raise, targetHeight, half);
   if (even != null) return even;
   double longer = Math.abs(front.back - rearLength) >= DERIVED_LEAST_FILLER ? front.back
     : front.back <= rearLength ? rearLength : rearLength + DERIVED_LEAST_FILLER;
   var config = new Config(longer, rearLength, front.rise, rear != null ? rear.rise(rearLength, clearance) : 0, raise, raise > 0);
   // A short car may have no room for that: then its front starts at the axle after all.
   if (fits(config, targetHeight, half)) return config;
  }
  // Ends that are nearly as long share the shorter length: that saves a box and stays clear of both axles.
  if (Math.min(frontLength, rearLength) >= DERIVED_SAME_LENGTH * Math.max(frontLength, rearLength)) frontLength = rearLength = Math.min(frontLength, rearLength);
  double frontRise = front != null ? front.rise(frontLength, clearance) : 0, rearRise = rear != null ? rear.rise(rearLength, clearance) : 0;
  // A short, tall box may have no room for two ends that steep: less rise is still better than none.
  for (int tries = 0; tries < 5 && (frontRise > 0 || rearRise > 0 || raise > 0); tries++) {
   var config = new Config(frontLength, rearLength, frontRise, rearRise, raise, raise > 0);
   if (fits(config, targetHeight, half)) return config;
   frontRise = stoppedByAWall(.7 * frontRise, clearance); rearRise = stoppedByAWall(.7 * rearRise, clearance);
  }
  return null;
 }
 /** {@link #derive} for a vehicle that no truck holds. */
 public static Config derive(double hullRear, double hullFront, double hullBottom, double targetHeight,
   double[] axleZ, double[] wheelBottom, double[] radius) {
  return derive(hullRear, hullFront, hullBottom, targetHeight, axleZ, wheelBottom, radius, Double.NaN);
 }
 /** How far a flat underside comes down on the edge at the top of a {@link #DERIVED_SLOPE} slope for
  * each block between the axles: half the bend for each half of the way. */
 static final double DERIVED_CREST = Math.tan(Math.atan(DERIVED_SLOPE) / 2) / 2;
 /** What the underside keeps clear of that edge, in blocks, for the springs to give. */
 static final double DERIVED_CREST_GAP = .05;
 /**
  * How far the whole underside has to come up so that a crest passes under it. A low, long car else
  * comes to lie on the middle of its box with its driven wheels in the air, and stays there. A pack's
  * box is as low as the lowest thing on the car; the real one has a sill and an exhaust there, and
  * Immersive Vehicles by itself lets it over.
  *
  * <p>Measured at the longest stretch with no axle under it, from the wheels' own lowest points.
  * Wheels within {@link #DERIVED_SAME_AXLE} of each other stand on one axle, and every pair of a wheel
  * on one axle and a wheel on the next counts: with unequal or flat tires the pair that leaves the
  * least room decides, whatever order the pack lists the wheels in.
  * Zero for whatever clears that edge already, so for most vehicles nothing changes.
  */
 private static double derivedRaise(double hullBottom, double targetHeight, double[] axleZ, double[] wheelBottom) {
  Integer[] order = new Integer[axleZ.length];
  for (int i = 0; i < order.length; i++) order[i] = i;
  java.util.Arrays.sort(order, java.util.Comparator.comparingDouble(i -> axleZ[i]));
  double most = 0;
  // order[last..axle) is the axle before this one, order[axle..next) this one.
  for (int last = 0, axle = 0, next; axle < order.length; last = axle, axle = next) {
   next = axle + 1;
   while (next < order.length && axleZ[order[next]] - axleZ[order[axle]] <= DERIVED_SAME_AXLE) next++;
   for (int i = last; i < axle; i++) for (int j = axle; j < next; j++) {
    int a = order[i], b = order[j];
    double clearance = hullBottom - (wheelBottom[a] + wheelBottom[b]) / 2;
    most = Math.max(most, (axleZ[b] - axleZ[a]) * DERIVED_CREST + DERIVED_CREST_GAP - clearance);
   }
  }
  most = Math.min(most, MAX_UNDERSIDE_RAISE_FRACTION * targetHeight);
  return most >= DERIVED_MIN_RISE ? most : 0;
 }
 /** Two equally long slopes up from the raised middle, or {@code null} without the room for noses above a
  * step's edge. */
 private static Config longEvenEnds(End front, End rear, double clearance, double raise, double targetHeight, double half) {
  double length = Math.max(front.longest, rear.longest);
  for (double rise = Math.min(front.rise, rear.rise) - raise; clearance + raise + rise > DERIVED_STEP; rise -= .02) {
   var config = new Config(length, length, rise, rise, raise, false);
   if (rise <= DERIVED_MAX_STEEPNESS * length && fits(config, targetHeight, half)) return config;
  }
  return null;
 }
 private static boolean fits(Config config, double targetHeight, double half) {
  try { plan(new Vector3d(1, targetHeight / 2, half), 1e6, config); return true; } catch (IllegalArgumentException noRoom) { return false; }
 }
 /** What one end needs: {@code back} is how long its slope has to be when one from the axle would be too
  * low where the tire begins, otherwise 0. {@code longest} is as far back as it may begin at all. */
 private record End(double length, double rise, double back, double longest) {
  double rise(double length, double clearance) { return stoppedByAWall(Math.min(rise, DERIVED_MAX_STEEPNESS * length), clearance); }
 }
 /** The rise that leaves the edge of a {@link #DERIVED_WALL} to the upright front above the end of the
  * slope, or to the tires below it. Close to the end of the slope it would slide
  * up the slope's last part. */
 private static double stoppedByAWall(double rise, double clearance) {
  double under = DERIVED_WALL - clearance;
  return Math.abs(rise - under) < DERIVED_SPRING_GIVE ? Math.max(0, under - DERIVED_SPRING_GIVE) : rise;
 }
 /** What the end of the hull at {@code +hullEnd} needs, {@code null} for nothing. Every wheel on the
  * outermost axle counts, whatever order the pack lists them in, and the one that needs most
  * decides: with unequal or missing-height tires the hull still clears on both sides. */
 private static End derivedEnd(double hullEnd, double axle, double hullBottom, double targetHeight, double half, double room,
   double[] axleZ, double[] wheelBottom, double[] radius) {
  double overhang = hullEnd - axle, rise = 0;
  if (!(overhang > 0)) return null;
  // The taper starts at the axle at most, so the hull between the axles stays whole.
  double length = Math.min(overhang, DERIVED_MAX_LENGTH_FRACTION * half);
  double max = Math.min(DERIVED_MAX_RISE_FRACTION * targetHeight, DERIVED_MAX_STEEPNESS * length);
  for (int i = 0; i < axleZ.length; i++) if (axle - axleZ[i] <= DERIVED_SAME_AXLE)
   rise = Math.max(rise, DERIVED_STEP + DERIVED_SPRING_GIVE + Math.max(0, hullEnd - axleZ[i] - radius[i]) * DERIVED_SLOPE - (hullBottom - wheelBottom[i]));
  rise = Math.min(rise, max);
  double ground = Double.POSITIVE_INFINITY;
  for (int i = 0; i < axleZ.length; i++) if (axle - axleZ[i] <= DERIVED_SAME_AXLE) ground = Math.min(ground, wheelBottom[i]);
  rise = stoppedByAWall(rise, hullBottom - ground);
  if (!(rise >= DERIVED_MIN_RISE)) return null;
  // On a low car a slope from the axle to a nose that can't come up far is still low where the tire
  // begins, and the hull meets a step before the tire does. Then the slope has to begin further back.
  double back = 0, longest = Math.min(overhang + room, DERIVED_MAX_LENGTH_FRACTION * half);
  if (longest > length) for (int i = 0; i < axleZ.length; i++) if (axle - axleZ[i] <= DERIVED_SAME_AXLE) {
   double past = hullEnd - axleZ[i] - radius[i], under = DERIVED_STEP - (hullBottom - wheelBottom[i]);
   if (past > 0 && under - Math.max(0, rise * (1 - past / length)) > DERIVED_TOO_LOW)
    back = Math.max(back, under < rise ? Math.min(longest, past / (1 - under / rise)) : longest);
  }
  return new End(length, rise, back, Math.max(length, longest));
 }
 /**
  * What a vehicle's derived ends were worked out from, apart from its hull: they only need working out
  * again when this changes. {@code hookZ} is the place {@link #derive} takes, so a trailer hooked up
  * by another of its hooks has another source, also when it was never seen uncoupled in between.
  */
 record Source(List<?> wheels, double hookZ) {}
 /** Whether two requests (either may be {@code null}) differ enough to rebuild a body for. */
 static boolean differs(Config a, Config b) {
  if (a == null || b == null) return a != b;
  double tolerance = DERIVED_MIN_RISE;
  return Math.abs(a.frontLength - b.frontLength) > tolerance || Math.abs(a.rearLength - b.rearLength) > tolerance || Math.abs(a.frontRise - b.frontRise) > tolerance
    || Math.abs(a.rearRise - b.rearRise) > tolerance || Math.abs(a.undersideRaise - b.undersideRaise) > tolerance;
 }

 /** One end box. {@code localCenter}/{@code localRotation} are relative to the target box;
  * {@code angleRadians} is the taper angle (positive = underside rises toward that end). */
 public record Piece(String label, Vector3d localCenter, Quaterniond localRotation, Vector3d halfExtents,
   double massKg, double rise, double angleRadians) {
  /** The four corners of this box's BOTTOM face in the target frame - the taper surface itself. */
  public Vector3d[] bottomFaceCorners() {
   Vector3d[] out = new Vector3d[4];
   for (int i = 0; i < 4; i++) {
    double sx = (i & 1) == 0 ? -1 : 1, sz = (i & 2) == 0 ? -1 : 1;
    out[i] = toTarget(new Vector3d(sx * halfExtents.x, -halfExtents.y, sz * halfExtents.z));
   }
   return out;
  }
  /** All eight corners in the target frame. */
  public Vector3d[] corners() {
   Vector3d[] out = new Vector3d[8];
   for (int i = 0; i < 8; i++) {
    double sx = (i & 1) == 0 ? -1 : 1, sy = (i & 2) == 0 ? -1 : 1, sz = (i & 4) == 0 ? -1 : 1;
    out[i] = toTarget(new Vector3d(sx * halfExtents.x, sy * halfExtents.y, sz * halfExtents.z));
   }
   return out;
  }
  /** Maps a point in this piece's own local frame into the target frame. */
  public Vector3d toTarget(Vector3d pieceLocal) { return localRotation.transform(new Vector3d(pieceLocal)).add(localCenter); }
 }

 /** The full split of one target box. */
 public record Plan(Config config, Vector3d targetHalfExtents, double targetMassKg,
   Vector3d centralHalfExtents, double centralMassKg, Piece front, Piece rear, Piece filler) {
  /** {@code filler} is null when both ends are the same length. */
  public List<Piece> pieces() { return filler == null ? List.of(front, rear) : List.of(front, rear, filler); }
  /** The end box the filler touches: the two overlap a little, so they must not push each other. */
  public Piece besideFiller() { return filler == null ? null : filler.localCenter().z > 0 ? front : rear; }
 }

 /**
  * Splits a target box. Throws {@link IllegalArgumentException} with a plain reason if this
  * config cannot be honored for this box (taper longer than the box, rise taller than the box,
  * end boxes that would touch each other, a piece too light) - callers fall back to the plain,
  * untapered box in that case.
  */
 public static Plan plan(Vector3dc targetHalfExtents, double targetMassKg, Config config) {
  double hx = targetHalfExtents.x(), hz = targetHalfExtents.z();
  double targetHy = targetHalfExtents.y();
  if (!(hx > 0 && targetHy > 0 && hz > 0) || !Double.isFinite(hx + targetHy + hz)) throw new IllegalArgumentException("target box must have finite positive half extents");
  double raise = config.undersideRaise();
  if (raise > MAX_UNDERSIDE_RAISE_FRACTION * 2 * targetHy) throw new IllegalArgumentException("chassisEndTaperUndersideRaise " + raise + " exceeds " + MAX_UNDERSIDE_RAISE_FRACTION + " of the box height " + (2 * targetHy));
  // Bottom up by the raise, top down by the same amount: every piece keeps its center at y = 0.
  double hy = targetHy - raise;
  if (!(Double.isFinite(targetMassKg) && targetMassKg > 0)) throw new IllegalArgumentException("target mass must be > 0");
  double length = config.longest(), frontLength = config.frontLength(), rearLength = config.rearLength();
  double centralHalf = hz - length;
  if (centralHalf < MIN_CENTRAL_HALF_LENGTH) throw new IllegalArgumentException("chassisEndTaperLength " + length + " leaves a central box shorter than " + (2 * MIN_CENTRAL_HALF_LENGTH) + " (box half length " + hz + ")");
  double height = 2 * hy;
  double frontHy = config.ownEnds() && config.frontRise() > 0 ? targetHy : hy, rearHy = config.ownEnds() && config.rearRise() > 0 ? targetHy : hy;
  for (double[] end : new double[][]{{config.frontRise(), 2 * frontHy}, {config.rearRise(), 2 * rearHy}})
   if (end[0] > MAX_RISE_FRACTION * end[1]) throw new IllegalArgumentException("chassisEndTaper rise " + end[0] + " exceeds " + MAX_RISE_FRACTION + " of the box height " + end[1]);

  PieceGeometry front = endGeometry(hx, frontHy, hz, frontLength, config.frontRise(), +1);
  PieceGeometry rear = endGeometry(hx, rearHy, hz, rearLength, config.rearRise(), -1);
  if (!(front.center.z > EPS && rear.center.z < -EPS)) throw new IllegalArgumentException("end boxes do not sit on their own side of the center");
  double fillerLength = Math.abs(frontLength - rearLength);
  int fillerSide = fillerLength < EPS ? 0 : frontLength < rearLength ? 1 : -1;
  double fillerZ = fillerSide * (centralHalf + fillerLength / 2);
  double frontMinZ = Math.min(minZ(front), fillerSide > 0 ? centralHalf : hz), rearMaxZ = Math.max(maxZ(rear), fillerSide < 0 ? -centralHalf : -hz);
  if (frontMinZ - rearMaxZ < MIN_END_BOX_GAP) throw new IllegalArgumentException("front and rear end boxes would overlap (gap " + (frontMinZ - rearMaxZ) + ")");

  // Tapered-solid volume shares (per unit width, the width cancels): central segment is a
  // full-height slab; each end segment is the full-height slab minus its removed wedge.
  double centralVolume = 2 * centralHalf * height;
  double frontVolume = frontLength * 2 * frontHy - frontLength * config.frontRise() / 2;
  double rearVolume = rearLength * 2 * rearHy - rearLength * config.rearRise() / 2;
  double fillerVolume = fillerLength * height, ends = frontVolume + rearVolume + fillerVolume;
  double endShare = targetMassKg * ends / (centralVolume + ends);
  // The filler and the end box beside it balance the other end together.
  double withFront = fillerSide > 0 ? fillerVolume : 0, withRear = fillerSide < 0 ? fillerVolume : 0;
  double zf = (front.center.z * frontVolume + fillerZ * withFront) / (frontVolume + withFront);
  double zr = -(rear.center.z * rearVolume + fillerZ * withRear) / (rearVolume + withRear); // both > 0
  double frontGroup = endShare * zr / (zf + zr);
  double rearGroup = endShare * zf / (zf + zr);
  double frontMass = frontGroup * frontVolume / (frontVolume + withFront), rearMass = rearGroup * rearVolume / (rearVolume + withRear);
  double fillerMass = frontGroup - frontMass + (rearGroup - rearMass);
  double centralMass = targetMassKg - frontGroup - rearGroup;
  if (frontMass < MIN_PIECE_MASS_KG || rearMass < MIN_PIECE_MASS_KG || centralMass < MIN_PIECE_MASS_KG || fillerSide != 0 && fillerMass < MIN_PIECE_MASS_KG)
   throw new IllegalArgumentException("a taper piece would weigh under " + MIN_PIECE_MASS_KG + " kg");

  return new Plan(config, new Vector3d(targetHalfExtents), targetMassKg,
    new Vector3d(hx, hy, centralHalf), centralMass,
    new Piece("front", front.center, front.rotation, front.half, frontMass, config.frontRise(), front.angle),
    new Piece("rear", rear.center, rear.rotation, rear.half, rearMass, config.rearRise(), rear.angle),
    fillerSide == 0 ? null : new Piece("filler", new Vector3d(0, 0, fillerZ), new Quaterniond(), new Vector3d(hx, hy, fillerLength / 2), fillerMass, 0, 0));
 }

 private record PieceGeometry(Vector3d center, Quaterniond rotation, Vector3d half, double angle) {}

 /**
  * {@code side} = +1 for the front (+Z) end, -1 for the rear. Works in the front frame and
  * mirrors Z for the rear, so both ends are built by the same formula.
  */
 private static PieceGeometry endGeometry(double hx, double hy, double hz, double length, double rise, int side) {
  double height = 2 * hy;
  double theta = Math.atan2(rise, length);
  double cos = Math.cos(theta), sin = Math.sin(theta);
  double bottomLength = Math.hypot(length, rise);
  double thickness = (height - rise) / cos;
  // Front frame: bottom face from P0=(z0,-hy) to P1=(hz,-hy+rise); up normal n=(-sin, cos) in (z,y).
  double z0 = hz - length;
  double midZ = (z0 + hz) / 2, midY = -hy + rise / 2;
  double centerZ = midZ - thickness / 2 * sin;
  double centerY = midY + thickness / 2 * cos; // == 0 by construction
  // Rotating +Z onto (y=sin, z=cos) is a rotation about +X by -theta; the rear mirrors that.
  Quaterniond rotation = new Quaterniond().rotateX(-side * theta);
  return new PieceGeometry(new Vector3d(0, centerY, side * centerZ), rotation,
    new Vector3d(hx, thickness / 2, bottomLength / 2), side * theta);
 }

 private static double minZ(PieceGeometry g) { return extremeZ(g, true); }
 private static double maxZ(PieceGeometry g) { return extremeZ(g, false); }
 private static double extremeZ(PieceGeometry g, boolean min) {
  double best = min ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
  for (int i = 0; i < 8; i++) {
   double sx = (i & 1) == 0 ? -1 : 1, sy = (i & 2) == 0 ? -1 : 1, sz = (i & 4) == 0 ? -1 : 1;
   double z = g.rotation.transform(new Vector3d(sx * g.half.x, sy * g.half.y, sz * g.half.z)).z + g.center.z;
   best = min ? Math.min(best, z) : Math.max(best, z);
  }
  return best;
 }

 /** Mass-weighted center of the whole assembly, in the target frame (should be ~0). */
 public static Vector3d assemblyCom(Plan plan) {
  Vector3d sum = new Vector3d(); // central box sits at the origin
  double mass = plan.centralMassKg();
  for (Piece p : plan.pieces()) { sum.fma(p.massKg(), p.localCenter()); mass += p.massKg(); }
  return sum.div(mass);
 }

 public static double assemblyMass(Plan plan) {
  double mass = plan.centralMassKg();
  for (Piece p : plan.pieces()) mass += p.massKg();
  return mass;
 }

 /** Solid-box inertia tensor about its own center, in its own frame. */
 public static Matrix3d solidBoxInertia(double mass, Vector3dc half) {
  double x2 = half.x() * half.x(), y2 = half.y() * half.y(), z2 = half.z() * half.z();
  return new Matrix3d().zero().m00(mass / 3 * (y2 + z2)).m11(mass / 3 * (x2 + z2)).m22(mass / 3 * (x2 + y2));
 }

 /** The assembly's real inertia tensor about its center of mass, in the target frame. */
 public static Matrix3d assemblyInertiaAboutCom(Plan plan) {
  Vector3d com = assemblyCom(plan);
  Matrix3d total = parallelAxis(solidBoxInertia(plan.centralMassKg(), plan.centralHalfExtents()), plan.centralMassKg(), new Vector3d().sub(com));
  for (Piece p : plan.pieces()) {
   Matrix3d rot = new Matrix3d().set(p.localRotation());
   Matrix3d local = solidBoxInertia(p.massKg(), p.halfExtents());
   Matrix3d rotated = new Matrix3d(rot).mul(local).mul(new Matrix3d(rot).transpose());
   total.add(parallelAxis(rotated, p.massKg(), new Vector3d(p.localCenter()).sub(com)));
  }
  return total;
 }

 private static Matrix3d parallelAxis(Matrix3d inertia, double mass, Vector3d r) {
  double rr = r.lengthSquared();
  Matrix3d shift = new Matrix3d(
    mass * (rr - r.x * r.x), -mass * r.x * r.y, -mass * r.x * r.z,
    -mass * r.y * r.x, mass * (rr - r.y * r.y), -mass * r.y * r.z,
    -mass * r.z * r.x, -mass * r.z * r.y, mass * (rr - r.z * r.z));
  return new Matrix3d(inertia).add(shift);
 }

 /**
  * The joint frames that hold an end box where {@link Plan} put it: on the target (first) body,
  * anchor at the piece's center with the piece's relative rotation; on the piece (second)
  * body, anchor at its own center with identity rotation. Rapier's fixed joint drives the two
  * frames to coincide in world space, which at construction they already do.
  */
 public record JointFrames(Vector3d anchorOnTarget, Quaterniond orientationOnTarget, Vector3d anchorOnPiece, Quaterniond orientationOnPiece) {}

 public static JointFrames jointFrames(Piece piece) {
  return new JointFrames(new Vector3d(piece.localCenter()), new Quaterniond(piece.localRotation()), new Vector3d(), new Quaterniond());
 }

 /** World pose of a piece, given the target box's world position/orientation. */
 public static Vector3d pieceWorldPosition(Vector3dc targetWorldPosition, Quaterniond targetWorldOrientation, Piece piece) {
  return targetWorldOrientation.transform(new Vector3d(piece.localCenter())).add(targetWorldPosition);
 }
 public static Quaterniond pieceWorldOrientation(Quaterniond targetWorldOrientation, Piece piece) {
  return new Quaterniond(targetWorldOrientation).mul(piece.localRotation());
 }

 /** One-line, log-friendly summary for receipts. */
 public static String describe(Plan plan) {
  Matrix3d original = solidBoxInertia(plan.targetMassKg(), plan.targetHalfExtents());
  Matrix3d tapered = assemblyInertiaAboutCom(plan);
  Vector3d com = assemblyCom(plan);
  return "frontLength=" + plan.config().frontLength() + " rearLength=" + plan.config().rearLength()
    + " frontRise=" + plan.config().frontRise() + " frontAngleDeg=" + Math.toDegrees(plan.front().angleRadians())
    + " rearRise=" + plan.config().rearRise() + " rearAngleDeg=" + Math.toDegrees(-plan.rear().angleRadians())
    + " undersideRaise=" + plan.config().undersideRaise()
    + " centralHalfExtents=" + fmt(plan.centralHalfExtents()) + " centralMassKg=" + plan.centralMassKg()
    + " frontMassKg=" + plan.front().massKg() + " rearMassKg=" + plan.rear().massKg() + (plan.filler() == null ? "" : " fillerMassKg=" + plan.filler().massKg())
    + " totalMassKg=" + assemblyMass(plan) + " (target " + plan.targetMassKg() + ")"
    + " comOffsetFromTargetCenter=" + fmt(com)
    + " inertiaDiag(pitch,yaw,roll) tapered=(" + tapered.m00() + "," + tapered.m11() + "," + tapered.m22() + ")"
    + " plainBox=(" + original.m00() + "," + original.m11() + "," + original.m22() + ")";
 }

 /** Where the assembly's underside sits below the target center: the target's own bottom raised by
  * the underside raise. */
 public static double undersideY(Plan plan) { return -plan.centralHalfExtents().y(); }

 private static String fmt(Vector3dc v) { return "(" + v.x() + "," + v.y() + "," + v.z() + ")"; }
}
