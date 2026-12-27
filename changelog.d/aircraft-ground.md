release: with-next
gameplay: untested

### Aircraft stand and roll on their landing gear

- Planes and helicopters now stand on their own wheels, treads or skids, with suspension, grip and brakes, so they no longer slide or tip over with the engines off and can taxi and steer on the ground.
- A helicopter with a long tail stands level on its skids instead of sitting back on its tail and creeping away. Its whole tail is still solid.
- A plane's thrust comes from its own propellers and jets, as strong as in Immersive Vehicles alone, instead of one fixed push that ignored them. If you set `driveForce` for a plane yourself, your value still counts, in place of this.
- Thrust, lift and steering now point the right way whichever way the aircraft faces; before, they were only right for one facing south.
- Elevator and rudder were reversed under DIV, in planes and helicopters, and now do what they do in Immersive Vehicles alone. A helicopter's cyclic was reversed with them.
- A vehicle whose place the physics engine loses, as after a hard tumble, now goes on from its last known place instead of staying broken, and the log says what went wrong.
- Wings, control surfaces and propellers now see the same airspeed as in Immersive Vehicles alone. Before, planes had about a third of their lift and could not take off.
- A wing lifts as much at each angle as in Immersive Vehicles alone, flaps included. Before, it was a little more than half, and a Cessna stayed on the runway. If you set `liftSlope` for a plane yourself, your value still counts, in place of this.
- A plane fast enough to fly weighs what it does in Immersive Vehicles alone, for which its wings are made. Before, it weighed three times that and never left the ground. Below that speed it still stands, and falls, with its whole weight.
- A propeller's engine speeds up as the plane does, as in Immersive Vehicles alone. Before, it turned as if the plane stood still, and most planes stayed too slow to take off.
- A helicopter lifts with its own rotors, by their size, speed and blade pitch, instead of one fixed force that was too weak for most. If you set `driveForce` for it yourself, your value still counts.
- Known gap: the push of a helicopter's extra tail or pusher propellers is not modeled yet.
