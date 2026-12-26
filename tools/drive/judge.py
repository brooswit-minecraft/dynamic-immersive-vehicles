#!/usr/bin/env python3
"""Says what went wrong in a drive that ran to its end. Running to the end is no pass by itself.

    python3 tools/drive/judge.py < job.log                 fails when any drive in the log has a fault
    python3 tools/drive/judge.py --expect-fault < job.log  for a build known to be bad: fails when a drive has none
    python3 tools/drive/judge.py --need-joint < job.log    also fails when the log doesn't show the hitch joint all the way

Reads the `RESULT {...}` lines a drive prints, and the joint's own lines when there are any (README.md says what they hold).
A log without a result fails too, and so does a result with a figure missing.
It judges the forces only. How well a trailer recovers and whether a vehicle feels right is for a person to say.
"""
import json
import re
import sys
from bisect import bisect
from math import isfinite

UPRIGHT = .5        # up vector's height, truck and trailer: 60 degrees from level. The test ramp is 14, a car towed by its nose 33.
JACKKNIFE = 90      # degrees between a truck and the trailer it holds
STEP = .5           # blocks in one tick: twice what these drives reach, so more is a throw or a jump
SIDEWAYS = .06      # blocks per tick across the trailer's own axle, over two ticks: good drives stay under .03 and Immersive Vehicles alone under .05
MOVED = .5          # blocks a phase has to cover, unless its name says that it may stand
DROVE_ON = 3        # blocks after the last change of hook
UNSEEN = 40         # ticks between two looks at the joint
STANDS = ("still", "stand", "brake", "coast", "park", "unpark", "rest", "end", "none", "engines", "qa-")
LETS_GO, HOOKS_UP = "qa-uncouple", ("qa-recouple", "qa-rehook")
ROLLING = "against a trailer that only rolls"  # what trailer_path.study said about each phase
SLIDE = "sideways at the axle, most per tick"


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


def faults(result):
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
        if step is not None and step > STEP:
            found.append(f"the {who} moves {step} blocks in one tick")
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


def joint_check(lines, mine, result):
    """The hitch joint itself, while the trailer is coupled: one joint, whole, until somebody couples again.
    Gives the faults, and what the log doesn't show ("" when it shows the whole drive)."""
    rows = [line.split(f"ROW {result['run']} ", 1)[1].split(",") for line in lines if f"ROW {result['run']} " in line]
    held = [int(row[0]) for row in rows if len(row) > 14 and int(row[14]) > 0]
    seen = sorted({match.groups() for match in map(JOINT.search, mine) if match and held and held[0] <= int(match[1]) <= held[-1]}, key=lambda s: int(s[0]))
    if not seen:
        return [], "the hitch joint isn't in this log"
    found = []
    broken = next((s for s in seen if s[2] != "true"), None)
    if broken:
        found.append(f"the hitch joint is broken at tick {broken[0]}")
    touching = next((s for s in seen if s[3] != s[4]), None)
    if touching:
        found.append(f"only {touching[3]} of {touching[4]} contacts between truck and trailer are off at tick {touching[0]}")
    rebuilt = sum(a[1] != b[1] for a, b in zip(seen, seen[1:]))
    asked = sum(called(name).startswith(HOOKS_UP) for name in drive_phases(result))
    if rebuilt > asked:
        found.append(f"the hitch joint was built anew {rebuilt} times, {asked} of them asked for")
    looks = [int(s[0]) for s in seen]
    for tick in held:
        near = bisect(looks, tick)
        if min(abs(tick - look) for look in looks[max(0, near - 1):near + 1]) > UNSEEN:
            return found, f"the hitch joint isn't in this log around tick {tick}"
    return found, ""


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
        found, unseen = faults(result), ""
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
