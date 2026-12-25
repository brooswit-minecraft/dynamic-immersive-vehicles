package io.github.brooswitminecraft.div;
/**
 * MINECRAFT-506: per-wheel STATIC load share, derived from each wheel's horizontal anchor
 * position relative to the chassis's own center/COM reference (exactly the same {@code x,z}
 * {@link PhysicsBridge} already computes for every wheel's suspension anchor - no new input, no
 * per-vehicle-ID table). This is the missing piece behind the uniform {@code mass/wheelCount}
 * calibration {@link PhysicsBridge#suspensionSpring}/{@link PhysicsBridge#suspensionDamper} used
 * for every wheel: a real vehicle rarely carries its weight evenly across every wheel (an
 * engine-forward sedan's front axle, a rear-heavy truck's rear axle), and {@link PhysicsBridge}
 * already supports arbitrary wheel counts/placements that a flat {@code 1/wheelCount} split
 * cannot represent honestly.
 *
 * <p><b>The model (ordinary statics, not a per-car table).</b> Treat the chassis as a rigid plank
 * resting on {@code n} vertical springs of EQUAL rate, one per wheel, at that wheel's own
 * {@code (x,z)} anchor relative to the chassis COM. At equilibrium the plank may carry a small
 * pitch/roll tilt so that (1) the springs' combined force equals the total weight and (2) the
 * combined moment about the COM is exactly zero on both horizontal axes - the same "sum of
 * moments about COM = 0, sum of vertical reactions = total weight" statics the ticket's own
 * inventory names. For equal-rate springs the per-wheel reaction is an affine function of its own
 * position, {@code F_i = a + b*z_i + c*x_i}; solving the resulting 3x3 linear system for
 * {@code (a,b,c)} against unit total weight gives each wheel's SHARE directly (shares are linear
 * in the total weight, so solving at weight=1 is exactly the per-wheel fraction of whatever the
 * real total weight actually is).
 *
 * <p>This is a genuine 2D (longitudinal AND lateral) statics solve, not a 1D front/rear-only
 * approximation oversold as more than it is - it is still a SIMPLIFICATION of a real suspension
 * (real springs are rarely exactly equal-rate, and a real chassis is not a perfectly rigid plank),
 * but it is geometrically honest: it reduces to EXACTLY {@code 1/n} for the common symmetric case
 * (every wheel mirrored about the COM on both axes - see {@link #shares} test coverage), and
 * shifts load toward whichever wheel/axle sits closer to the COM for an asymmetric layout, which
 * matches real vehicle behavior (the corner nearer the center of mass carries more of the static
 * load, the corner farther away carries less).
 *
 * <p><b>Bounded validation (no NaN/negative/zero/divide-by-zero on degenerate geometry).</b> Zero
 * wheels returns an empty array; one wheel always returns {@code [1.0]}; all wheels at the same
 * point fall back to the even {@code 1/n} split. Wheels that all stand on ONE line (a bike, or any
 * two wheels) leave the 3x3 matrix singular, but only its cross-line half: along the line the same
 * statics still has one answer, so {@link #lineShares} solves that instead of falling back. A bike
 * with wheels 1.4 ahead of and 0.6 behind the COM therefore carries 30/70, not 50/50. A solved share that comes out non-positive (zero OR negative) or non-
 * finite also falls back to the even split for EVERY wheel, not a per-wheel clamp - the same "cap
 * the TRANSFER, never independently clamp one wheel's result" lesson this ticket's own DV-
 * reference triage names for anti-roll: clamping one wheel's share without rebalancing the rest
 * would manufacture load out of nowhere (shares would no longer sum to 1.0). A share of EXACTLY
 * zero is rejected, not just negative ones: ticket review (comment 53678) named a real case -
 * {@code x={-1,1,-1,1}, z={0,0,2,2}}, COM sitting exactly over one axle - where this rigid-plank
 * model's own correct statics puts the far axle's static share at exactly zero. Feeding that
 * straight into {@code suspensionSpringForShare} would calibrate spring=damper=0 for those
 * wheels, PERMANENTLY disabling their installed suspension (dividing by a zero rate later gives
 * no force at all, not just a small one) - including for any later pitch/landing that compresses
 * them, which this static calibration has no way to foresee. A momentarily-zero static share is
 * exactly the kind of geometrically-correct-but-operationally-unsafe result the even-split
 * fallback exists for. Every returned array always sums to exactly 1.0 (defensively renormalized
 * after the solve, since floating-point division can drift a few ULPs away from exact).
 */
