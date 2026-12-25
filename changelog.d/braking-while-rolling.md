release: with-next
gameplay: untested

### Brakes on a rolling vehicle

- The brake key keeps braking until the vehicle has nearly stopped. Before, it could change gear while the vehicle still rolled and turn into throttle.
- Vehicles whose collision boxes move a little with the suspension, like the quad, no longer get a new physics body many times during a drive. Each time, players' games missed a moment of the vehicle's movement, and a trailer was hitched anew.
- The speedometer no longer jumps between zero and twice the speed when the server's updates arrive unevenly.
