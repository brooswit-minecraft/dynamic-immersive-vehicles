package io.github.brooswitminecraft.div;
/**
 * What a vehicle itself weighs, with its parts, its cargo and the people in it, but without what it
 * tows. IV's own {@code getMass()} adds every trailer hitched to a vehicle, because IV moves the
 * whole train as one. Here a trailer has a body of its own that hangs on the hitch, so a truck body
 * made while a trailer is coupled (after a reload, or because a door opened) would carry the
 * trailer's weight a second time, inside the truck.
 */
final class OwnMass {
 /** The least a vehicle's body weighs. */
 static final double LEAST = 50;
 private OwnMass() {}
 /**
  * @param withTrailers IV's mass of the vehicle, everything it tows included
  * @param trailers IV's mass of each vehicle hitched directly to it, what that one tows included
  */
 static double of(double withTrailers, double... trailers) {
  double own = withTrailers;
  for (double trailer : trailers) own -= trailer;
  return Math.max(LEAST, own);
 }
}
