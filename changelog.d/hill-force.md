release: with-next
gameplay: untested

### Heavy trucks on hills

- A heavy truck no longer stops halfway up a 1-in-4 ramp and rolls back: uphill its engine now also carries the truck's own weight, and that of a trailer it tows. Its brakes hold it on the slope, and also whatever a trailer's own brakes and tires can't hold, as on ice. The slope is that of the ground under the wheels, in whichever direction it rises, so a truck that lifts its nose as it pulls away on a flat road gets no extra force.
- A slope of 1 in 2, two blocks up in four, gets enough force too, for cars as well as trucks. It takes nearly half of a vehicle's weight, more than a car's engine had here.
- Part throttle climbs too. On a slope the pedal first takes up what the slope pulls, all of it from half throttle on, so a vehicle no longer needs its foot on the floor just to stay where it is. Full throttle gives no more than before.
- Nothing changes on the flat, or for a vehicle under about 2 tonnes on a slope of up to 1 in 4. Your own `driveForce` and `brakeForce` values still count exactly as written.