public final class WheelLoadDistribution {
 private WheelLoadDistribution() {}
 /** Wheels count as standing on one line when their spread across it is under this fraction of
  * their spread along it (squared: 1% of the length, e.g. 2 cm on a 2 m wheelbase). Solving for a
  * side-to-side balance on such a sliver would turn a rounding-sized offset into a huge transfer. */
 private static final double LINE_RATIO_SQUARED = 1e-4;
 /** {@code x[i]}/{@code z[i]}: wheel {@code i}'s horizontal anchor position relative to the
  * chassis center/COM reference (same frame as {@code PhysicsBridge}'s own per-wheel anchor
  * {@code x}/{@code z}). Returns one share per wheel, always finite, non-negative, and summing to
  * exactly 1.0. {@code x} and {@code z} must be the same length; a length mismatch is a caller
  * bug, not a runtime-data case this validates. */
 public static double[] shares(double[] x, double[] z) {
  int n = x.length;
  if (n == 0) return new double[0];
  double even = 1.0 / n;
  double[] evenShares = new double[n];
  java.util.Arrays.fill(evenShares, even);
  if (n == 1) return new double[]{1.0};
  double[] line = lineShares(x, z, evenShares);
  if (line != null) return line;
  double sumX = 0, sumZ = 0, sumXX = 0, sumZZ = 0, sumXZ = 0;
  for (int i = 0; i < n; i++) {
   sumX += x[i]; sumZ += z[i];
   sumXX += x[i] * x[i]; sumZZ += z[i] * z[i]; sumXZ += x[i] * z[i];
  }
  // M * (a,b,c)^T = (1,0,0)^T at unit total weight - F_i = a + b*z_i + c*x_i is then directly
  // wheel i's own share of the real total weight (shares are linear in weight).
  double m00 = n,    m01 = sumZ,  m02 = sumX;
  double m10 = sumZ, m11 = sumZZ, m12 = sumXZ;
  double m20 = sumX, m21 = sumXZ, m22 = sumXX;
  double det = m00 * (m11 * m22 - m12 * m21) - m01 * (m10 * m22 - m12 * m20) + m02 * (m10 * m21 - m11 * m20);
  if (!Double.isFinite(det) || Math.abs(det) < 1e-9) return evenShares;
  double a = (m11 * m22 - m12 * m21) / det;
  double b = -(m10 * m22 - m12 * m20) / det;
  double c = (m10 * m21 - m11 * m20) / det;
  double[] result = new double[n];
  double sum = 0;
  for (int i = 0; i < n; i++) {
   double s = a + b * z[i] + c * x[i];
   if (!Double.isFinite(s) || s <= 0) return evenShares;
   result[i] = s;
   sum += s;
  }
  if (!Double.isFinite(sum) || sum <= 0) return evenShares;
  for (int i = 0; i < n; i++) result[i] /= sum;
  return result;
 }
 /** Whether the wheels all stand on one horizontal line, like a bike's (see {@link #LINE_RATIO_SQUARED}). */
 static boolean onOneLine(double[] x, double[] z) {
  double[] line = line(x, z);
  return line != null && line[4] <= line[3] * LINE_RATIO_SQUARED;
 }
 /** The wheels' middle (x, z), the direction they are spread in most (radians, from +x) and their
  * squared spread along and across it, or {@code null} when they are all at one point. */
 private static double[] line(double[] x, double[] z) {
  int n = x.length;
  double middleX = 0, middleZ = 0;
  for (int i = 0; i < n; i++) { middleX += x[i] / n; middleZ += z[i] / n; }
  double xx = 0, zz = 0, xz = 0;
  for (int i = 0; i < n; i++) {
   double dx = x[i] - middleX, dz = z[i] - middleZ;
   xx += dx * dx; zz += dz * dz; xz += dx * dz;
  }
  double half = (xx + zz) / 2, spread = Math.hypot((xx - zz) / 2, xz);
  double along = half + spread, across = half - spread;
  if (!Double.isFinite(along) || along < 1e-9) return null;
  return new double[]{middleX, middleZ, Math.atan2(2 * xz, xx - zz) / 2, along, across};
 }
 /** Shares for wheels that all stand on one horizontal line, or {@code null} when they don't.
  * Only the balance ALONG the line is solved ({@code F_i = 1/n + b*t_i}, {@code t} measured along
  * the line from the wheels' own middle, moment about the COM's projection onto the line = 0). A
  * COM beside the line has no static balance at all there; that part is what holds a bike up, not
  * how its two wheels share the weight. */
 private static double[] lineShares(double[] x, double[] z, double[] evenShares) {
  int n = x.length;
  double[] line = line(x, z);
  if (line == null) return evenShares;
  double along = line[3];
  if (line[4] > along * LINE_RATIO_SQUARED) return null;
  double lineX = Math.cos(line[2]), lineZ = Math.sin(line[2]);
  double com = -(line[0] * lineX + line[1] * lineZ);
  double[] result = new double[n];
  double sum = 0;
  for (int i = 0; i < n; i++) {
   double t = (x[i] - line[0]) * lineX + (z[i] - line[1]) * lineZ;
   double s = 1.0 / n + com * t / along;
   if (!Double.isFinite(s) || s <= 0) return evenShares;
   result[i] = s;
   sum += s;
  }
  for (int i = 0; i < n; i++) result[i] /= sum;
  return result;
 }
}
