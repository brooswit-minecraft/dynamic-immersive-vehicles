release: with-next
gameplay: untested

### Tools

- Opt-in chassis contact trace for one vehicle: start the server with `-Ddiv.debugChassisContact=true` and `-Ddiv.debugChassisContactVehicle=<packID:systemName or entity UUID>`. From the first throttle it logs, for a short run, which collision box is near which block, from which side, next to every wheel's ground result on the same tick. It reads only terrain that is already loaded and changes nothing about how the vehicle drives. Every box is measured at the place it has on that tick, the upper half and the slanted ends included; a box whose place can't be read says `POSE_UNKNOWN`. Off unless both flags are set.
