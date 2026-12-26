#!/usr/bin/env python3
"""Says what went wrong in a drive that ran to its end. Running to the end is no pass by itself.

    python3 tools/drive/judge.py < job.log                 fails when any drive in the log has a fault
    python3 tools/drive/judge.py --expect-fault < job.log  for a build known to be bad: fails when a drive has none

Reads the `RESULT {...}` lines a drive prints, and the joint's own lines when there are any (README.md says what they hold).
A log without a result fails too.
It judges the forces only. Whether a vehicle feels right is for a person to say.
"""
import json
import re
import sys

UPRIGHT = .5        # up vector's height, truck and trailer: 60 degrees from level. The test ramp is 14, a car towed by its nose 33.
JACKKNIFE = 90      # degrees between a truck and the trailer it holds
STEP = .5           # blocks in one tick: twice what these drives reach, so more is a throw or a jump
SIDEWAYS = .06      # blocks per tick across the trailer's own axle: good drives and Immersive Vehicles alone stay under .05, dragged trailers pass .1
DROVE_ON = 3        # blocks after the last change of hook
ROLLING = "against a trailer that only rolls"  # what trailer_path.study said about each phase
SLIDE = "sideways at the axle, most per tick"


def faults(result):
    found = []
    phases = {name: said for name, said in result.items() if isinstance(said, dict) and name[0].isdigit()}
    if not phases:
        found.append("nothing was driven")
    for name, said in phases.items():
        if said["minUp"] < UPRIGHT:
            found.append(f"the driven vehicle tips over in '{name}': up {said['minUp']}")
    trailer = result.get("trailer")
    if trailer:
        found += trailer_faults(trailer, phases)
    for who, step in result.get("farthest in one tick", {}).items():
        if step > STEP:
            found.append(f"the {who} moves {step} blocks in one tick")
    for name, said in phases.items():
        if name.endswith(":drive on") and said["blocks"] < DROVE_ON:
            found.append(f"doesn't drive on after coupling: {said['blocks']} blocks")
    return found


def trailer_faults(trailer, phases):
    found = []
    if trailer["minUp"] < UPRIGHT:
        found.append(f"the trailer tips over: up {trailer['minUp']}")
    if trailer["coupled"][1] < 1:
        found.append("the trailer was never coupled")
    recoupled = any("qa-recouple" in name for name in phases)
    if recoupled and trailer.get("coupled at the end") == 0:
        found.append("the trailer isn't coupled at the end")
    # Another hook is another trailer to trailer_path.py: with one, nothing below is measured well enough to excuse a fold.
    rolling = {} if recoupled else {name: said for name, said in trailer.get(ROLLING, {}).items() if isinstance(said, dict)}
    slides = {name: said[SLIDE] for name, said in rolling.items()}
    for name, slide in slides.items():
        if slide > SIDEWAYS:
            found.append(f"the trailer is pushed sideways over its axle in '{name}': {slide} blocks in one tick")
    # Any trailer folds when it's pushed back unsteered or turned hard, so a fold counts unless its wheels rolled all the way there.
    where = trailer.get("sharpest angle in") or {"the drive": trailer.get("sharpest angle while coupled", 0)}
    for name, angle in where.items():
        if angle >= JACKKNIFE and slides.get(name, SIDEWAYS + 1) > SIDEWAYS:
            found.append(f"jackknifed: {angle} degrees while coupled in '{name}'")
    return found


JOINT = re.compile(r" (\d+) (?:\S+ )?.*?\bjoint=(\S+) valid=(\w+).*?\bfilters=(\d+)/(\d+)")


def joint_faults(lines, result):
    """The hitch joint itself, from its coupling to the last row of the drive: one joint, whole, until somebody couples again."""
    ticks = [int(line.split(f"ROW {result['run']} ", 1)[1].split(",")[0]) for line in lines if f"ROW {result['run']} " in line]
    seen = sorted({tuple(match.groups()) for match in map(JOINT.search, lines) if match and ticks and ticks[0] <= int(match[1]) <= ticks[-1]}, key=lambda s: int(s[0]))
    found = []
    broken = next((s for s in seen if s[2] != "true"), None)
    if broken:
        found.append(f"the hitch joint is broken at tick {broken[0]}")
    touching = next((s for s in seen if s[3] != s[4]), None)
    if touching:
        found.append(f"only {touching[3]} of {touching[4]} contacts between truck and trailer are off at tick {touching[0]}")
    rebuilt = sum(a[1] != b[1] for a, b in zip(seen, seen[1:]))
    asked = sum("qa-recouple" in name or "qa-rehook" in name for name in result)
    if rebuilt > asked:
        found.append(f"the hitch joint was built anew {rebuilt} times, {asked} of them asked for")
    return found


def main(lines, expect_fault):
    lines = list(lines)
    results = [json.loads(line[line.index("RESULT {") + 7:]) for line in lines if "RESULT {" in line]
    if not results:
        print("no drive in this log")
        return 1
    failed = False
    for result in results:
        found = faults(result) + (joint_faults(lines, result) if len(results) == 1 else [])
        failed |= bool(found) != expect_fault
        print(f"{result['run']} {result.get('vehicle', '')}: " + ("; ".join(found) or "no fault found"))
    return int(failed)


if __name__ == "__main__":
    sys.exit(main(sys.stdin, "--expect-fault" in sys.argv[1:]))
