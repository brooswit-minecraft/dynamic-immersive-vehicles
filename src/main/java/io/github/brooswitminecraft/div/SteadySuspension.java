package io.github.brooswitminecraft.div;
import org.joml.Vector3d;
/**
 * Keeps wheels from throwing a vehicle whose weight sits far away from them.
 *
 * <p>Every wheel's spring and damper are sized for its share of the whole weight. That is right
 * while the wheels stand around the vehicle's centre of mass. On a trailer whose collision box is
 * only its tongue, the wheels stand metres behind that centre, where a push hardly meets any mass:
 * it turns the trailer around instead of lifting it. A damper that stops a wheel within a few steps
 * on a car then takes away many times the wheel's motion in one step, so the wheel comes back faster
 * each time, until the trailer flies up and lands on the truck.
 *
 * <p>For steps of {@code dt} the wheels together settle a body only while
 * {@code sum(damper*dt + spring*dt*dt/2)}, each weighed with how easily the body gives way at that
 * wheel, stays below {@link #LIMIT}. Below it nothing changes at all: every car, truck, bike, quad
 * and ordinary trailer measured so far is there. Above it, springs and dampers are scaled down
 * together for the whole vehicle, so that they settle it as they do on a car.
 */
final class SteadySuspension {
 private SteadySuspension() {}
 /** Factors for every wheel's spring and damper; both 1 for a vehicle that needs nothing. */
 record Scale(double spring, double damper) {}
 static final Scale UNCHANGED = new Scale(1, 1);
 /** Where stepping a spring and damper stops settling and starts throwing (the bound for a
  * semi-implicit step, not a chosen number). */
 static final double LIMIT = 2;
 /** The suspension of a vehicle nobody configured ({@code suspensionTravel}, {@code suspensionDampingRatio}). */
 static final double TRAVEL = .3, RATIO = .7;
 /** What springs and dampers may each take of it once scaled; together half the bound, as on a car. */
 static final double SPRING_PART = .5, DAMPER_PART = .5;
 /** The same, for the suspension every vehicle gets by default. */
 static Scale scale(double[] x, double[] z, double[] shares, double mass, double gravity, Vector3d inertia, double dt) {
  double[] spring = new double[shares.length], damper = new double[shares.length];
  for (int i = 0; i < shares.length; i++) {
   double carried = mass * shares[i];
   spring[i] = carried * gravity / (TRAVEL / 2);
   damper[i] = 2 * RATIO * Math.sqrt(spring[i] * carried);
  }
  return scale(x, z, spring, damper, mass, inertia, dt);
 }
 /**
  * @param x,z wheel places from the centre of mass, sideways and lengthways
  * @param spring,damper each wheel's own rate
  * @param inertia the body's inertia about its own axes
  */
 static Scale scale(double[] x, double[] z, double[] spring, double[] damper, double mass, Vector3d inertia, double dt) {
  double damping = response(x, z, damper, mass, inertia) * dt, springing = response(x, z, spring, mass, inertia) * dt * dt / 2;
  if (!Double.isFinite(damping) || !Double.isFinite(springing)) return UNCHANGED;
  // The two never exceed their own sum; only close to the limit is the exact figure needed.
  if (damping + springing <= LIMIT) return UNCHANGED;
  double[] both = new double[x.length];
  for (int i = 0; i < x.length; i++) both[i] = damper[i] * dt + spring[i] * dt * dt / 2;
  if (response(x, z, both, mass, inertia) <= LIMIT) return UNCHANGED;
  return new Scale(springing > SPRING_PART ? SPRING_PART / springing : 1, damping > DAMPER_PART ? DAMPER_PART / damping : 1);
 }
 /** The largest eigenvalue of {@code M^-1/2 * sum(rate*a*a') * M^-1/2} with {@code a = (1, z, x)} for
  * rising, pitching and rolling: how strongly the wheels act on the motion they act on most. */
 static double response(double[] x, double[] z, double[] rate, double mass, Vector3d inertia) {
  double up = 1 / Math.sqrt(mass), pitch = 1 / Math.sqrt(inertia.x), roll = 1 / Math.sqrt(inertia.z);
  double a = 0, b = 0, c = 0, d = 0, e = 0, f = 0;
  for (int i = 0; i < x.length; i++) {
   double p = z[i] * pitch, r = x[i] * roll, k = rate[i];
   a += k * up * up; b += k * p * p; c += k * r * r;
   d += k * up * p; e += k * up * r; f += k * p * r;
  }
  double mean = (a + b + c) / 3, off = d * d + e * e + f * f;
  double spread = Math.sqrt(((a - mean) * (a - mean) + (b - mean) * (b - mean) + (c - mean) * (c - mean) + 2 * off) / 6);
  if (!(spread > 0)) return mean;
  double aa = (a - mean) / spread, bb = (b - mean) / spread, cc = (c - mean) / spread, dd = d / spread, ee = e / spread, ff = f / spread;
  double half = (aa * (bb * cc - ff * ff) - dd * (dd * cc - ff * ee) + ee * (dd * ff - bb * ee)) / 2;
  return mean + 2 * spread * Math.cos(Math.acos(Math.max(-1, Math.min(1, half))) / 3);
 }
}
