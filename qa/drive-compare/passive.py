"""Does a trailer fold by itself, or does the coupling fold it?

A trailer that only rolls after its hook can't slide sideways at its axle, so its whole course follows from the hook's
path: forward it straightens, backward every angle grows by itself, e times per hook-to-axle length. This finds the
hitch, hook and axle from the measured positions alone (no pack data), rolls such a trailer along the same path and
says how far the real one is from it. A coupling that adds a twist of its own shows as sideways sliding at the axle.
    python3 passive.py < job.log    judges the ROW lines of an earlier drive
"""
import sys
from math import atan2, cos, degrees, exp, hypot, radians, sin


def solve(rows, right):
    """Least squares for two unknowns."""
    aa = sum(a * a for a, b in rows); ab = sum(a * b for a, b in rows); bb = sum(b * b for a, b in rows)
    ar = sum(a * r for (a, b), r in zip(rows, right)); br = sum(b * r for (a, b), r in zip(rows, right))
    det = aa * bb - ab * ab
    return (ar * bb - br * ab) / det, (aa * br - ab * ar) / det


def study(track, spans):
    """track: (tick, x, z, yaw, trailer x, trailer z, trailer yaw) while coupled, in degrees; spans: name -> (first tick, last tick)."""
    way = [(t, x, z, radians(a), tx, tz, radians(b)) for t, x, z, a, tx, tz, b in track]
    rows, right = [], []
    for _, x, z, a, tx, tz, b in way:  # truck + hitch * its nose = trailer + hook * its nose
        rows += [(sin(a), -sin(b)), (cos(a), -cos(b))]
        right += [tx - x, tz - z]
    hitch, hook = solve(rows, right)
    turn = lambda a, b: atan2(sin(b - a), cos(b - a))
    steps = []
    for p, q in zip(way, way[1:]):
        if q[0] - p[0] > 4:
            continue
        mid = p[6] + turn(p[6], q[6]) / 2
        dx, dz = q[4] - p[4], q[5] - p[5]
        steps.append((q[0], dx * cos(mid) - dz * sin(mid), turn(p[6], q[6]), dx * sin(mid) + dz * cos(mid), q[0] - p[0]))
    # Sideways step at a point z ahead of the trailer's origin: side + z * turned. The axle is where that stays nearest zero.
    axle = -sum(s * r for _, s, r, _, _ in steps) / max(1e-12, sum(r * r for _, _, r, _, _ in steps))
    length = hook - axle
    out = {"hitch z": round(hitch, 2), "hook z": round(hook, 2), "axle z": round(axle, 2), "hook to axle": round(length, 2)}
    for name, (first, last) in spans.items():
        part = [w for w in way if first <= w[0] <= last]
        mine = [s for s in steps if first < s[0] <= last]
        if len(part) < 3 or sum(abs(s[3]) for s in mine) < 1:
            continue
        angle = lambda w: degrees(turn(w[3], w[6]))
        began = next((i for i, w in enumerate(part) if abs(angle(w)) >= 1), 0)  # below 1 degree the start itself is noise
        rolled, worst, at = part[began][6], 0, []
        path = [(w[1] + hitch * sin(w[3]), w[2] + hitch * cos(w[3])) for w in part]
        for i in range(began + 1, len(part)):
            for k in range(8):  # small steps: the angle can turn fast
                dx, dz = ((path[i][j] - path[i - 1][j]) / 8 for j in (0, 1))
                rolled += (dx * cos(rolled) - dz * sin(rolled)) / length
            off = abs(degrees(turn(rolled, part[i][6])))
            worst = max(worst, off)
        gone = sum(hypot(path[i][0] - path[i - 1][0], path[i][1] - path[i - 1][1]) for i in range(began + 1, len(part)))
        out[name] = {"blocks": round(sum(s[3] for s in mine), 2), "angle": [round(angle(part[0]), 2), round(angle(part[-1]), 1)],
                     "rolling trailer ends at": round(degrees(turn(part[-1][3], rolled)), 1), "farthest from it": round(worst, 1), "judged over": round(gone, 2),
                     "sideways at the axle, most per tick": round(max(abs(s[1] + axle * s[2]) / s[4] for s in mine), 4)}
    return out


if __name__ == "__main__":
    runs, spans = {}, {}
    for line in sys.stdin:
        if " ROW " in line:
            name, row = line.split(" ROW ", 1)[1].split()
            r = row.split(",")
            if int(r[14]) > 0:
                runs.setdefault(name, []).append((int(r[0]), *(float(r[i]) for i in (1, 3, 6, 15, 17, 20))))
    for name, track in runs.items():
        cuts, first = {}, track[0][0]  # split where it changes direction
        ahead = None
        for p, q in zip(track, track[1:]):
            v = (q[1] - p[1]) * sin(radians(q[3])) + (q[2] - p[2]) * cos(radians(q[3]))
            now = None if abs(v) < .02 else v > 0
            if now is not None and now != ahead:
                if ahead is not None:
                    cuts[f"{'forward' if ahead else 'back'} from {first}"] = (first, p[0])
                first, ahead = p[0], now
        cuts[f"{'forward' if ahead else 'back'} from {first}"] = (first, track[-1][0])
        print(name, study(track, cuts))
