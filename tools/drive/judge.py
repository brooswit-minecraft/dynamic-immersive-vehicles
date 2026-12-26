#!/usr/bin/env python3
"""Says what went wrong in a drive that ran to its end. Running to the end is no pass by itself.

    python3 tools/drive/judge.py < job.log                 fails when any drive in the log has a fault
    python3 tools/drive/judge.py --expect-fault < job.log  for a build known to be bad: fails when a drive has none
    python3 tools/drive/judge.py --need-joint < job.log    also fails when the log doesn't show the hitch joint through the whole drive

Reads the `RESULT {...}` lines a drive prints, and the joint's own lines when there are any (README.md says what they hold).
A log without a result fails too, and so does a result with a figure missing.
It judges the forces only. How well a trailer recovers and whether a vehicle feels right is for a person to say.
"""
import json
import re
import sys
from math import dist, isfinite

UPRIGHT = .5        # up vector's height, truck and trailer: 60 degrees from level. The test ramp is 14, a car towed by its nose 33.
JACKKNIFE = 90      # degrees between a truck and the trailer it holds
STEP = .5           # blocks in one tick: twice what these drives reach, so more is a throw or a jump, unless the rows show it was driven
JOLT = .05          # blocks per tick by which a driven step may change from one tick to the next: braking hard on the flat stays under .04, throws passed .2
PEDAL = .1          # throttle from which a driver counts as pressing it
SIDEWAYS = .06      # blocks per tick across the trailer's own axle, over two ticks: good drives stay under .03 and Immersive Vehicles alone under .05
MOVED = .5          # blocks a phase has to cover, unless its name says that it may stand
DROVE_ON = 3        # blocks after the last change of hook
UNSEEN = 40         # ticks between two looks at the joint, and from the first and last coupled tick to the nearest one
ROWS = 4            # ticks between two rows: drives print every second tick
EVERY = 2           # that second tick: a jump can hide in any wider gap
NEAR = 10           # ticks by which two looks may miss the phase that built the joint anew: drives look every tenth tick
STANDS = ("still", "stand", "brake", "coast", "park", "unpark", "rest", "end", "none", "engines", "qa-")
LETS_GO, HOOKS_UP = "qa-uncouple", ("qa-recouple", "qa-rehook")
ROLLING = "against a trailer that only rolls"  # what trailer_path.study said about each phase
SLIDE = "sideways at the axle, most per tick"
TICKS = "ticks driven"  # first and last tick of the drive, so a log can be held against what it should show


def number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool) and isfinite(value)


def measured(found, holder, key, what):
    """The figure itself, or a fault and None: a drive nobody measured hasn't passed."""
    value = holder.get(key) if isinstance(holder, dict) else None
    if number(value):
        return value
    found.append(f"{what} wasn't measured: {value}")
    return None


def drive_phases(result):
    """name -> figures, in the order driven."""
    return {name: said for name, said in result.items() if name[:1].isdigit()}


def called(name):
    return name.split(":", 1)[-1]


def path(lines, run):
    """tick -> its row, from the drive's ROW lines, or None when two of them disagree."""
    rows = {}
    for line in lines:
        text = line.split(f"ROW {run} ", 1)[1].strip() if f"ROW {run} " in line else ""
        try:
            row = [float(value) for value in text.split(",")]
        except ValueError:
            continue
        if len(row) > 13 and all(map(isfinite, row)) and rows.setdefault(int(row[0]), row) != row:
            return None
    return rows


