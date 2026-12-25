release: with-next
gameplay: untested

### Trucks with trailers on hills

- A truck can start again on a steep hill with a heavy trailer behind it. The limit that keeps a vehicle from rearing up counted only the truck, so with a trailer it held back the pull that the hill needs, and the pair rolled back down. It now counts that most of that pull acts at the hitch, lower than the truck's own middle, and that part of the trailer's weight rests on the hitch and holds the truck down.
- What a slope takes just to stand still no longer counts against that limit, because standing there on the brakes tips a vehicle just as much. A vehicle that already gets up the slope pulls exactly as before.
- Nothing changes on flat ground for a vehicle that tows nothing. Your own `driveForce` and `brakeForce` values still count exactly as written.
