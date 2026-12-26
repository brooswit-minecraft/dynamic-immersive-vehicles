#!/usr/bin/env python3
"""Does a trailer fold by itself, or does the coupling fold it?

A trailer whose wheels only roll can't move sideways at its axle, so its whole course follows from the path of its hook.
Pulled, it straightens. Pushed back, every angle grows by itself, about e times per hook-to-axle length, so a short trailer
folds soonest. This finds hitch, hook and axle from the measured positions alone (no pack data needed), rolls such a trailer
along the same path, and says how far the real one is from it. A coupling that twists or drags the trailer shows as sideways
movement at the axle.

    python3 tools/drive/trailer_path.py < job.log    the ROW lines of a drive, split where the truck changed direction
"""
import sys
from math import atan2, cos, degrees, hypot, radians, sin


def least_squares(rows, right):
    """The two unknowns that fit rows * unknowns = right best."""
    aa, ab, bb = (sum(r[i] * r[j] for r in rows) for i, j in ((0, 0), (0, 1), (1, 1)))
    ar, br = (sum(r[i] * value for r, value in zip(rows, right)) for i in (0, 1))
    det = aa * bb - ab * ab
    return ((ar * bb - br * ab) / det, (aa * br - ab * ar) / det) if abs(det) > 1e-9 else None


def turned(a, b):
    return atan2(sin(b - a), cos(b - a))


def slides(steps, axle):
    """Blocks per tick sideways at the axle, each over two ticks or more: a tick that puts back the tick before is a tremble, no slide."""
    for i, (_, side, turn, _, ticks) in enumerate(steps):
        way = side + axle * turn
        if ticks < 2 and i + 1 < len(steps):
            way, ticks = way + steps[i + 1][1] + axle * steps[i + 1][2], ticks + steps[i + 1][4]
        if ticks > 1 or len(steps) == 1:
            yield abs(way) / ticks


def study(track, spans):
    """track: (tick, x, z, yaw, trailer x, trailer z, trailer yaw) while coupled, angles in degrees.
    spans: name -> (first tick, last tick). Gives {} when the trailer never turned, since its hook can't be found then."""
    way = [(t, x, z, radians(yaw), tx, tz, radians(tyaw)) for t, x, z, yaw, tx, tz, tyaw in track]
    rows, right = [], []
    for _, x, z, yaw, tx, tz, tyaw in way:  # truck + hitch * its nose = trailer + hook * its nose
        rows += [(sin(yaw), -sin(tyaw)), (cos(yaw), -cos(tyaw))]
        right += [tx - x, tz - z]
    ends = least_squares(rows, right)
    if ends is None:
        return {}
    hitch, hook = ends
    steps = []  # tick, sideways, turned and ahead since the row before, ticks between them
    for p, q in zip(way, way[1:]):
        if q[0] - p[0] <= 4:
            nose, dx, dz = p[6] + turned(p[6], q[6]) / 2, q[4] - p[4], q[5] - p[5]
            steps.append((q[0], dx * cos(nose) - dz * sin(nose), turned(p[6], q[6]), dx * sin(nose) + dz * cos(nose), q[0] - p[0]))
    # A point z ahead of the trailer's origin moves sideways + z * turned. The axle is where that stays nearest to zero.
    spin = sum(turn * turn for _, _, turn, _, _ in steps)
    if spin < 1e-9:
        return {}
    axle = -sum(side * turn for _, side, turn, _, _ in steps) / spin
    out = {"hitch z": round(hitch, 2), "hook z": round(hook, 2), "axle z": round(axle, 2), "hook to axle": round(hook - axle, 2)}
    for name, (first, last) in spans.items():
        part = [w for w in way if first <= w[0] <= last]
        mine = [step for step in steps if first < step[0] <= last]
        if len(part) < 3 or not mine:
            continue
        fold = [degrees(turned(w[3], w[6])) for w in part]
        start = next((i for i, angle in enumerate(fold) if abs(angle) >= 1), 0)  # below 1 degree the start itself is noise
        path = [(w[1] + hitch * sin(w[3]), w[2] + hitch * cos(w[3])) for w in part]
        rolled, off = part[start][6], 0
        for i in range(start + 1, len(part)):
            dx, dz = path[i][0] - path[i - 1][0], path[i][1] - path[i - 1][1]
            for _ in range(8):  # small steps: a folding trailer turns fast
                rolled += (dx * cos(rolled) - dz * sin(rolled)) / 8 / (hook - axle)
            off = max(off, abs(degrees(turned(rolled, part[i][6]))))
        out[name] = {"blocks": round(sum(step[3] for step in mine), 2), "angle": [round(fold[0], 2), round(fold[-1], 1)],
                     "rolling trailer ends at": round(degrees(turned(part[-1][3], rolled)), 1), "farthest from it": round(off, 1),
                     "sideways at the axle, most per tick": round(max(slides(mine, axle)), 4)}
    return out


def by_direction(track):
    """Spans between the changes from forward to back, for a log without the driver's own phases."""
    spans, first, ahead = {}, track[0][0], None
    for p, q in zip(track, track[1:]):
        moved = (q[1] - p[1]) * sin(radians(q[3])) + (q[2] - p[2]) * cos(radians(q[3]))
        if abs(moved) >= .02 and (moved > 0) != ahead:
            if ahead is not None:
                spans[f"{'forward' if ahead else 'back'} from {first}"] = (first, p[0])
            first, ahead = p[0], moved > 0
    spans[f"{'forward' if ahead else 'back'} from {first}"] = (first, track[-1][0])
    return spans


def tracks(lines):
    """ROW <run> tick,x,y,z,nose,roll,yaw,speed,throttle,brake,gear,rpm,grounded,steer,towing,trailer x,y,z,nose,roll,yaw,grounded"""
    runs = {}
    for line in lines:
        if "ROW " in line and line.count(",") >= 21:
            name, row = line.split("ROW ", 1)[1].split()
            row = row.split(",")
            if int(row[14]) > 0:
                runs.setdefault(name, []).append((int(row[0]), *(float(row[i]) for i in (1, 3, 6, 15, 17, 20))))
    return runs


if __name__ == "__main__":
    for run, driven in tracks(sys.stdin).items():
        print(run)
        for what, said in study(driven, by_direction(driven)).items():
            print("  ", what, said)