def not_driven(rows, result, who, told):
    """Why the rows don't show that a step over the limit was driven, or "" when they do.
    A driven one is reached from everyday speed, and left to it again, bit by bit, on the wheels, with the throttle pressed.
    A throw, a jump and a vehicle put elsewhere change their step at once, however fast it went before."""
    span = result.get(TICKS)
    if not rows or not (isinstance(span, list) and len(span) == 2 and all(map(whole, span))):
        return "no rows show how"
    trailer = who == "trailer"
    place, wheels = (15, 21) if trailer else (1, 12)
    rows = [rows[tick] for tick in sorted(rows) if span[0] <= tick <= span[1]]
    if len(rows) < 3 or any(len(row) <= wheels for row in rows):
        return "no rows show how"
    ticks = [span[0], *(int(row[0]) for row in rows), span[1]]
    gap = next(((a, b) for a, b in zip(ticks, ticks[1:]) if b - a > EVERY), None)
    if gap:
        return f"no rows between tick {gap[0]} and {gap[1]}"
    steps = []  # (blocks moved per tick as a vector, how many blocks that is, ticks, row before, row after)
    for before, after in zip(rows, rows[1:]):
        ticks = after[0] - before[0]
        move = [(b - a) / ticks for a, b in zip(before[place:place + 3], after[place:place + 3])]
        steps.append((move, dist(move, (0, 0, 0)), ticks, before, after))
    # A row every second tick shows the mean of two steps. When they change bit by bit, the greater is at most this far above it.
    hidden = JOLT / 2
    # Any other step can hide one tick that did all the rest of it, while the others went on at the pace of the rows beside it.
    sizes = [step[1] for step in steps]
    peaks = [step[2] * size - (step[2] - 1) * min(sizes[max(i - 1, 0):i + 2]) for i, (step, size) in enumerate(zip(steps, sizes))]
    fast, start = set(), None  # the steps on the way to one that can be over the limit and back, with the slow one before and after
    for i, step in enumerate([*steps, (None, 0)]):
        if step[1] > STEP / 2:
            start = i if start is None else start
        elif start is not None:
            if max(peaks[start:i]) > STEP - hidden:
                fast.update(range(max(start - 1, 0), i + 1))
            start = None
    unpressed = 0
    for i, (move, size, ticks, before, after) in enumerate(steps):
        if i not in fast:
            continue
        tick = f"at tick {int(after[0])}"
        if min(before[wheels], after[wheels]) < 1:
            return f"it has no wheel on the ground {tick}"
        if trailer and min(before[14], after[14]) < 1:
            return f"nothing pulls it {tick}"
        if i - 1 not in fast:
            continue
        change = dist(steps[i - 1][0], move) / ticks
        if change > JOLT:
            return f"its step changes by {change:.2f} blocks at once {tick}"
        if max(before[8], after[8]) < PEDAL:
            unpressed += max(0, size - steps[i - 1][1])
    if steps[0][1] > STEP / 2 or steps[-1][1] > STEP - hidden:
        return "the rows don't show it from everyday speed"
    if unpressed > JOLT:
        return f"it gains {unpressed:.2f} blocks a tick with the throttle off"
    return "" if -.002 <= told - max(step[1] for step in steps) <= hidden else "the rows don't show that step"


def faults(result, rows=None):
    """rows: what path() read of this drive. Without them a step over the limit is always a fault."""
    found = []
    phases = drive_phases(result)
    if all(called(name).startswith(STANDS) for name in phases):
        found.append("nothing was driven")
    for name, said in phases.items():
        up = measured(found, said, "minUp", f"how upright the vehicle stands in '{name}'")
        if up is not None and up < UPRIGHT:
            found.append(f"the driven vehicle tips over in '{name}': up {up}")
        blocks = measured(found, said, "blocks", f"the way driven in '{name}'")
        if blocks is None or called(name).startswith(STANDS):
            continue
        if called(name) == "drive on" and blocks < DROVE_ON:
            found.append(f"doesn't drive on after coupling: {blocks} blocks")
        elif blocks < MOVED:
            found.append(f"doesn't move in '{name}': {blocks} blocks")
    trailer = result.get("trailer")
    if "trailer" in result:
        found += trailer_faults(trailer if isinstance(trailer, dict) else {}, phases)
    steps = result.get("farthest in one tick")
    for who in ["driven vehicle"] + ["trailer"] * ("trailer" in result):
        step = measured(found, steps, who, f"the farthest step of the {who}")
        why = not_driven(rows, result, who, step) if step is not None and step > STEP else ""
        if why:
            found.append(f"the {who} moves {step} blocks in one tick, and {why}")
    return found


