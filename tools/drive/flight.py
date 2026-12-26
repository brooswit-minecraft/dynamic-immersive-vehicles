#!/usr/bin/env python3
"""Says whether an aircraft really took off, flew, landed and stopped. judge.py's limits are for the road and don't fit a flight.

    python3 tools/drive/flight.py < job.log                 fails when any flight in the log has a fault
    python3 tools/drive/flight.py --expect-fault < job.log  for a build known to be bad: fails when a flight has none
    python3 tools/drive/flight.py --tail-wall=980,4.75 < job.log
        for an aircraft that rolls back into a wall instead of flying: whether the end of its tail stops there

Reads the same `RESULT {...}` and `ROW ...` lines as judge.py. Everything is judged by the rows: a phase only says what the
pilot was trying to do, never that it worked. How it feels to fly is for a person to say.
"""
import json
import sys
from itertools import groupby
from math import cos, dist, hypot, radians
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from judge import EVERY, called, path, phase_spans  # noqa: E402

HIGH = 3          # blocks above where it stood: less is a hop over the ground
UPRIGHT = .7      # up vector's height, 45 degrees from level. These flights bank up to 12 and climb with the nose at 11
THROWN = .1       # blocks per tick by which its movement may change in one tick, 4 g. Good flights stay under .07, throws passed .2
SINK = .15        # blocks a tick, 3 m/s, as it touches down: about what the legs of a light aircraft are built for
BOUNCE = .5       # blocks it may come up again after touching down
AT_REST = 20      # ticks at the end in which it has to stand
STILL = .1        # blocks it may move in them
DWELL = 60        # ticks at the end of "level" and "hover" in which it has to hold what the phase is named for: 3 seconds
KEEPS = 1         # block by which its height may differ in them: level flight that climbs or sinks at .4 m/s fails
HOVERS = 1        # block by which it may move over the ground in them while it hovers
FLIES = .5        # share of its own pace as it left the ground that a plane has to keep in them: at half of it wings carry a quarter
SLIDES = .1       # blocks a tick, 2 m/s, over the ground as a helicopter sets down
RISES = 1         # block it has to climb or come down in a phase that says so
LEVEL = 5         # degrees by which it may stand differently at the end than before it left
BACKS = "back-into-the-wall"  # the phase in which it rolls tail first into a wall
HITS = .1         # blocks a tick, 2 m/s, at which it has to roll into the wall: a touch shows nothing
ASKEW = 15        # degrees by which it may be turned as it meets the wall
INTO = .25        # blocks the end of its tail may reach into the wall
ON, LEVELS, HOLDS, UP, DOWN = "on the ground", "at one height", "over one place", "climbing", "coming down"
# What each phase has to show, in the order flown. The first and last begin or end on the ground, so only their far end counts.
PLANE = (("run-up", ON), ("climb", UP), ("level", LEVELS), ("descend", DOWN), ("roll-out", ON))
ROTOR = (("spin-up", ON), ("hover", HOLDS), ("let-down", DOWN), ("shut-down", ON))


def upright(row):
    return cos(radians(row[4])) * cos(radians(row[5]))


def shows(name, wanted, rows):
    """Why the rows of a phase don't show what it is named for, or ""."""
    if not rows:
        return f"no rows show '{name}'"
    if wanted == ON:
        end = rows[0] if called(name) in (PLANE[0][0], ROTOR[0][0]) else rows[-1]
        return "" if end[12] > 0 else f"it isn't on the ground in '{name}'"
    if wanted != DOWN and any(row[12] > 0 for row in rows):
        return f"it touches the ground in '{name}'"
    if wanted == UP and rows[-1][2] < rows[0][2] + RISES:
        return f"it doesn't climb in '{name}'"
    if wanted == DOWN and not (rows[0][12] < 1 and rows[-1][2] <= rows[0][2] - RISES):
        return f"it doesn't come down from the air in '{name}'"
    if wanted in (LEVELS, HOLDS):
        # it may still be settling as the phase begins, so only its end counts
        held = [row for row in rows if row[0] >= rows[-1][0] - DWELL]
        if held[-1][0] - held[0][0] < DWELL - EVERY:
            return f"'{name}' is over before it can show anything: {int(rows[-1][0] - rows[0][0])} ticks"
        apart = max(row[2] for row in held) - min(row[2] for row in held)
        if apart > KEEPS:
            return f"it doesn't keep its height in '{name}': {apart:.1f} blocks in the last {DWELL} ticks"
        strays = wander(held)
        if wanted == HOLDS and strays > HOVERS:
            return f"it doesn't stay in its place in '{name}': {strays:.1f} blocks in the last {DWELL} ticks"
    return ""


def wander(rows):
    """How far apart over the ground the two farthest of these places are."""
    places = [(row[1], row[3]) for row in rows]
    return max(dist(a, b) for i, a in enumerate(places) for b in places[i:])


