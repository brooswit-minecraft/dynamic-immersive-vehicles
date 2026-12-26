release: with-next
gameplay: untested

### Vehicles that stay on their wheels in a turn

- A bike leans into its turns and stands up straight again out of them, instead of being thrown over by its own tires.
- ATVs, trikes and tall trucks are no longer tipped over by their own tires in a hard turn. DIV works out from where a vehicle's wheels stand and how high its weight sits how hard a turn it can take, and takes back only what goes beyond that. It is not a list of vehicles: an easy turn, and any car too low and wide to tip, drives exactly as before.
- It works only with a rider on and wheels on the ground, and only on the roll: wheelies still work, and a vehicle that is falling over still falls.
- The self-right entry that new config files used to come with for the ATV is no longer written, and is ignored where it was never changed. Your own `selfRight...` values still count, in place of this, and giving all five, with a strength, damping and torque of 0 and a normal fade range such as 0 to 90, turns it off for that vehicle.
- A wheel that sits on another part, such as an axle or a chassis part, now works from where it really is on the vehicle. Before, DIV could put all wheels of such a car on one line across its middle. A trailer coupling on such a part is placed the same way.
- A vehicle that points straight up or down, such as a quad that rears up on a steep ramp, no longer loses its rotation for good ("Invalid entity rotation: NaN" in the log).
