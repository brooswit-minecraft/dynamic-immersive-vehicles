release: with-next
gameplay: untested

### New required mods

- **Layered Block Generation** 0.4.0 or newer and **Layered Block Slopes** 0.1.0 or newer must now be installed, along with Layered Blocks, which both of them need. Without them the game stops at startup and names the missing mod.

### Cars and trailers

- Cars can be tuned per vehicle, axle or installed tire: spring stiffness, compression and rebound damping, anti-roll, brake bias, front and rear drive split, toe, camber, grip and rolling resistance.
- Opt-in Ackermann steering and gear-aware drive.
- Drive force goes to the wheels that touch the ground, and ground grip settings reload without a restart.
- Trailer hitches follow the parts they are mounted on, and clients no longer keep a stale trailer attached.

### Boats, planes and helicopters

- Boats: turning and directional water drag, a separate propeller steering limit, and trailer hitches on hulls that only float.
- Planes: lift, control authority, drag and separate pitch, roll and yaw damping settings.
- Helicopters: cyclic and yaw response, air drag and separate pitch, roll and yaw damping settings.
- Aircraft and floating vehicles no longer use the car chassis mode by default.

### Tools

- `/div` tuning commands show each value in use and where it comes from.
