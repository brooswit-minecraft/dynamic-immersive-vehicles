# Judging a test drive

A drive that ran to its end used to count as passed, even with the truck on its roof. `judge.py` reads the log of a drive
and fails it when something went wrong. `trailer_path.py` tells a trailer that folds by itself from one the coupling folds.

    python3 tools/drive/judge.py < job.log
    python3 tools/drive/judge.py --expect-fault < job.log    # for a build known to be bad: it must be caught
    python3 tools/drive/judge.py --need-joint < job.log      # also fail when the log doesn't show the hitch joint through the whole drive
    python3 tools/drive/trailer_path.py < job.log            # the trailer's course next to one that only rolls
    python3 tools/drive/flight.py < job.log                  # an aircraft's flight, by its own limits
    python3 tools/drive/flight.py --tail-wall=980,4.75 < job.log   # an aircraft's tail against a wall instead
    python3 -m unittest discover -s tools/drive -v           # their own tests, also run by CI

This folder only judges. The drives themselves run a real server and client with vehicle packs we may not redistribute, so
they aren't here, and CI doesn't drive. A pass says nothing about how well a trailer recovers or how a vehicle feels:
both are accepted by a person, apart from this. For comparing drives, the judge prints how far the trailer strayed from one
that only rolls. That is a measurement and has no limit.

## What counts as a fault

| Fault | Limit | Why there |
| --- | --- | --- |
| The vehicle or trailer tips over | up vector below 0.5 | 60° from level. The test ramp is 14°, a car towed by its nose stands at 33° |
| Something jumps | more than 0.5 blocks in a tick | twice the speed most drives reach. Not when the rows show that it was driven that fast, see below |
| The trailer is pushed sideways over its axle | more than 0.06 blocks a tick, over two ticks | good drives stay below 0.03 and Immersive Vehicles alone below 0.05; dragged trailers passed 0.1. Over single ticks Immersive Vehicles alone trembles up to 0.07 and is back the next tick |
| It jackknifes | 90° while coupled | not when its wheels rolled all the way there, see below |
| It doesn't drive on after coupling | less than 3 blocks | |
| It doesn't move in a phase | less than 0.5 blocks | only phases whose name begins with still, stand, brake, coast, park, unpark, rest, end, none, engines or qa- may stand. A drive of nothing else is a fault too |
| It was never coupled, or came off | | a phase named `qa-uncouple`, `qa-recouple` or `qa-rehook` allows a time without the trailer |
| It isn't coupled at the end | | unless the last of those phases is `qa-uncouple`: then it mustn't be |
| It comes off or is coupled where nobody asked | | by the drive's rows: it may let go only in the ticks of a `qa-uncouple` phase, or for a moment in a `qa-rehook` or `qa-recouple` phase, and must be back when that ends |
| The joint breaks, is built anew unasked, or leaves contacts on | | a new joint belongs to a phase that couples, up to 10 ticks off because drives look every tenth tick. None may stand while the trailer is off |
| The log contradicts itself | | the result's `coupled` and `coupled at the end` against the rows, or two different rows or looks for one tick |
| A figure is missing, or isn't a finite number | | nobody measured it, so it hasn't passed |

The joint's lines are optional. The judge calls the joint `unverified`, and fails with `--need-joint`, unless the log shows it
through the whole drive:

- the result says from which tick to which it drove, and its phases' ticks add up to that
- a row at least every 4 ticks, from the first of them to the last, and they show the numbers of trailers the result names
- a look at the joint at least every 40 ticks each time the trailer is coupled, counted from its first coupled row to its last
- the looks show the new joint of every `qa-recouple` and `qa-rehook`

Rows and looks from before or after the declared drive don't count, neither as proof nor as a fault.

Change a limit only with the drive that shows why.

## A fast car and a jump

Half a block in a tick is 10 blocks a second, and on a long flat field an ordinary car gets there. Such a step is no fault when
the drive's rows show the whole way up to it, from less than 0.25 blocks a tick and back:

- from one row to the next the step never changes by more than 0.05 blocks a tick, in any direction. Braking hard on the flat
  changes it by up to 0.04, a throw or a dead stop mostly by 0.2 to 0.6, whatever the speed before
- a wheel is on the ground in every row, and a trailer is held
- it gains its speed with the throttle pressed
- the rows cover the whole drive, from its first tick to its last, with none missing, however slow the vehicle was there. They
  don't contradict each other, and they show the step the result names

A drive prints a row every second tick, so a row shows the mean of two. One that could hide a step over the limit is held to
the same rules, even when the mean stays under it.

Without all of that the step counts, and the judge says what is missing. On a ramp a fast car mostly has a wheel in the air or
hits the slope harder than that, so there the limit stays as it was. A push as gentle as braking, while the driver presses the
throttle, looks like driving and isn't told apart.

## Folding in reverse