def trailer_faults(trailer, phases):
    found = []
    up = measured(found, trailer, "minUp", "how upright the trailer stands")
    if up is not None and up < UPRIGHT:
        found.append(f"the trailer tips over: up {up}")
    changes = [called(name) for name in phases if called(name).startswith((LETS_GO, *HOOKS_UP))]
    coupled = trailer.get("coupled")
    fewest, most = coupled if isinstance(coupled, list) and len(coupled) == 2 and all(map(number, coupled)) else (None, None)
    end = measured(found, trailer, "coupled at the end", "whether the trailer is coupled at the end")
    if most is None:
        found.append(f"whether the trailer is coupled wasn't measured: {coupled}")
    elif most < 1:
        found.append("the trailer was never coupled")
    elif fewest < 1 and not changes:
        found.append("the trailer came off, and nobody let it go")
    let_go = bool(changes) and changes[-1].startswith(LETS_GO)
    if end is not None and most and (end < 1) != let_go:
        found.append("the trailer is still coupled at the end, though it was let go" if let_go else "the trailer isn't coupled at the end")
    # Another hook is another trailer to trailer_path.py: with one, nothing below is measured well enough to excuse a fold.
    rolling = {} if any(change.startswith(HOOKS_UP) for change in changes) else trailer.get(ROLLING) or {}
    slides = {}
    for name, said in rolling.items():
        if isinstance(said, dict):
            slide = measured(found, said, SLIDE, f"the trailer's sideways movement in '{name}'")
            if slide is not None:
                slides[name] = slide
                if slide > SIDEWAYS:
                    found.append(f"the trailer is pushed sideways over its axle in '{name}': {slide} blocks a tick")
    # Any trailer folds when it's pushed back unsteered or turned hard, so a fold counts unless its wheels rolled all the way there.
    folds = trailer.get("sharpest angle in")
    for name in phases:
        angle = measured(found, folds, name, f"the angle between truck and trailer in '{name}'")
        if angle is not None and angle >= JACKKNIFE and slides.get(name, SIDEWAYS + 1) > SIDEWAYS:
            found.append(f"jackknifed: {angle} degrees while coupled in '{name}'")
    return found


JOINT = re.compile(r" (\d+) (?:\S+ )?.*?\bjoint=(\S+) valid=(\w+).*?\bfilters=(\d+)/(\d+)")
OF_RUN = re.compile(r"\bFORCES \S*?([^/\s]+)/?\s*$")


def joint_lines(lines, runs):
    """run -> its own joint lines. With several drives in one log only a `FORCES <folder>/<run>` line above them says whose they are."""
    mine, run = {name: [] for name in runs if runs.count(name) == 1}, runs[0] if len(runs) == 1 else None
    for line in lines:
        head = OF_RUN.search(line)
        if head:
            run = head[1]
        elif run in mine and JOINT.search(line):
            mine[run].append(line)
    return mine


def whole(value):
    return isinstance(value, int) and not isinstance(value, bool)


def towing(lines, run):
    """tick -> trailers held, from the drive's ROW lines, and the ticks two rows disagree on. A line that can't be read is a missing one."""
    held, rows, twice = {}, {}, set()
    for line in lines:
        text = line.split(f"ROW {run} ", 1)[1].strip() if f"ROW {run} " in line else ""
        row = text.split(",")
        if len(row) > 14 and row[0].isdigit() and row[14].isdigit():
            tick = int(row[0])
            if rows.setdefault(tick, text) != text:
                twice.add(tick)
            held[tick] = int(row[14])
    return held, twice


def phase_spans(result):
    """[(name, first tick, last tick)] as the result declares them, or None and what is wrong with that."""
    span = result.get(TICKS)
    if not (isinstance(span, list) and len(span) == 2 and all(map(whole, span)) and span[0] < span[1]):
        return None, f"the result doesn't say from which tick to which it drove: {span}"
    phases = {name: said.get("ticks") if isinstance(said, dict) else None for name, said in drive_phases(result).items()}
    if not all(map(whole, phases.values())) or min(phases.values(), default=0) < 0 or sum(phases.values()) != span[1] - span[0]:
        return None, f"the phases' ticks {list(phases.values())} don't make up the drive from tick {span[0]} to {span[1]}"
    spans, start = [], span[0]
    for name, count in phases.items():
        spans.append((name, start, start + count))
        start += count
    return spans, ""


