release: with-next
gameplay: untested

### Heavy trucks on hills

- A heavy truck no longer stops halfway up a 1-in-4 ramp and rolls back: uphill its engine now also carries the truck's own weight, and that of a trailer it tows. Its brakes hold it on the slope, and also a trailer that doesn't brake itself. The slope is that of the ground under the wheels, in whichever direction it rises, so a truck that lifts its nose as it pulls away on a flat road gets no extra force.
- Nothing changes on the flat, or for a vehicle under about 2 tonnes. Your own `driveForce` and `brakeForce` values still count exactly as written.
