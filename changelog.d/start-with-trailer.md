release: with-next
gameplay: untested

### Trucks with trailers on hills

- A truck can start again on a steep hill with a heavy trailer behind it. The limit that keeps a vehicle from rearing up counted only the truck, so with a trailer it held back the pull that the hill needs, and the pair rolled back down. It now counts that most of that pull acts at the hitch, lower than the truck's own middle, and that part of the trailer's weight rests on the hitch and holds the truck down.
- Nothing changes for a vehicle that tows nothing. Your own `driveForce` and `brakeForce` values still count exactly as written.
