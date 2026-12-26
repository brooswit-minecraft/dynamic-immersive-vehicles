"""Holds where the client has a vehicle against where the server has it, over a drive in which a body is built anew or handed back.
QuadTrace prints SEENTICK every server tick, DriveProbe SEENROW every client tick; both name the world's time."""
import re
from math import dist

ONE = re.compile(r"(?:SEENTICK|SEENROW) world=(\d+) (\S+) (.*)")


def told(name, server, client):
    for line in server:
        if re.search(r"DIVT (HANDBACK|NEWBODY)|REFITTOW|TOWGAP", line):
            print(f"SEEN {name} " + re.sub(r"^.*?(DIVT|QUAD) ", "", line)[:160])
    places = {}
    for side, lines in (("server", server), ("client", client)):
        for line in lines:
            m = ONE.search(line)
            if m:
                places.setdefault(m[2], {"server": {}, "client": {}})[side][int(m[1])] = [float(x) for x in m[3].split()]
    for who, both in places.items():
        for side, rows in both.items():
            steps = [(dist(rows[a][:3], rows[b][:3]), b) for a, b in zip(sorted(rows), sorted(rows)[1:])]
            print(f"SEEN {name} {who} {side}: {len(rows)} ticks, farthest in one tick " + " ".join(f"{far:.3f}@{at}" for far, at in sorted(steps, reverse=True)[:4]))
        if not both["client"] or not both["server"]:
            continue
        still = 0  # wherever the server stood for 15 ticks, the client has had time to arrive
        times = sorted(both["server"])
        shown = None
        for i in range(15, len(times)):
            now = both["server"][times[i]]
            still = still + 1 if dist(now[:3], both["server"][times[i - 1]][:3]) < .0005 else 0
            at = both["client"].get(times[i])
            if still >= 15 and at and (shown is None or times[i] - shown >= 40 or i == len(times) - 1):
                shown = times[i]
                turn = max(abs((a - b + 180) % 360 - 180) for a, b in zip(now[3:6], at[3:6]))
                print(f"SEEN {name} {who} stands at {times[i]}: client and server {dist(now[:3], at[:3]):.4f} blocks and {turn:.3f} degrees apart, server {now[:3]}")
        last = max(both["server"]), max(both["client"])
        a, b = both["server"][last[0]], both["client"][last[1]]
        print(f"SEEN {name} {who} END: {dist(a[:3], b[:3]):.4f} blocks apart, server {a} client {b}")
