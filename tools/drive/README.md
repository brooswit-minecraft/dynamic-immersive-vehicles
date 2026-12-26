# Judging a test drive

A drive that ran to its end used to count as passed, even with the truck on its roof. `judge.py` reads the log of a drive
and fails it when something went wrong. `trailer_path.py` tells a trailer that folds by itself from one the coupling folds.

    python3 tools/drive/judge.py < job.log
    python3 tools/drive/judge.py --expect-fault < job.log    # for a build known to be bad: it must be caught
    python3 tools/drive/trailer_path.py < job.log            # the trailer's course next to one that only rolls
    python3 -m unittest discover -s tools/drive -v           # their own tests, also run by CI

This folder only judges. The drives themselves run a real server and client with vehicle packs we may not redistribute, so
they aren't here, and CI doesn't drive. A pass says nothing about how a vehicle feels.

## What counts as a fault

| Fault | Limit | Why there |
| --- | --- | --- |
| The vehicle or trailer tips over | up vector below 0.5 | 60° from level. The test ramp is 14°, a car towed by its nose stands at 33° |
| Something jumps | more than 0.5 blocks in a tick | twice the speed these drives reach |
| The trailer is pushed sideways over its axle | more than 0.06 blocks in a tick | good drives stay below 0.03 and Immersive Vehicles alone below 0.05; dragged trailers passed 0.1 |
| It jackknifes | 90° while coupled | not when its wheels rolled all the way there, see below |
| It doesn't drive on after coupling | less than 3 blocks | |
| It was never coupled, or isn't at the end | | |
| The joint breaks, is built anew unasked, or leaves contacts on | | only when the log has the joint's lines |

Change a limit only with the drive that shows why.

## Folding in reverse

A trailer whose wheels roll can't move sideways at its axle, so the path of its hook decides its whole course. Pulled, it
straightens. Pushed back, any angle grows about 2.7 times for every hook-to-axle length, so a trailer 2 blocks long folds
within about 10 blocks unless the driver steers against it. Immersive Vehicles without this mod does the same. Such a fold
isn't a fault. A fold counts when the wheels slid, or when nothing shows that they didn't: a standing truck, or a log
without the comparison.

## What a log holds

- `RESULT {...}`: one JSON object per drive. `run`, `vehicle`, and one entry per phase named `0:forward`, `1:brake`, … with
  `minUp` (lowest height of the up vector) and `blocks`. `farthest in one tick` per body. With a trailer, `trailer` holds
  `minUp`, `coupled` (at the start and in the drive), `coupled at the end`, `sharpest angle in` per phase, and under
  `against a trailer that only rolls` what `trailer_path.study` said. Phases with `qa-recouple` or `qa-rehook` in their name
  couple again; `drive on` comes after that.
- `ROW <run> tick,x,y,z,nose,roll,yaw,speed,throttle,brake,gear,rpm,grounded,steer,towing,x,y,z,nose,roll,yaw,grounded`:
  one per tick, the last seven for the trailer.
- `… <tick> … joint=<id> valid=<true|false> … filters=<off>/<all>`: the hitch joint in a tick, optional.
