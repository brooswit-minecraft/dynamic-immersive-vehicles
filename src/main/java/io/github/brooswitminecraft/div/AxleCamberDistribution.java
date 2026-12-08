package io.github.brooswitminecraft.div;
/**
 * MINECRAFT-507: per-wheel lateral-grip multiplier derived from a configured STATIC camber angle
 * (degrees), for the geometric front/rear axle group - the same {@code z} grouping
 * {@link BrakeBiasDistribution}/{@link DriveBiasDistribution}/{@link AxleToeDistribution}/
 * {@link AxleSuspensionDistribution} already use for their own front/rear axle split (see
 * {@link BrakeBiasDistribution}'s own doc for the full "max z within {@link #AXLE_EPSILON} is the
 * front axle, every other wheel is rear" reasoning, mirrored verbatim here).
 *
 * <p><b>This is NOT a dynamic camber model.</b> Real camber gain/loss under suspension travel,
 * body roll, or load transfer is not modeled at all - this returns one fixed multiplier per axle,
 * for the whole tick, independent of compression/roll/load. It is also NOT a visual change - no
 * wheel mesh is ever leaned to reflect this value; it is a pure grip-math input, the same scope
 * {@link AxleToeDistribution} already keeps for its own purely-geometric steering offset. And
 * unlike toe (which mirrors left/right by anchor sign), a given axle's camber multiplier is
 * applied UNIFORMLY to every wheel on that axle regardless of which side it sits on - a simplified
 * "both sides lose the same fraction of lateral grip" model, not an asymmetric camber-gain
 * simulation where the outside wheel (more negative effective camber under roll) and inside wheel
 * behave differently. Anyone who needs a dynamic, load/roll-aware camber-gain curve, or a leaning
 * wheel render, needs a different, larger feature - this ticket's own scope is explicitly limited
 * to a static, uniform, per-axle trim.
 *
 * <p><b>Grip math.</b> A tire's lateral grip falls off as the contact patch is increasingly
 * angled away from flat-on-the-road - approximated here, same as a simplified real-world
 * camber-thrust falloff, by {@code cos(radians(camberDegrees))}: 0 degrees (no camber) is the
 * exact 1.0 no-op, and either sign of camber (positive/negative - this class does not take a
 * position on which sign means "leaning in" vs "leaning out", that convention is left entirely to
 * the operator/pack author, same as {@link AxleToeDistribution} leaves sign convention to
 * {@code toeFrontDegrees}/{@code toeRearDegrees}) reduces grip by the same amount at the same
 * magnitude. The result composes MULTIPLICATIVELY with the existing
 * {@code lateralGripMultiplier}/{@code tireLateralGripRatio} pipeline ({@code PhysicsBridge}'s own
 * per-wheel lateral grip ratio, consumed by {@code MultiContactFrictionSolver.solveFriction}) -
 * this is a second multiplier feeding the SAME grip budget, never a second independent friction
 * system.
 *
 * <p><b>Unconfigured axle is a true no-op, not inheritance.</b> Unlike
 * {@link AxleSuspensionDistribution} (where an unconfigured axle INHERITS a vehicle-wide base
 * value), there is no vehicle-wide camber concept to inherit from - an axle with no configured
 * {@code camberFrontDegrees}/{@code camberRearDegrees} simply gets the multiplier 1.0 (no grip
 * change at all), the same "unconfigured means untouched, not re-defaulted" shape
 * {@link AxleToeDistribution} already uses for its own zero-offset default.
 *
 * <p><b>Ambiguous axle-layout fallback.</b> When every wheel shares the same {@code z} (no
 * distinguishable rear axle - a single-axle/side-by-side-only layout, or a lone wheel), every
 * wheel gets the multiplier 1.0 regardless of configured camber - there is no well-defined "which
 * axle is this" question to answer, so applying either configured value to the one axle that
 * exists would be fabricating a distinction that isn't there, the exact same shape
 * {@link AxleToeDistribution}'s own ambiguous-layout fallback (and {@link BrakeBiasDistribution}'s
 * own rear-count-zero fallback) already use.
 */
public final class AxleCamberDistribution {
 private AxleCamberDistribution() {}
 /** Same tolerance and reasoning as {@link BrakeBiasDistribution#AXLE_EPSILON}. */
 static final double AXLE_EPSILON = 1e-6;
 /** One resolved lateral-grip multiplier per wheel, always finite and (for any
  * {@code camberFrontDegrees}/{@code camberRearDegrees} already accepted by
  * {@code Overrides.Tuning#validate}'s {@code -10..10} bound) strictly within {@code
  * [cos(radians(10)), 1.0]}, i.e. always strictly positive. {@code z[i]} is wheel {@code i}'s own
  * longitudinal anchor position (same frame {@code PhysicsBridge} already computes as {@code
  * loadShareZ}). {@code camberFrontDegrees}/{@code camberRearDegrees} are the resolved
  * {@code Overrides.Tuning} fields - {@code null} means "that axle's camber is unconfigured" (an
  * exact 1.0 no-op multiplier for that axle alone, not a layout fallback). */
 public static double[] gripMultipliers(double[] z, Double camberFrontDegrees, Double camberRearDegrees) {
  int n = z.length;
  double[] noOp = new double[n];
  java.util.Arrays.fill(noOp, 1.0);
  if (n == 0) return new double[0];
  if (camberFrontDegrees == null && camberRearDegrees == null) return noOp;
  double maxZ = Double.NEGATIVE_INFINITY;
  for (double v : z) maxZ = Math.max(maxZ, v);
  boolean[] isFront = new boolean[n];
  int frontCount = 0;
  for (int i = 0; i < n; i++) {
   isFront[i] = z[i] >= maxZ - AXLE_EPSILON;
   if (isFront[i]) frontCount++;
  }
  int rearCount = n - frontCount;
  if (rearCount == 0) return noOp; // no distinguishable rear axle - ambiguous layout, no camber applied
  double frontMultiplier = camberFrontDegrees != null ? Math.cos(Math.toRadians(camberFrontDegrees)) : 1.0;
  double rearMultiplier = camberRearDegrees != null ? Math.cos(Math.toRadians(camberRearDegrees)) : 1.0;
  double[] result = new double[n];
  for (int i = 0; i < n; i++) result[i] = isFront[i] ? frontMultiplier : rearMultiplier;
  return result;
 }
}
