release: with-next
gameplay: untested

### Brakes on a rolling vehicle

- The brake key keeps braking until the vehicle has nearly stopped. Before, it could change gear while the vehicle still rolled and turn into throttle.
- Vehicles whose collision boxes move a little with the suspension, like the quad, no longer get a new physics body many times during a drive. Each time, players' games missed a moment of the vehicle's movement, and a trailer was hitched anew.
- The speedometer no longer jumps between zero and twice the speed when the server's updates arrive unevenly.
- A vehicle whose chassis gets lower when a part is put on or taken off, like a helicopter that gets its skids, is set on the ground below it, as far as there is room above. Before, its new body started inside the ground and was thrown into the air.
- A vehicle that is handed back to Immersive Vehicles because its new body can't be built starts where players last saw it. Before, it could stand a little way off its place on their screens from then on.
