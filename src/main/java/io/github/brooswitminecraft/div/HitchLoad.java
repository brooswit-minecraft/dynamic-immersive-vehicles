package io.github.brooswitminecraft.div;
import io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.List;

/**
 * The part of a coupled body's weight that rests on its hitch, in newtons along the way the ground
 * pushes: a trailer's hitch holds its nose up (positive), and its truck carries that on top of its
 * own weight (negative).
 *
 * <p>The friction solve looks ahead at what the wheels' support does to a body. For a vehicle alone
 * that support balances its weight. For a coupled one it doesn't: the wheels push up behind or in
 * front of the middle, and what evens it out comes in at the hitch, which the solve never saw. So it
 * expected both bodies to pitch, saw their tires sweep back over the road, and held them against
 * that. A truck and trailer that stood on their brakes so rolled forward by themselves.
 *
 * <p>Whatever weight the wheels don't carry, the hitch does. The springs take up bumps much faster
 * than the hitch changes its share, so this follows slowly.
 */
final class HitchLoad {
 /** The share of the difference it takes up each tick: about half a second to settle. */
 static final double FOLLOW = .1;
 private double load;

 /** @param weight what the body presses on the road with, alone and at rest
  * @param carried what its wheels carry this tick
  * @param coupled whether it hangs on a hitch, or something on it */
 double follow(double weight, double carried, boolean coupled) {
  if (!coupled) return load = 0;
  // Off the ground nothing is measured: a pair in the air doesn't rest on its hitch.
  if (carried > 0 && Double.isFinite(weight - carried)) load += (weight - carried - load) * FOLLOW;
  return load;
 }

 /** A wheel on the ground: where it touches, seen from the middle of the mass, what it carries, and
  * the way the ground right there pushes. */
 record Wheel(Vector3dc point, double normal, Vector3dc push) {}

 /**
  * Adds a tick of everything that holds a body up: its wheels, and its hitch for what they don't
  * carry. Both in one place, so that the hitch always hears of the wheels' load.
  * @param hitches where it is coupled, seen from the middle of the mass
  * @param push the way the ground pushes the wheels together, which is also the way the hitch holds
  * @param weight what the body presses on the road with, alone and at rest
  */
 void support(Vector3d velocity, Vector3d angular, List<Wheel> wheels, List<? extends Vector3dc> hitches, Vector3dc push, double weight,
   double dt, double mass, Vector3dc inertiaBody, Quaterniondc orientation, Quaterniondc inverseOrientation) {
  double carried = 0;
  for (Wheel wheel : wheels) {
   carried += wheel.normal();
   push(velocity, angular, new Vector3d(wheel.push()).mul(wheel.normal() * dt), wheel.point(), mass, inertiaBody, orientation, inverseOrientation);
  }
  double held = follow(weight, carried, !hitches.isEmpty());
  for (Vector3dc hitch : hitches)
   push(velocity, angular, new Vector3d(push).mul(impulse(held, dt) / hitches.size()), hitch, mass, inertiaBody, orientation, inverseOrientation);
 }

 /** The newest of it, for the forces of the next tick. */
 double now() { return load; }

 /** What {@code held} newtons at a hitch do to where a body is after this tick, as an impulse at the
  * tick's start. */
 static double impulse(double held, double dt) { return held * dt * MultiContactFrictionSolver.HITCH_SHARE; }

 /**
  * What a slope takes from a trailer, in newtons: only from the weight on its own wheels. The rest,
  * {@code onHitch}, stands on the wheels of what tows it and climbs that one's slope. Where a ramp
  * starts, the trailer is still on the flat and the truck has to carry that part up all the same.
  */
 static double pull(double weight, double onHitch, double grade) { return (weight - onHitch) * grade; }

 /** Adds what {@code impulse} at {@code point}, seen from the middle of the mass, does to a body's motion. */
 static void push(Vector3d velocity, Vector3d angular, Vector3dc impulse, Vector3dc point, double mass, Vector3dc inertiaBody,
   Quaterniondc orientation, Quaterniondc inverseOrientation) {
  velocity.fma(1 / mass, impulse);
  Vector3d torque = inverseOrientation.transform(new Vector3d(point).cross(impulse));
  angular.add(orientation.transform(torque.div(inertiaBody.x(), inertiaBody.y(), inertiaBody.z())));
 }
}