def faults(result, rows):
    """rows: tick -> row, as judge.path read them. Gives the faults and what was measured."""
    spans, why = phase_spans(result)
    if not spans:
        return [why], ""
    if not rows:
        return ["no rows show this flight, or they contradict each other"], ""
    first, last = spans[0][1], spans[-1][2]
    rows = [rows[tick] for tick in sorted(rows) if first <= tick <= last]
    ticks = [first, *(int(row[0]) for row in rows), last]
    gap = next(((a, b) for a, b in zip(ticks, ticks[1:]) if b - a > EVERY), None)
    if gap or len(rows) < 3:
        return [f"no rows between tick {gap[0]} and {gap[1]}" if gap else "no rows show this flight"], ""
    found = []

    names = [called(name) for name, _, _ in spans]
    plan = next((plan for plan in (PLANE, ROTOR) if plan[0][0] in names), None)
    if not plan:
        found.append("nothing says that it was meant to fly")
    else:
        missing = [name for name, _ in plan if name not in names]
        order = [names.index(name) for name, _ in plan if name in names]
        if missing:
            found.append("it never got to " + ", ".join(f"'{name}'" for name in missing))
        elif order != sorted(order):
            found.append(f"the phases are out of order: {names}")
        for name, start, end in spans:
            wanted = dict(plan).get(called(name))
            if wanted:
                # the tick a phase ends on belongs to it: that is the row which let the pilot go on
                found += filter(None, [shows(name, wanted, [row for row in rows if start < row[0] <= end])])

    before = rows[0]
    if before[12] < 1:
        found.append("it doesn't stand on the ground to begin with")
    flights = [list(part) for in_air, part in groupby(rows, key=lambda row: row[12] < 1) if in_air]
    flights = [part for part in flights if max(row[2] for row in part) - before[2] >= HIGH]
    if not flights:
        top = max(row[2] for row in rows) - before[2]
        return found + [f"it never flies: at most {top:.2f} blocks up"], ""
    if len(flights) > 1:
        found.append(f"it touches the ground between two flights at tick {int(flights[0][-1][0])}")
    off, landed = flights[0][0][0], flights[-1][-1][0]

    worst = min(rows, key=upright)
    if upright(worst) < UPRIGHT:
        found.append(f"it tips over at tick {int(worst[0])}: nose {worst[4]:.0f}, roll {worst[5]:.0f} degrees")
    steps = [[(b - a) / (after[0] - row[0]) for a, b in zip(row[1:4], after[1:4])] for row, after in zip(rows, rows[1:])]
    change, tick = max((dist(a, b) / (after[0] - row[0]), int(row[0])) for a, b, row, after in zip(steps, steps[1:], rows[1:], rows[2:]))
    if change > THROWN:
        found.append(f"its movement changes by {change:.2f} blocks a tick at once at tick {tick}")

    level = next((span for span in spans if called(span[0]) == "level"), None)
    if plan == PLANE and level:
        paces = [(row[0], hypot(*step[::2])) for row, step in zip(rows[1:], steps)]  # the pace it came to each row with
        left = next(pace for tick, pace in paces if tick >= off)
        held = [pace for tick, pace in paces if max(level[1], level[2] - DWELL) < tick <= level[2]]
        # a craft that rises straight up has no such pace: it still has to go farther than one that hovers may
        if held and min(held) < max(FLIES * left, HOVERS / DWELL):
            found.append(f"it doesn't fly on in 'level': down to {min(held) * 20:.1f} m/s, and it left the ground at {left * 20:.1f}")

    down = [i for i, row in enumerate(rows) if row[0] > landed]
    if not down:
        return found + ["it is still in the air when the log ends"], ""
    touch = down[0]
    sink = max(0, -min(step[1] for step in steps[max(0, touch - 3):touch]))
    if sink > SINK:
        found.append(f"it comes down at {sink * 20:.1f} m/s")
    slide = hypot(*steps[touch - 1][::2])
    if plan == ROTOR and slide > SLIDES:
        found.append(f"it slides over the ground at {slide * 20:.1f} m/s as it sets down")
    again = max(row[2] for row in rows[touch:]) - rows[touch][2]
    if again > BOUNCE:
        found.append(f"it bounces {again:.2f} blocks up again")
    if any(row[12] < 1 for row in rows[touch:] if row[0] > last - AT_REST):
        found.append("it isn't on the ground at the end")
    resting = [row for row in rows if row[0] >= last - AT_REST]
    crept = max(dist(row[1:4], resting[0][1:4]) for row in resting)
    if resting[0][0] <= landed or crept > STILL:
        found.append(f"it doesn't stand still at the end: {crept:.2f} blocks in the last {AT_REST} ticks")
    after = rows[-1]
    if after[12] < before[12]:
        found.append(f"it ends on {int(after[12])} of the {int(before[12])} wheels or skids it stood on")
    for column, what in ((4, "nose"), (5, "roll")):
        if abs(after[column] - before[column]) > LEVEL:
            found.append(f"it ends with its {what} at {after[column]:.1f} degrees, and stood at {before[column]:.1f}")
    top = max(row[2] for row in rows) - before[2]
    return found, (f"in the air from tick {int(off)} to {int(landed)}, {top:.1f} blocks up, least upright {upright(worst):.3f}, "
                   f"touches down sinking {sink * 20:.2f} m/s, rolls {dist(rows[touch][1:4], after[1:4]):.1f} blocks, moves {crept:.3f} in the last {AT_REST} ticks")