A trailer whose wheels roll can't move sideways at its axle, so the path of its hook decides its whole course. Pulled, it
straightens. Pushed back, any angle grows about 2.7 times for every hook-to-axle length, so a trailer 2 blocks long folds
within about 10 blocks unless the driver steers against it. Immersive Vehicles without this mod does the same. Such a fold
isn't a fault. A fold counts when the wheels slid, or when nothing shows that they didn't: a log without the comparison, or
a drive in which the trailer changed its hook, because the comparison knows only one.

## Judging a flight

`judge.py`'s limits are for the road: a plane passes half a block in a tick on its way to take-off, and one that waggles its
rudder on the spot isn't stuck. `flight.py` reads the same lines and asks other questions. It goes by the rows alone. A phase
only says what the pilot was trying to do, and the rows of that phase have to show that it happened.

| Fault | Limit | Why there |
| --- | --- | --- |
| It doesn't fly | less than 3 blocks above where it stood | a hop over the ground is no flight |
| A step of the flight is missing | plane: `run-up`, `climb`, `level`, `descend`, `roll-out`. Helicopter: `spin-up`, `hover`, `let-down`, `shut-down` | in this order. It climbs and comes down by at least a block, touches the ground in neither `climb`, `level` nor `hover`, and is on the ground for the first and last of them. Phases of other names may stand in between |
| `level` or `hover` isn't what it says | over the last 60 ticks of the phase the height changes by more than 1 block, or a hovering helicopter moves more than 1 block over the ground | 3 seconds: a steady climb of 0.4 m/s fails. Only the end of the phase counts, because it may still settle at the beginning. A phase shorter than that shows nothing and fails too |
| A plane doesn't fly on while it is level | over the last 60 ticks of `level` it once moves over the ground at less than half its pace when it left the ground, or less than 1 block in 60 ticks | at half that pace its wings carry a quarter of it, so whatever holds it up there, it isn't flying. It leaves the ground close to the slowest pace it can fly at |
| A helicopter slides as it sets down | more than 0.1 blocks a tick over the ground | 2 m/s. A plane may, it rolls out |
| It touches the ground between two flights, or never comes down | | |
| It tips over | up vector below 0.7, in the air or on the ground | 45° from level. The flights seen bank up to 12° and climb with the nose at 11° |
| It is thrown | its movement changes by more than 0.1 blocks a tick in one tick | about 4 g. Good flights stay under 0.07, throws of vehicles passed 0.2 |
| It comes down hard | more than 0.15 blocks a tick | 3 m/s, about what the legs of a light aircraft are built for |
| It bounces | more than 0.5 blocks up again | |
| It doesn't stop | more than 0.1 blocks in the last 20 ticks | |
| It stands differently than before | fewer wheels or skids down, or nose or roll off by more than 5° | |
| Rows are missing or contradict each other | a row every second tick | nobody measured it, so it hasn't passed |

It prints what it measured beside the faults: the ticks in the air, the height, how fast it was sinking, how far it rolled.

### A tail against a wall

`--tail-wall=FACE,TAIL` judges something else: an aircraft that looks along +z and rolls back into a wall whose near face stands at
z = FACE. TAIL is how far behind the aircraft's place its hull ends, taken from the hull and not from the drive. The rows
show the way it took. Which box touched the wall is in DIV's own contact trace, so look there too. Only the phase
`back-into-the-wall` counts, and a road judge's red lines about the phases before it say nothing about the tail.

| Fault | Limit | Why there |
| --- | --- | --- |
| It never gets there, or only touches the wall | less than 0.1 blocks a tick | 2 m/s. A tail that leans on a wall shows nothing |
| It doesn't roll there tail first | off its wheels in the last 20 ticks before the wall or at the end, or turned by more than 15° | a craft that flies past, or hits nose first, turns round there too |
| Its tail goes into the wall | more than 0.25 blocks | without a solid tail it rolls on until the cabin hits, blocks farther |
| It turns back before the wall | more than its way in one row and 0.25 blocks | then something else stopped it |
| The wall throws it back | faster than it came, or more than 0.5 blocks up | |
| It tips over, or stands differently afterwards | up vector below 0.7, fewer wheels down, nose or roll off by more than 5° | as for a landing |

## What a log holds

- `RESULT {...}`: one JSON object per drive. `run`, `vehicle`, and one entry per phase named `0:forward`, `1:brake`, … with
  `minUp` (lowest height of the up vector), `blocks` and `ticks`. `ticks driven` is the first and last tick of the drive,
  `farthest in one tick` a figure per body. With a trailer, `trailer` holds `minUp`, `coupled` (fewest and most trailers held in
  the drive), `coupled at the end`, `sharpest angle in` per phase, and under `against a trailer that only rolls` what
  `trailer_path.study` said. Phases with `qa-recouple` or `qa-rehook` in their name couple again; `drive on` comes after that.
- `ROW <run> tick,x,y,z,nose,roll,yaw,speed,throttle,brake,gear,rpm,grounded,steer,towing,x,y,z,nose,roll,yaw,grounded`:
  one every second tick, the last seven for the trailer.
- `… <tick> … joint=<id> valid=<true|false> … filters=<off>/<all>`: the hitch joint in a tick, optional. With several drives in
  one log, a line `FORCES <folder>/<run>` above them says whose they are.
