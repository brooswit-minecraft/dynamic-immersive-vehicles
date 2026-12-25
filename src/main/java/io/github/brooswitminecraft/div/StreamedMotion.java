package io.github.brooswitminecraft.div;

/**
 * How fast a vehicle moves on the client, from the movement packets of the server.
 *
 * <p>The server sends one packet per tick, but they don't land one per client tick: some ticks get
 * none and the next gets several. The distance moved in a client tick is then zero or a multiple of
 * the real one, though the vehicle rolls evenly. Immersive Vehicles reads the speed on the client to
 * decide whether the brake key may change gear, so a single tick of zero turned the brakes into
 * throttle.
 *
 * <p>So the speed is the distance in the newest packet, which is how far the server moved the
 * vehicle in its last tick. The server sends nothing for a vehicle that stands still, so one that
 * hears nothing for {@link #QUIET_TICKS} stands.
 *
 * <p>The solver never holds a braked vehicle perfectly still, and Immersive Vehicles only shifts out
 * of neutral below a speed that such a creep can exceed. Anything slower than {@link #CRAWL} is
 * therefore standing.
 */
public final class StreamedMotion {
 /** One second: longer than a slow frame or a late packet lasts. */
 static final int QUIET_TICKS = 20;
 /** Blocks per tick, .2 blocks per second. A coupled truck and trailer creep at half of it. */
 static final double CRAWL = .01;
 public double x, y, z;
 private int quiet;

 /** A movement packet of the server arrived, with the distance it moved the vehicle in a tick. */
 public void arrived(double movedX, double movedY, double movedZ) {
  quiet = 0;
  boolean stands = movedX * movedX + movedY * movedY + movedZ * movedZ < CRAWL * CRAWL;
  x = stands ? 0 : movedX;
  y = stands ? 0 : movedY;
  z = stands ? 0 : movedZ;
 }

 /** Once per client tick. */
 public void tick() {
  if (++quiet > QUIET_TICKS) forget();
 }

 /** Immersive Vehicles moves the vehicle itself, so the packets say nothing about its speed. */
 public void forget() {
  x = y = z = 0;
  quiet = 0;
 }
}
