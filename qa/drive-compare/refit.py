"""Judges a standing vehicle whose skids or wheels come off and go on again. It never drives, so judge.py has nothing to say.

Reads what QuadTrace (server, REFITTICK), DriveProbe (client, REFITSEEN) and patch_life (DIVT L build/remove) print."""
import re
from math import dist

LEANS = {"slope": 20}  # degrees; the ground there leans 14
LEVEL = 5
AWAY = .5     # blocks along the ground, from the first tick with the skids on to the last
STILL = .005  # blocks in the last tick
PRESSED = .03  # the same under the low roof, which the skids' own springs hold the hull against
APART = .05   # blocks between where server and client have it at the end
SOON = 5      # ticks after a part goes off or on in which the body may be built anew


def refit(name, server, client):
    ticks, found = {}, []
    for line in server:
        if "REFITTICK " in line:
            state, since, at, now, *figures = line.split("REFITTICK ", 1)[1].replace("server=", "").replace("world=", "").split()
            ticks.setdefault(state, []).append((int(since), int(at), int(now), *map(float, figures)))
    seen = [(int(m[1]), *map(float, m[2].split())) for m in (re.search(r"REFITSEEN world=(\d+) (.*)", line) for line in client) if m]
    bodies = [(int(m[1]), m[2]) for m in (re.search(r"DIVT L (\d+) (.*?(?:build|remove|again) .*)", line) for line in server) if m]
    wanted = [state for state in ticks if state.startswith("on-")]
    if len(wanted) != 5:
        found.append(f"only {wanted} were tried")
    starts = {state: rows[0][1] for state, rows in ticks.items()}
    if starts:
        last = max(row[1] for rows in ticks.values() for row in rows)
        for at, what in bodies:
            if min(starts.values()) <= at <= last:
                state = max((s for s in starts if starts[s] <= at), key=starts.get)
                print(f"REFITBODY {name} {state} +{at - starts[state]} {what[:200]}")
                if at - starts[state] > SOON:
                    found.append(f"the body changes {at - starts[state]} ticks into {state}")
    for state in wanted:
        where, rows = state[3:], ticks[state]
        steps = [(dist(a[3:6], b[3:6]), b[0]) for a, b in zip(rows, rows[1:]) if b[0] == a[0] + 1]
        before = ticks.get("off-" + where, [])[-1:]
        for row in before + rows[:12] + rows[-1:]:
            there = [s for s in seen if s[0] <= row[2]][-1:]
            print(f"REFITROW {name} {state} {row[0]} server {row[3]:.3f} {row[4]:.3f} {row[5]:.3f} nose {row[6]:.2f} roll {row[7]:.2f} | client {there[0][1:] if there else None}")
        first, end = rows[0], rows[-1]
        lean = max(max(abs(row[6]), abs(row[7])) for row in rows)
        away = dist((first[3], first[5]), (end[3], end[5]))
        there = [s for s in seen if s[0] <= end[2] + 1][-1:]
        apart = dist(there[0][1:4], end[3:6]) if there else float("inf")
        says = [(lean > LEANS.get(where, LEVEL), f"leans {lean:.1f} degrees"), (away > AWAY, f"ends {away:.2f} blocks away"),
                (steps[-1][0] > (PRESSED if where == "roof" else STILL), f"still moves {steps[-1][0]:.3f} blocks a tick"), (apart > APART, f"client and server are {apart:.3f} blocks apart")]
        most = max(steps)
        print(f"REFITSUM {name} {where}: height {before[0][4] if before else float('nan'):.3f} -> {end[4]:.3f}, highest {max(r[4] for r in rows):.3f}, way {sum(s for s, _ in steps):.3f}, most in one tick {most[0]:.3f} at {most[1]}, "
              f"last over .01 at {max((t for s, t in steps if s > .01), default=0)}; " + ", ".join(text for _, text in says))
        found += [f"{where}: {text}" for bad, text in says if bad]
    return found
