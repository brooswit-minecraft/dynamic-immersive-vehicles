release: with-next
gameplay: untested

### Tools

- Opt-in chassis contact trace for one vehicle: start the server with `-Ddiv.debugChassisContact=true` and `-Ddiv.debugChassisContactVehicle=<packID:systemName or entity UUID>`. From the first throttle it logs, for a short run, which collision box is near which block, from which side, next to every wheel's ground result on the same tick. It reads only terrain that is already loaded and changes nothing about how the vehicle drives. Off unless both flags are set.