def holding(held, spans):
    """Whether the trailer was held when it should be: it lets go in a phase that lets it go, comes back in one that couples, never else."""
    found, coupled = [], True
    for name, start, end in spans:
        ticks = [tick for tick in sorted(held) if start < tick <= end or tick == start == spans[0][1]]
        now = [coupled] + [held[tick] > 0 for tick in ticks]
        turns = [tick for tick, before, after in zip(ticks, now, now[1:]) if before != after]
        ends = False if called(name).startswith(LETS_GO) else True if called(name).startswith(HOOKS_UP) else coupled
        allowed = 0 if not called(name).startswith((LETS_GO, *HOOKS_UP)) else 2 if ends and coupled else int(ends != coupled)
        if len(turns) > allowed:
            what = "comes off" if held[turns[allowed]] < 1 else "is coupled"
            found.append(f"the trailer {what} at tick {turns[allowed]} in '{name}', and nobody asked for it")
        elif ticks and end - ticks[-1] <= ROWS and now[-1] != ends:
            found.append(f"the trailer {'is still held' if now[-1] else 'is not coupled'} at the end of '{name}'")
        coupled = ends
    return found


def against_result(held, trailer):
    """What the result says of the coupling against the rows of the same ticks: faults, and what no row shows."""
    said, end = trailer.get("coupled"), trailer.get("coupled at the end")
    rows = [min(held.values()), max(held.values())]
    if not (isinstance(said, list) and len(said) == 2 and all(map(number, said)) and number(end)):
        return [], ""  # trailer_faults has said so
    found = []
    if rows[0] < said[0] or rows[1] > said[1]:
        found.append(f"the result says that {said} trailers were held, the rows say {rows}")
    if (held[max(held)] > 0) != (end > 0):
        found.append(f"the result says that {end} trailers were held at the end, the last row says {held[max(held)]}")
    return found, "" if found or rows == said else f"the result says that {said} trailers were held, the rows only show {rows}"


def new_joints(seen, stretches, spans):
    """Every joint built anew has to belong to a phase that couples, and every such phase to a new joint."""
    found, unseen = [], ""
    hooks = [phase for phase in spans if called(phase[0]).startswith(HOOKS_UP)]
    for before, after in zip(seen, seen[1:]):
        if before[1] == after[1]:
            continue
        old, new = int(before[0]), int(after[0])
        if any(old < first <= new for first, _ in stretches[1:]):  # it wasn't held in between, so this is when it was built
            old = max(old, max(last for _, last in stretches if last < new))
            old = max([old] + [first - ROWS for first, _ in stretches if first <= new])
        while hooks and hooks[0][2] <= old:
            unseen = unseen or f"no look shows the new joint of '{hooks[0][0]}'"
            hooks.pop(0)
        if not hooks or new < hooks[0][1]:
            found.append(f"the hitch joint was built anew between tick {old} and {new}, and nobody asked for it")
            continue
        name, start, end = hooks.pop(0)
        if old < start - NEAR or new > end + NEAR:
            unseen = unseen or f"the looks at tick {old} and {new} don't show that the joint was built anew in '{name}'"
    return found, unseen or (f"no look shows the new joint of '{hooks[0][0]}'" if hooks else "")


