package io.github.brooswitminecraft.div;

/**
 * How fast a vehicle moves on the client, from the movement packets of the server.
 *
 * <p>The server sends one packet per tick, but they don't land one per client tick: some ticks get
 * none and the next gets two. The distance moved in a tick is then zero and twice too much, though
 * the vehicle rolls evenly. Immersive Vehicles reads the speed on the client to decide whether the
 * brake key may change gear, so a single tick of zero turned the brakes into reverse throttle.
 *
 * <p>So the speed is the distance per packet, and a tick without a packet keeps the last one. The
 * server sends nothing for a vehicle that stands still, so after {@link #QUIET_TICKS} it stands.
 */
public final class StreamedMotion {
 static final int QUIET_TICKS = 10;
 public double x, y, z;
 private int packets, quiet;

 /** A movement packet of the server arrived. */
 public void arrived() { packets++; }

 /** Immersive Vehicles moved the vehicle itself this tick, so its packets don't count here. */
 public void forget() {
  x = y = z = 0;
  packets = quiet = 0;
 }

 /** Once per client tick, with the distance that the packets since the last tick add up to. */
 public void tick(double movedX, double movedY, double movedZ) {
  if (packets == 0 && movedX == 0 && movedY == 0 && movedZ == 0) {
   if (++quiet >= QUIET_TICKS) x = y = z = 0;
   return;
  }
  int per = Math.max(1, packets);
  x = movedX / per;
  y = movedY / per;
  z = movedZ / per;
  packets = quiet = 0;
 }
}