def tail_faults(result, rows, face, tail):
    """As faults, for a craft that rolls back into a wall, looking along +z. face: the wall's z. tail: from its place to the tail's end."""
    spans, why = phase_spans(result)
    span = next((span for span in spans or () if called(span[0]) == BACKS), None)
    if not span:
        return [why or f"it never got to '{BACKS}'"], ""
    rows = [rows[tick] for tick in sorted(rows or ()) if span[1] <= tick <= span[2]]
    ticks = [span[1], *(int(row[0]) for row in rows), span[2]]
    gap = next(((a, b) for a, b in zip(ticks, ticks[1:]) if b - a > EVERY), None)
    if gap or len(rows) < 3:
        return [f"no rows between tick {gap[0]} and {gap[1]}" if gap else "no rows show it"], ""
    # between the end of its tail and the wall. Turned round or sideways, its tail points elsewhere
    room = [row[3] - tail * cos(radians(row[6])) * cos(radians(row[4])) - face for row in rows]
    hit = min(range(len(rows)), key=room.__getitem__)
    if hit in (0, len(rows) - 1):
        return [f"it never rolls into the wall and stops there: {room[hit]:.2f} blocks of room at the least"], ""
    found = []
    paces = [(b[3] - a[3]) / (b[0] - a[0]) for a, b in zip(rows, rows[1:])]
    pace = max(0, -paces[hit - 1])
    if pace < HITS:
        found.append(f"it only touches the wall, at {pace * 20:.1f} m/s")
    if room[hit] < -INTO:
        found.append(f"its tail goes {-room[hit]:.2f} blocks into the wall")
    if room[hit] > pace * EVERY + INTO:  # between two rows it may have come nearer than either shows
        found.append(f"it turns back {room[hit]:.2f} blocks before the wall")
    back = max(paces[hit:])
    if back > pace:
        found.append(f"the wall throws it back at {back * 20:.1f} m/s, and it came at {pace * 20:.1f}")
    after = rows[hit:]
    hop = max(row[2] for row in after) - rows[hit - 1][2]
    if hop > BOUNCE:
        found.append(f"it hops {hop:.2f} blocks up at the wall")
    worst = min(after, key=upright)
    if upright(worst) < UPRIGHT:
        found.append(f"it tips over at tick {int(worst[0])}: nose {worst[4]:.0f}, roll {worst[5]:.0f} degrees")
    before, end = rows[hit - 1], rows[-1]
    if abs((before[6] + 180) % 360 - 180) > ASKEW:
        found.append(f"it doesn't come tail first: turned by {before[6]:.0f} degrees")
    rolls_in = [row for row in rows[:hit] if row[0] >= rows[hit][0] - AT_REST]
    if min(row[12] for row in rolls_in) < 1:
        found.append("it isn't on its wheels as it comes to the wall")
    if end[12] < 1:
        found.append("it isn't on its wheels at the end")
    elif end[12] < before[12]:
        found.append(f"it ends on {int(end[12])} of the {int(before[12])} wheels it came on")
    for column, what in ((4, "nose"), (5, "roll")):
        if abs(end[column] - before[column]) > LEVEL:
            found.append(f"it ends with its {what} at {end[column]:.1f} degrees, and came with it at {before[column]:.1f}")
    return found, (f"its tail meets the wall at tick {int(rows[hit][0])} with {pace * 20:.1f} m/s, {room[hit]:.2f} blocks from it in that row, "
                   f"comes back at {back * 20:.1f} m/s, least upright {upright(worst):.3f}")


def main(lines, options=(), wall=None):
    lines = [line.rstrip("\n") for line in lines]
    results = [json.loads(line[line.index("RESULT {") + 7:]) for line in lines if "RESULT {" in line]
    if not results:
        print("no flight in this log")
        return 1
    failed = False
    for result in results:
        same = all(other == result for other in results if other["run"] == result["run"])
        rows = path(lines, result["run"]) if same else None
        found, measured = tail_faults(result, rows, *wall) if wall else faults(result, rows)
        failed |= bool(found) != ("--expect-fault" in options)
        print(f"{result['run']} {result.get('vehicle', '')}: " + ("; ".join(found) or "no fault found"))
        if measured:
            print(f"   {'wall' if wall else 'flight'}: {measured}")
    print("Not judged here: how it feels to fly.")
    return int(failed)


if __name__ == "__main__":
    told, place = sys.argv[1:], None
    for word in [word for word in told if word.startswith("--tail-wall=")]:
        try:
            face, tail = map(float, word.split("=", 1)[1].split(","))
        except ValueError:
            sys.exit(f"{word}: say where the wall stands and how far behind its place the tail ends, as in --tail-wall=980,4.75")
        place = face, tail
        told.remove(word)
    unknown = set(told) - {"--expect-fault"}
    sys.exit(f"unknown: {', '.join(sorted(unknown))}" if unknown else main(sys.stdin, told, place))