def joint_check(lines, mine, result):
    """The hitch joint itself, while the trailer is coupled: one joint, whole, until somebody couples again.
    Gives the faults, and what the log doesn't show ("" only when rows and joint cover the whole drive and agree with the result).
    Rows and looks from before or after the declared drive prove nothing about it, and don't count."""
    held, twice = towing(lines, result["run"])
    spans, unseen = phase_spans(result)
    found = []
    inside = (lambda tick: spans[0][1] <= tick <= spans[-1][2]) if spans else lambda tick: True
    held = {tick: held[tick] for tick in sorted(held) if inside(tick)}
    looks = sorted({match.groups() for match in map(JOINT.search, mine) if match and inside(int(match[1]))}, key=lambda s: int(s[0]))
    if spans and held:
        found += holding(held, spans)
        told, unshown = against_result(held, result["trailer"])
        found += told
        ticks = [spans[0][1], *held, spans[-1][2]]
        gap = next((f"no rows between tick {a} and {b}" for a, b in zip(ticks, ticks[1:]) if b - a > ROWS), "")
        unseen = gap or unshown
    stretches = []
    for before, tick in zip([None, *held], held):
        if held[tick] > 0:
            if before is None or held[before] < 1:
                stretches.append([tick, tick])
            stretches[-1][1] = tick
    seen = [look for look in looks if any(first <= int(look[0]) <= last for first, last in stretches)]
    if not seen:
        return found, "the hitch joint isn't in this log"
    for first, last in stretches:
        own = [int(look[0]) for look in seen if first <= int(look[0]) <= last]
        for before, after in zip([first, *own], [*own, last]):
            if after - before > UNSEEN or not own:
                unseen = unseen or f"the hitch joint isn't in this log between tick {before} and {after}"
    twice = sorted(filter(inside, twice)) + [int(a[0]) for a, b in zip(looks, looks[1:]) if a[0] == b[0]]
    if twice:
        found.append(f"the log contradicts itself at tick {min(twice)}")
    broken = next((s for s in seen if s[2] != "true"), None)
    if broken:
        found.append(f"the hitch joint is broken at tick {broken[0]}")
    touching = next((s for s in seen if s[3] != s[4]), None)
    if touching:
        found.append(f"only {touching[3]} of {touching[4]} contacts between truck and trailer are off at tick {touching[0]}")
    # the joint may still stand in the row that first shows the trailer loose
    before, after = (lambda tick: [held[t] for t in range(tick - ROWS, tick + 1) if t in held]), (lambda tick: [held[t] for t in range(tick, tick + ROWS + 1) if t in held])
    loose = lambda tick: before(tick) and after(tick) and max(before(tick)) < 1 and after(tick)[0] < 1
    stray = next((s[0] for s in looks if loose(int(s[0]))), None)
    if stray:
        found.append(f"there is a hitch joint at tick {stray}, but no trailer is held")
    if spans:
        built, unshown = new_joints(seen, stretches, spans)
        unseen = unseen or unshown
        return found + built, unseen
    rebuilt = sum(a[1] != b[1] for a, b in zip(seen, seen[1:]))
    asked = sum(called(name).startswith(HOOKS_UP) for name in drive_phases(result))
    if rebuilt > asked:
        found.append(f"the hitch joint was built anew {rebuilt} times, {asked} of them asked for")
    return found, unseen


def course(result):
    """How far the trailer strays from one that only rolls. A measurement to compare drives with, not a limit."""
    rolling = (result.get("trailer") or {}).get(ROLLING) or {}
    off = {name: said.get("farthest from it") for name, said in rolling.items() if isinstance(said, dict)}
    off = {name: value for name, value in off.items() if number(value)}
    worst = max(off, key=off.get, default=None)
    return worst and f"at most {off[worst]} degrees from a trailer that only rolls, in '{worst}'"


def main(lines, options=()):
    lines = [line.rstrip("\n") for line in lines]
    results = [json.loads(line[line.index("RESULT {") + 7:]) for line in lines if "RESULT {" in line]
    if not results:
        print("no drive in this log")
        return 1
    expect_fault, failed = "--expect-fault" in options, False
    joints = joint_lines(lines, [result["run"] for result in results])
    for result in results:
        same = [other for other in results if other["run"] == result["run"]]
        found, unseen = faults(result, path(lines, result["run"]) if all(other == result for other in same) else None), ""
        if "trailer" in result:
            broken, unseen = joint_check(lines, joints.get(result["run"], []), result)
            found += broken + [unseen] * bool(unseen and "--need-joint" in options)
        failed |= bool(found) != expect_fault
        print(f"{result['run']} {result.get('vehicle', '')}: " + ("; ".join(found) or "no fault found"))
        if unseen:
            print(f"   unverified: {unseen}")
        if course(result):
            print(f"   course: {course(result)}")
    print("Not judged here: how well a trailer recovers, and how it feels to drive.")
    return int(failed)


if __name__ == "__main__":
    unknown = set(sys.argv[1:]) - {"--expect-fault", "--need-joint"}
    sys.exit(f"unknown: {', '.join(sorted(unknown))}" if unknown else main(sys.stdin, sys.argv[1:]))
