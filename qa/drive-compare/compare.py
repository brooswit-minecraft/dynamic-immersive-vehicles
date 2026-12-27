#!/usr/bin/env python3
"""THROWAWAY, branch claude/quad-drive-compare only: never merge.

Drives one vehicle over the same flat ground with Immersive Vehicles alone, with the current
Dynamic Immersive Vehicles release and with the pull request's build: hold W up to a set speed,
then hold S until it stands still. Uses the drive test kept in the Sickos repository, read only.
"""
from __future__ import annotations

import argparse, csv, json, os, re, shutil, subprocess, sys, threading, time, traceback
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, os.environ["SICKOS_SCRIPTS"])
import prove_sickos_client as client  # noqa: E402
import prove_sickos_world as world  # noqa: E402
import sickos_pack  # noqa: E402
import quad_trace as old  # noqa: E402
from active_suite import SuiteError, require  # noqa: E402
import trailer_path
from judge import faults  # noqa: E402
from refit import refit  # noqa: E402
from seen import told  # noqa: E402

DEBUG = "-Ddiv.debugGroundContact=true -Ddiv.debugGroundContactTicks=1600"
SETTINGS = "dynamic-immersive-vehicles.json"
TARGET, STOPPED = 0.35, 0.015  # blocks per tick, from the real position
# name: (which DIV jar, extra settings for the vehicle)
RUNS = {"pack-1": ("new", "pack"), "iv-1": (None, None), "base-1": ("base", None), "base-2": ("base", None), "base-bare": ("base", "bare"),
        "new-1": ("new", None), "new-4": ("new", None), "new-5": ("new", None), "hold-1": ("hold", None), "new-2": ("new", None), "new-3": ("new", None), "new-bare": ("new", "bare"),
        "reload-1": ("new", "reload"), "reload-2": ("new", "reload-back")}
# A run may end in @scene: the same build on a ramp. x of the lane's middle, layers per block of its ramp.
SCENES = {"ramp": (100, (4, 8, 12, 16), False), "hill": (100, (4, 8, 12, 16), "hill"), "hillcare": (100, (4, 8, 12, 16), "hillcare"), "crest": (100, (4, 8, 12, 16), "crest"), "crestgo": (100, (4, 8, 12, 16), "crestgo"), "cresttruck": (100, (4, 8, 12, 16), "cresttruck"), "crestheld": (100, (4, 8, 12, 16), "crestheld"), "crestgone": (100, (4, 8, 12, 16), "crestgone"), "rampsteer": (100, (4, 8, 12, 16), True), "downhold": (100, (4, 8, 12, 16), "downhold"), "downtry": (100, (4, 8, 12, 16), "downtry"),
          # An aircraft's own plans (QuadTrace.fly).
          "fly": (171, (), "fly"), "turn": (171, (), "turn"), "taxi": (171, (), "taxi"), "gear": (171, (), "gear"), "hover": (171, (), "hover"), "refit": (171, (), "refit"), "dense": (171, (), "dense"), "tail": (130, (2, 3, 5, 6, 8, 10, 11, 13, 14, 16), "tail"),
          "handback": (171, (), "handback"), "refittow": (171, (), "refittow"), "towleave": (171, (), "towleave"),
          "back": (171, (), "back"), "recover": (171, (), "recover"), "steep": (245, (8, 16), False), "steepsteer": (245, (8, 16), True),
          # Full throttle all the way: from the usual start, and from a standstill 6 blocks before the ramp.
          "steepfull": (245, (8, 16), False), "steepnear": (245, (8, 16), False),
          # From a standstill 4 blocks before it, at 5 m/s at most.
          # One whole block high: a wall, which no tire may climb.
          "wall": (266, (16,) if "@wall" in " ".join(sys.argv) else (), False),
          # Three blocks high and upright: a house.
          "flatwall": (193, (16,) if "@flatwall" in " ".join(sys.argv) else (), False),
          "steepfoot": (245, (8, 16), False),
          # Along a slope that rises to the left, 14 degrees: x 146 to 153 climbs two blocks, and z 1000 to 1007 leads up onto it.
          "side": (150, (0,) if "@side" in " ".join(sys.argv) else (), "side"),
          # As in a review of #78: 5.5 blocks before it, .8 throttle below 5 m/s and none above (patch_fixture.py).
          "steepcut": (245, (8, 16), False),
          # As in a review of #79: from a standstill with the front wheels on the slope and the rear ones on the flat, .8 throttle; over it, and back down to the same place.
          "restart2": (245, (8, 16), "restart"), "restart5": (215, (3, 6, 10, 13, 16), "restart"), "restart10": (130, (2, 3, 5, 6, 8, 10, 11, 13, 14, 16), "restart")}
FOOT, RISE, TOP = 1000, int(os.environ.get("RAMP_RISE") or 3), int(os.environ.get("RAMP_TOP") or 20)  # the ramp's first block, its height, the length of its flat top


def make_ramp(server, x, layers):
    """Real layered sandstone as in the pack's own slopes, up to a flat top and down again."""
    half = int(os.environ.get("RAMP_HALF") or 6)  # wide enough that a steered vehicle doesn't drive off its side
    west, east = x - half, x + half

    def put(z, high, layer):
        for y in range(160, 160 + high):
            server.run(f"fill {west} {y} {z} {east} {y} {z} minecraft:stone_bricks", r"Successfully filled", 60)
        if layer:
            server.run(f"fill {west} {160 + high} {z} {east} {160 + high} {z} dynamicterrain:layered_sandstone[layers={layer}]", r"Successfully filled", 60)
    steps = [(high, layer) for high in range(RISE) for layer in layers]
    for k, (high, layer) in enumerate(steps):
        put(FOOT + k, high, layer)
        put(FOOT + 2 * len(steps) + TOP - 1 - k, high, layer)
    for z in range(FOOT + len(steps), FOOT + len(steps) + TOP):
        put(z, RISE, 0)
STATE = {"air": False}


def make_ground(server):
    """A level stone field, 201 by 201, so a vehicle can turn both ways on it."""
    server.run("forceload add 70 930 280 1140", r"chunks? in minecraft:overworld|Marked", 300)
    for corner in ("70 100 930", "280 100 1140", "70 100 1140", "280 100 930", "170 100 1030"):
        deadline = time.monotonic() + 400
        while server.run(f"execute if loaded {corner}", r"Test (passed|failed)").group(1) != "passed":
            require(time.monotonic() < deadline, f"never generated {corner}")
            time.sleep(2)
    for x in range(75, 276, 67):
        for z in range(935, 1136, 67):
            box = f"{x} {{}} {z} {min(x + 66, 275)} {{}} {min(z + 66, 1135)}"
            server.run("fill " + box.format(160, 166) + " minecraft:air", r"Successfully filled|No blocks were filled", 60)
            server.run("fill " + box.format(159, 159) + " minecraft:stone", r"Successfully filled", 60)
    for x, layers in {(x, layers) for x, layers, _ in SCENES.values() if layers}:
        if x == SCENES["flatwall"][0]:
            server.run(f"fill {x - 6} 160 {FOOT} {x + 6} 162 {FOOT + 1} minecraft:stone_bricks", r"Successfully filled", 60)
        elif x == SCENES["side"][0]:
            def lay(west, east, z0, z1, high):  # high in layers of a sixteenth
                full, layer = (high - 1) // 16, (high - 1) % 16 + 1
                if full:
                    server.run(f"fill {west} 160 {z0} {east} {159 + full} {z1} minecraft:stone_bricks", r"Successfully filled|No blocks were filled", 60)
                server.run(f"fill {west} {160 + full} {z0} {east} {160 + full} {z1} dynamicterrain:layered_sandstone[layers={layer}]", r"Successfully filled", 60)
            for k in range(1, 9):  # a hip: the lower of the side slope and the lead-in
                lay(x - 5 + k, x + 9, FOOT + k - 1, FOOT + 75, 4 * k)
        else:
            make_ramp(server, x, layers)
    if STATE["air"]:
        for x in (130, 171, 215):  # a wall for the tail, 10 blocks behind the start
            z = 978 if x == 130 else 973  # nearer on the ramp's line, where the plane rolls back to it by its own weight
            server.run(f"fill {x - 8} 160 {z} {x + 8} 169 {z + 1} minecraft:stone_bricks", r"Successfully filled", 60)
        for z in range(935, 1136, 8):
            server.run(f"fill 140 170 {z} 203 223 {min(z + 7, 1135)} minecraft:air", r"Successfully filled|No blocks were filled", 60)
        server.run("forceload remove all", r"[Uu]nmarked|no longer|removed", 60)
        for start in range(1136, 2160, 512):  # the runway goes on, 1024 blocks more
            server.run(f"forceload add 140 {start} 203 {start + 511}", r"chunks? in minecraft:overworld|Marked", 300)
            for z in range(start, start + 512, 64):
                deadline = time.monotonic() + 400
                while server.run(f"execute if loaded 171 100 {z + 40}", r"Test (passed|failed)").group(1) != "passed" or server.run(f"execute if loaded 140 100 {z}", r"Test (passed|failed)").group(1) != "passed" or server.run(f"execute if loaded 203 100 {z + 63}", r"Test (passed|failed)").group(1) != "passed":
                    require(time.monotonic() < deadline, f"never generated {z}")
                    time.sleep(1)
            server.run(f"fill 140 159 {start} 203 159 {start + 511} minecraft:stone", r"Successfully filled", 120)
            for z in range(start, start + 512, 8):
                server.run(f"fill 140 160 {z} 203 223 {z + 7} minecraft:air", r"Successfully filled|No blocks were filled", 60)
            server.run("forceload remove all", r"[Uu]nmarked|no longer|removed", 60)
    server.run("forceload remove all", r"[Uu]nmarked|no longer|removed|No force", 60)
    server.run("save-all flush", r"Saved the game", 300)


def rows():
    lines = STATE["csv"].read_text(encoding="utf-8").split("\n")
    return list(csv.DictReader(lines[:-1]))


def speed(data, index):
    a, b = data[max(0, index - 4)], data[index]
    return (((float(b["x"]) - float(a["x"])) ** 2 + (float(b["z"]) - float(a["z"])) ** 2) ** 0.5) / 4


def key(kind, name):
    subprocess.run(["xdotool", kind, name], check=True, timeout=20)


def leave_and_return():
    """The player leaves the server, which goes on without anybody, and comes back 25 seconds later."""
    root = STATE["csv"].parent
    log = root / "logs" / "latest.log"  # the game's own: server.log is only written once the server has stopped
    def times(words):
        return log.read_text(encoding="utf-8", errors="replace").count(words)
    (root / "qa-rejoin").write_text("watch", encoding="utf-8")
    time.sleep(3)
    left, joined = times(" left the game"), times(" joined the game")
    (STATE["game"] / "qa-leave").write_text("leave", encoding="utf-8")
    for words, count in ((" left the game", left), (" joined the game", joined)):
        until = time.monotonic() + 120
        while times(words) <= count:
            require(time.monotonic() < until, f"nobody{words}")
            time.sleep(.5)
        print(f"      a player{words}", flush=True)
    time.sleep(10)


def rejoined(name, label, said):
    """What the bodies and the vehicles do while nobody is there, after somebody came back, and after a restart."""
    bodies, parts, last, stage = [], [], None, "-"
    for line in said:
        if m := re.search(r"DIVT L (\d+) (\S+) .*?(build|remove|again) .*?(#\d+)", line):
            bodies.append((int(m[1]), m[3]))
            if label == "restart" and len(bodies) < 60:
                print(f"REJOIN {name} {label} body {m[1]} {m[2]} {m[3]} {m[4]}")
        if m := re.search(r"\] STAGE (.*)", line):
            stage = m[1].strip()
        if "REJOINTICK " in line:
            row = line.split("REJOINTICK ", 1)[1].split()
            if (row[1], stage) != last:
                parts.append([])
                last = row[1], stage
                print(f"REJOIN {name} {label} from tick {row[0]}: chunks {stage}")
            parts[-1].append(row)
    for part in parts:
        first, end = int(part[0][0]), int(part[-1][0])
        here = [what for at, what in bodies if first <= at <= end]
        print(f"REJOIN {name} {label} players={part[0][1]} ticks {first}..{end} bodies built {here.count('build')} removed {here.count('remove')}")
        for one in sorted({row[2] for row in part if len(row) > 4}):
            mine = [row for row in part if row[2] == one]
            print(f"REJOIN {name} {label} players={part[0][1]} {one} seen {mine[0][0]}..{mine[-1][0]} from {' '.join(mine[0][3:])} to {' '.join(mine[-1][3:])} "
                  f"height {min(float(r[4]) for r in mine)}..{max(float(r[4]) for r in mine)}")


def nobody(server):
    if STATE["scene"] == "towleave":  # the truck stands at about z 1005 and its trailer at 998: both in one chunk, and the truck reaches out of it
        for stage, command, answer in (("middle", "forceload add 171 1000", r"[Mm]arked|added"), ("and behind", "forceload add 171 985", r"[Mm]arked|added"),
                                       ("everything", "forceload add 150 960 192 1045", r"[Mm]arked|added"), ("not ahead", "forceload remove 150 1008 192 1045", r"[Uu]nmarked|removed"),
                                       ("everything again", "forceload add 150 1008 192 1045", r"[Mm]arked|added")):
            server.run("say STAGE " + stage, r"STAGE " + stage, 30)
            server.run(command, answer, 300)
            time.sleep(9)
        server.run("say STAGE none", r"STAGE none", 30)
        server.run("forceload remove all", r"[Uu]nmarked|no longer|removed", 60)
        return
    server.run("forceload add 150 970 192 1045", r"chunks? in minecraft:overworld|Marked", 300)
    time.sleep(20)
    server.run("forceload remove all", r"[Uu]nmarked|no longer|removed", 60)


def finished():
    """The whole script is driven: only now may the client leave."""
    where = ("x", "y", "z", "noseUp", "rollDeg", "yaw", "tx", "ty", "tz", "tnose", "troll", "tyaw")
    def far(a, b):
        return max(abs((float(a[k] or 0) - float(b[k] or 0) + 180) % 360 - 180) for k in where)
    until, still, old = time.monotonic() + 60, 0, rows()[-1]
    while still < 5 and time.monotonic() < until:  # both sides are read once everything stands
        time.sleep(1)
        now = rows()[-1]
        still, old = still + 1 if now["tick"] != old["tick"] and far(now, old) < .05 else 0, now
    STATE["stood"] = still >= 5
    (STATE["game"] / "qa-done").write_text("done", encoding="utf-8")
    client.DROVE.append(1)


def drive_step(server, words):
    if words[0] != "READY":
        return ORIGINAL(server, words)
    window = subprocess.run(["xdotool", "search", "--onlyvisible", "--name", "Minecraft"], check=True,
                            stdout=subprocess.PIPE, text=True).stdout.split()[-1]
    subprocess.run(["xdotool", "windowfocus", "--sync", window], check=True, timeout=20)
    said = []

    def hold(names, limit, done=lambda now: False, least=0.6):
        for name in names:
            key("keydown", name)
        began = time.monotonic()
        try:
            while time.monotonic() - began < limit:
                time.sleep(0.02)
                data = rows()
                if time.monotonic() - began > least and done(speed(data, len(data) - 1)):
                    break
        finally:
            for name in names:
                key("keyup", name)
        said.append(f"{'+'.join(names) or 'none'} {time.monotonic() - began:.1f}s")
        STATE["marks"].append(("+".join(names) or "none", int(rows()[-1]["tick"])))
    if STATE["air"]:
        root = STATE["csv"].parent
        (root / "air-go").write_text("go", encoding="utf-8")
        until = time.monotonic() + (420 if STATE["scene"] else 60)
        while not any(line.startswith("end ") for line in (root / "air-phases.txt").read_text(encoding="utf-8").splitlines()):  # not "descend "
            require(time.monotonic() < until, "the aircraft's schedule didn't end")
            time.sleep(.2)
        time.sleep(.5)
        STATE["marks"] = [(line.split()[0], int(line.split()[1])) for line in (root / "air-phases.txt").read_text(encoding="utf-8").splitlines()]
        if STATE["scene"] == "dense":
            leave_and_return()
        finished()
        return None
    if STATE.get("reload"):
        reload_groups(server)
    STATE["marks"] = [("start", int(rows()[-1]["tick"]))]
    if STATE["scene"]:
        ramp_script(said)
        print("      keys:", ", ".join(said), flush=True)
        finished()
        return None
    hold([], 2)  # engine on, no key: does it stay where it is?
    hold(["w"], 9, lambda now: now >= TARGET)
    hold([], 1.5)
    hold(["w"], 4, lambda now: now >= TARGET)
    hold(["w", "a"], 2.5)
    hold(["w"], 1.5)
    hold(["w", "d"], 2.5)
    hold(["w"], 1)
    hold(["s"], 9, lambda now: now <= STOPPED)
    if os.environ.get("TRY_TRAILER"):
        hold(["s"], 3)  # keeps holding: Immersive Vehicles may go into reverse
        hold(["s", "a"], 2)
    else:  # turns in reverse always at the same speed, then lets go: does it settle?
        hold(["s"], 6, lambda now: now >= 1, least=1)
        hold(["s", "a"], 2)
        hold([], 4)
    if os.environ.get("TRY_TRAILER"):
        apart(server, hold)
    time.sleep(2)
    print("      keys:", ", ".join(said), flush=True)
    finished()
    STATE["marks"].append(("none", int(rows()[-1]["tick"])))  # the rows go on until it has settled


def reload_groups(server):
    """Add a data pack that takes the standing vehicle out of its groups, /reload, and ask DIV each time. "reload-back" then empties it again."""
    def ask(when):
        found = server.run("execute as @e[type=!minecraft:player] run div tuning @s", r"physics groups (.*)", 30)
        print(f"RELOAD {STATE['reload']} {when}: groups {found.group(1)} | place {[rows()[-1][k] for k in ('x', 'y', 'z')]}", flush=True)
    made = STATE["csv"].parent / "world" / "datapacks" / "reloadtest"
    file = made / "data" / "reloadtest" / "dynamicimmersivevehicles" / "vehicle_groups" / "quad.json"
    both = ["dynamicimmersivevehicles:narrow_track", "dynamicimmersivevehicles:single_track"]
    ask("before")
    file.parent.mkdir(parents=True)
    (made / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 48, "description": "test"}}), encoding="utf-8")
    file.write_text(json.dumps({"format": 1, "vehicles": {f"{STATE['pack']}:{os.environ['TRY_NAME']}": {"remove": both}}}), encoding="utf-8")
    server.run("reload", r"Reloading", 30)
    time.sleep(10)
    ask("taken out")
    if STATE["reload"] == "reload-back":
        file.unlink()
        server.run("reload", r"Reloading", 30)
        time.sleep(10)
        ask("file gone")


def apart(server, hold):
    """Fold truck and trailer up in reverse, straighten, let go of the trailer, stand, drive off and back into it."""
    hold(["s", "a"], 7)  # jackknife
    hold(["w"], 9, lambda now: now >= TARGET, least=3)
    hold(["w"], 2)
    hold(["s"], 9, lambda now: now <= STOPPED)
    hold([], 2)
    (STATE["csv"].parent / "qa-uncouple").write_text("now", encoding="utf-8")
    hold([], 4)  # let go: does either body jump?
    hold(["w"], 5, lambda now: now >= TARGET, least=2)
    hold(["s"], 9, lambda now: now <= STOPPED)
    hold([], 1)
    hold(["s"], 9)  # back into the trailer, which now has to be solid again
    hold([], 2)


def ramp_script(said):
    """Up a ramp at a walking pace (about 4 m/s), over its crest; on the steering run, turn a little while climbing."""
    _, layers, steer = SCENES[STATE["scene"]]
    crest = FOOT + RISE * len(layers)

    def cruise(name, turn, until, limit, top=0.2, go="w"):
        if STATE["scene"] in ("steepfull", "steepnear", "steepcut") and go == "w":
            top = 9
        if STATE["scene"] == "steepfoot" and go == "w":
            top = .25
        began, down = time.monotonic(), False
        if turn:
            key("keydown", turn)
        try:
            while time.monotonic() - began < limit:
                time.sleep(0.02)
                data = rows()
                if until(float(data[-1]["z"])):
                    break
                now = speed(data, len(data) - 1)
                if STATE["scene"].startswith(("steep", "restart")) and go == "w" and float(data[-1]["z"]) < float(data[max(0, len(data) - 5)]["z"]):
                    now = -now  # rolling back down: a driver keeps his foot on the gas
                want = now < (top() if callable(top) else top)
                if want != down:
                    key("keydown" if want else "keyup", go)
                    down = want
        finally:
            if down:
                key("keyup", go)
            if turn:
                key("keyup", turn)
        said.append(f"{name} {time.monotonic() - began:.1f}s")
        STATE["marks"].append((name, int(rows()[-1]["tick"])))
    def press(name, names, until, limit):
        began = time.monotonic()
        for each in names:
            key("keydown", each)
        try:
            while time.monotonic() - began < limit:
                time.sleep(0.02)
                data = rows()
                if time.monotonic() - began > .3 and until(data):
                    break
        finally:
            for each in reversed(names):
                key("keyup", each)
        said.append(f"{name} {time.monotonic() - began:.1f}s parked={rows()[-1]['parked']}")
        STATE["marks"].append((name, int(rows()[-1]["tick"])))
    def follow(name, until, limit, top=0.2):
        """Steers back to the middle of the ramp and along it, as a driver would, and brakes 3 blocks from its side."""
        x0, half = SCENES[STATE["scene"]][0], int(os.environ.get("RAMP_HALF") or 6)
        began, held, edge = time.monotonic(), set(), False
        try:
            while time.monotonic() - began < limit:
                time.sleep(0.02)
                data = rows()
                now, then = data[-1], data[max(0, len(data) - 5)]
                x, yaw = float(now["x"]), float(now["yaw"])
                if until(float(now["z"])):
                    break
                if abs(x - x0) > half - 3:
                    edge = True
                    break
                rate = (yaw - float(then["yaw"]) + 180) % 360 - 180  # over 4 ticks
                miss = max(-25, min(25, (x0 - x) * 5)) - yaw - 2 * rate
                want = {"a"} if miss > 8 else {"d"} if miss < -8 else set()
                if speed(data, len(data) - 1) < top:
                    want.add("w")
                for each in held - want:
                    key("keyup", each)
                for each in want - held:
                    key("keydown", each)
                held = want
        finally:
            for each in held:
                key("keyup", each)
        said.append(f"{name} {time.monotonic() - began:.1f}s{' STOPPED AT THE EDGE' if edge else ''}")
        STATE["marks"].append((name, int(rows()[-1]["tick"])))
    def back_straight(name, until, limit, top=.1, most=9):
        """Backs up as a driver would: steers the truck after the trailer before the angle grows."""
        began, held = time.monotonic(), set()
        turn = lambda a, b: (b - a + 180) % 360 - 180
        try:
            while time.monotonic() - began < limit:
                time.sleep(0.02)
                data = rows()
                now, then = data[-1], data[max(0, len(data) - 5)]
                if until(float(now["z"])):
                    break
                fold = lambda row: turn(float(row["yaw"]), float(row["tyaw"]))
                miss = fold(now) + 2 * (fold(now) - fold(then)) + max(-8, min(8, .5 * turn(0, float(now["tyaw"]))))
                want = {"d"} if miss > 1.5 else {"a"} if miss < -1.5 else set()
                if speed(data, len(data) - 1) < top:
                    want.add("s")
                elif speed(data, len(data) - 1) > most:  # down a slope: brakes, which is the other key in reverse
                    want.add("w")
                for each in held - want:
                    key("keyup", each)
                for each in want - held:
                    key("keydown", each)
                held = want
        finally:
            for each in held:
                key("keyup", each)
        said.append(f"{name} {time.monotonic() - began:.1f}s")
        STATE["marks"].append((name, int(rows()[-1]["tick"])))
    def push_back(name, turn, angle, blocks, limit, top=.1):
        """Backs up with the wheel held one way until the trailer stands at this angle or the truck has gone this far."""
        fold = lambda row: abs((float(row["yaw"]) - float(row["tyaw"]) + 540) % 360 - 180)
        begun = rows()[-1]
        gone = lambda row: ((float(row["x"]) - float(begun["x"])) ** 2 + (float(row["z"]) - float(begun["z"])) ** 2) ** .5
        cruise(name, turn, lambda z: fold(rows()[-1]) >= angle or gone(rows()[-1]) >= blocks, limit, top=top, go="s")
    def pull(name, blocks, limit, top=.2):
        begun = rows()[-1]
        cruise(name, None, lambda z: ((float(rows()[-1]["x"]) - float(begun["x"])) ** 2 + (z - float(begun["z"])) ** 2) ** .5 >= blocks, limit, top=top)
    never = lambda z: False
    time.sleep(1)
    STATE["marks"].append(("still", int(rows()[-1]["tick"])))
    if steer == "recover":  # level ground: fold the trailer to a measured angle with the same steering, then pull it straight
        stop = lambda data: speed(data, len(data) - 1) <= STOPPED
        cruise("forward", None, lambda z: z > 1000, 20)
        press("brake", ["s"], stop, 6)
        for what, turn, angle, blocks in (("same 2 blocks", "a", 180, 2), ("to 35", "d", 35, 12), ("to 35 the other way", "a", 35, 12), ("to 60", "d", 60, 14)):
            push_back("back " + what, turn, angle, blocks, 12)
            press("brake backing", ["w"], stop, 6)
            pull("pull after " + what, 12, 8)
            press("brake", ["s"], stop, 6)
        time.sleep(1.5)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        return
    if steer == "back":  # level ground: forward, back with no steering, back with a driver's corrections, turns both ways
        stop = lambda data: speed(data, len(data) - 1) <= STOPPED
        cruise("forward", None, lambda z: z > 1015, 20)
        press("brake", ["s"], stop, 6)
        cruise("back unsteered", None, lambda z: z < 997, 25, top=.15, go="s")
        press("brake backing", ["w"], stop, 6)
        cruise("pull straight", None, lambda z: z > 1035, 25)
        press("brake", ["s"], stop, 6)
        back_straight("back corrected", lambda z: z < 1020, 25)
        press("brake backing", ["w"], stop, 6)
        cruise("forward left", "a", never, 2.5)
        cruise("forward again", None, never, 4)
        press("brake", ["s"], stop, 6)
        cruise("back steered", "a", never, 3.5, top=.15, go="s")
        press("brake backing", ["w"], stop, 6)
        cruise("pull out", None, never, 5)
        press("brake", ["s"], stop, 6)
        time.sleep(1.5)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        return
    if steer == "restart":
        stop = lambda data: speed(data, len(data) - 1) <= STOPPED
        cruise("nearer", None, lambda z: z > 988, 12, top=.1)
        rear, front = map(float, (STATE["csv"].parent / "qa-wheels").read_text().split())
        there = FOOT + .8 - front  # the front wheels .8 block up the slope
        print(f"RESTART wheels {rear} {front}: stands at z={there:.2f}, rear wheels at {there + rear:.2f}", flush=True)
        cruise("front wheels up", None, lambda z: z > there - .15, 25, top=.06)
        press("brake", ["s"], stop, 6)
        press("stand", [], lambda data: False, 3)
        cruise("start", None, lambda z: z > crest + 3 - rear, 20)
        press("brake on top", ["s"], stop, 6)
        begun = time.monotonic()  # the first second of gas only gets it into reverse
        cruise("back down", None, lambda z: z < there + .4, 25, top=lambda: 9 if time.monotonic() - begun < 1 else .1, go="s")
        press("brake backing", ["w"], stop, 6)
        press("stand again", [], lambda data: False, 3)
        cruise("start again", None, lambda z: z > crest + 3 - rear, 20)
        press("brake on top again", ["s"], stop, 6)
        time.sleep(1.5)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        return
    if steer == "towleave":  # a truck and its trailer stand, the player leaves, comes back, and later the server starts again
        cruise("forward", None, lambda z: z > 1004.3, 20)
        press("brake", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
        press("stand", [], lambda data: False, 3)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        leave_and_return()
        return
    if steer in ("handback", "refittow"):  # level ground, and seen.py holds the client's places against the server's
        stop = lambda data: speed(data, len(data) - 1) <= STOPPED
        ask = lambda what: (STATE["csv"].parent / what).write_text("now", encoding="utf-8")
        if steer == "refittow":  # the hitched trailer loses its last axle and gets it back; then the truck gets a new body at speed
            cruise("forward", None, lambda z: z > 995, 20)
            press("brake", ["s"], stop, 6)
            press("stand", [], lambda data: False, 2)
            ask("qa-refit")
            # Another body for the trailer is another joint for the hitch, so judge.py is told to look for exactly one each time.
            press("qa-rehook wheels off", [], lambda data: False, 3.5)
            press("qa-rehook wheels on", [], lambda data: False, 7)
        cruise("roll", None, lambda z: z > 1030, 20, top=.3)
        ask("qa-newbody" if steer == "refittow" else "qa-handback")
        press("let go" if steer == "handback" else "qa-rehook new body", [], lambda data: False, 2)
        press("brake at the end", ["s"], stop, 8)
        time.sleep(3)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        return
    if steer == "side":  # along a side slope: straight on, stand, off again, turn up and down it, and back
        stop = lambda data: speed(data, len(data) - 1) <= STOPPED
        follow("along", lambda z: z > FOOT + 28, 25)
        press("brake", ["s"], stop, 6)
        press("stand", [], lambda data: False, 3)
        follow("along again", lambda z: z > FOOT + 36, 15)
        cruise("turn uphill", "a", never, .8)
        cruise("turn downhill", "d", never, 1.2)
        follow("straighten", lambda z: z > FOOT + 58, 12)
        press("brake again", ["s"], stop, 6)
        here = float(rows()[-1]["z"])
        cruise("back", None, lambda z: z < here - 8, 12, top=.12, go="s")
        press("brake backing", ["w"], stop, 6)
        time.sleep(1.5)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        return
    cruise("approach", None, lambda z: z > FOOT + 1, 12)
    if steer in ("crest", "crestgo", "crestgone", "cresttruck", "crestheld"):  # stop with the hitch over the crest, let go, take it again, change the hook, drive on
        cruise("over the crest", None, lambda z: z > crest + 4, 20)
        press("brake", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
        (STATE["csv"].parent / "qa-watch").write_text("now", encoding="utf-8")
        press("stand", [], lambda data: False, 3)
        if steer == "crestgone":  # the trailer's boxes go in the tick it is let go, as when its ground is unloaded
            (STATE["csv"].parent / "qa-gone").write_text("now", encoding="utf-8")
        if steer == "crestheld":  # the truck's boxes go while it holds the trailer: the hitch goes with them and is made anew
            (STATE["csv"].parent / "qa-truckgone").write_text("now", encoding="utf-8")
            press("qa-rehook", [], lambda data: False, 4)
        # "crestgo" couples from a distance and drives off at once, while the trailer is still being drawn to the hitch
        for what, seconds in (("qa-uncouple", 4), ("qa-recouple", 4), ("qa-rehook", 4)) if steer == "crest" else () if steer == "crestheld" else (("qa-uncouple", 4), ("qa-recouple", 1 if steer == "cresttruck" else .3)):
            if steer == "cresttruck" and what == "qa-recouple":  # the truck's boxes go just before the trailer's first turn on the hitch
                (STATE["csv"].parent / "qa-truckgone").write_text("now", encoding="utf-8")
            (STATE["csv"].parent / what).write_text("now", encoding="utf-8")
            press(what, [], lambda data: False, seconds)
            if what == "qa-uncouple":  # a little ahead of the trailer, so that it's coupled from a distance
                z = float(rows()[-1]["z"])
                cruise("ahead", None, lambda now: now > z + 1, 6, top=.05)
                press("brake ahead", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
        cruise("drive on", None, lambda z: z > crest + 13, 12)
        press("brake on top", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
        time.sleep(1.5)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        return
    if steer in ("downhold", "downtry"):  # over the top, stop with truck and trailer both on the far slope, stand there with no key, drive on
        down = crest + TOP
        cruise("up and over", None, lambda z: z > down, 30)
        cruise("down the far side", None, lambda z: z > down + 7, 20)
        press("brake downhill", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 10)
        press("stand on the slope", [], lambda data: False, 10 if steer == "downhold" else 2)

        def attempt(where):
            for ahead, hitch in ((.75, 1), (.5145, .5145), (.5145, 1), (.46, .46), (.42, .42), (.5145, 0), (.75, 1)) if steer == "downtry" else ():
                (STATE["csv"].parent / "qa-try").write_text(f"{ahead} {hitch}", encoding="utf-8")
                press(f"stand {where} {ahead} {hitch}", [], lambda data: False, 4)
            (STATE["csv"].parent / "qa-try").unlink(missing_ok=True)

        attempt("sloping")
        cruise("drive on", None, lambda z: z > down + RISE * len(layers) + 12, 20)
        press("brake at the bottom", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 8)
        attempt("flat")
        time.sleep(1.5)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        return
    if steer in ("hill", "hillcare"):  # stop on the slope, stand there, start again, then back down it
        cruise("up to the middle", None, lambda z: z > FOOT + 7, 12)
        press("brake", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
        press("stand", [], lambda data: False, 6)  # with no key Immersive Vehicles brakes a standing vehicle by itself
        cruise("start again", None, lambda z: z > crest + 9, 15)
        press("brake on top", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
        begun = time.monotonic()  # one phase: the first second of gas only gets it into reverse
        if steer == "hillcare":  # a short trailer needs a driver who steers after it, as on level ground
            back_straight("back down", lambda z: z < FOOT + 5, 45, top=.08, most=.12)
        else:
            cruise("back down", None, lambda z: z < FOOT + 5, 20, top=lambda: 9 if time.monotonic() - begun < 1 else .15, go="s")
        press("brake backing down", ["w"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
        time.sleep(1.5)
        STATE["marks"].append(("coast", int(rows()[-1]["tick"])))
        return
    if steer:
        cruise("left on ramp", "a", never, 0.8)
        cruise("right on ramp", "d", never, 1.2)
        cruise("left on ramp", "a", never, 0.6)
    cruise("up", None, lambda z: z > crest + 7, 12)
    if steer:
        cruise("left on top", "a", never, 1)
        follow("back to the middle and down", lambda z: z > crest + TOP + 14, 25)
        press("brake", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
    else:
        cruise("on", None, lambda z: z > crest + TOP + 14, 9)
        if STATE["scene"].startswith("steep"):  # wherever it got to: does the brake hold it?
            press("brake", ["s"], lambda data: speed(data, len(data) - 1) <= STOPPED, 6)
    time.sleep(1.5)
    STATE["marks"].append(("coast", int(rows()[-1]["tick"])))


ORIGINAL, client.drive_step = client.drive_step, drive_step


def summarize(name, data):
    """Per key phase: what the vehicle did, from its real position and attitude."""
    index = {int(row["tick"]): i for i, row in enumerate(data)}
    marks = [(what, index[tick]) for what, tick in STATE["marks"]]
    first, end = marks[0][1], marks[-1][1]
    out = {"run": name, "vehicles": sorted({int(row["vehicles"]) for row in data}), "mass": float(data[first]["mass"]), "ticks driven": [int(data[first]["tick"]), int(data[end]["tick"])]}
    f = lambda i, k: float(data[i][k])
    rest = f(max(0, first - 1), "rollDeg")
    for number, ((_, a), (what, b)) in enumerate(zip(marks, marks[1:])):
        span = range(a, b + 1)
        yaw = 0
        for i in range(a, b):
            yaw += (f(i + 1, "yaw") - f(i, "yaw") + 540) % 360 - 180
        path = sum(((f(i + 1, "x") - f(i, "x")) ** 2 + (f(i + 1, "z") - f(i, "z")) ** 2) ** .5 for i in range(a, b))
        rolls = [f(i, "rollDeg") - rest for i in span]
        # Side slip: how far the real movement points away from the nose, while it moves.
        out[f"{number}:{what}"] = {"ticks": b - a, "blocks": round(path, 2), "speed": [round(speed(data, a), 3), round(speed(data, b), 3)],
                                   "yaw": round(yaw, 1), "roll": [round(min(rolls), 1), round(max(rolls), 1), round(rolls[-1], 1)],
                                   "minUp": round(min(f(i, "upY") for i in span), 3), "nose": [round(min(f(i, "noseUp") for i in span), 1), round(max(f(i, "noseUp") for i in span), 1)],
                                   "throttle": round(max(f(i, "throttle") for i in span), 2), "steer": [min(f(i, "steer") for i in span), max(f(i, "steer") for i in span)], "grounded": [min(int(data[i]["grounded"]) for i in span), max(int(data[i]["grounded"]) for i in span)],
                                   "rpm": round(f(b, "rpm")), "gear": f(b, "gear"),
                                   # what the pressed key really did: braking, or driving after a gear change
                                   "braked": sum(f(i, "brake") > .1 for i in span), "drove": sum(f(i, "throttle") > .1 for i in span)}
    gaps = [f(i, "gapMs") for i in range(first, end)]
    if STATE["air"]:
        out["height"] = {f"{number}:{what}": [round(min(f(i, "y") for i in range(a, b + 1)) - f(first, "y"), 2), round(max(f(i, "y") for i in range(a, b + 1)) - f(first, "y"), 2), round(f(b, "y") - f(first, "y"), 2), round(min(f(i, "z") for i in range(a, b + 1)), 2)] for number, ((_, a), (what, b)) in enumerate(zip(marks, marks[1:]))}
    if os.environ.get("TRY_TRAILER"):
        span = range(first, end + 1)
        out["trailer"] = {"coupled": [min(int(data[i]["towing"]) for i in span), max(int(data[i]["towing"]) for i in span)], "mass": f(first, "tmass"),
                          "roll": [min(f(i, "troll") for i in span), max(f(i, "troll") for i in span), f(end, "troll")], "minUp": min(f(i, "tupY") for i in span),
                          "nose": [min(f(i, "tnose") for i in span), max(f(i, "tnose") for i in span)], "grounded": [min(int(data[i]["tgrounded"]) for i in span), max(int(data[i]["tgrounded"]) for i in span)]}
        loose = [i for i in span if int(data[i]["towing"]) == 0]
        if loose:
            gap = lambda i: ((f(i, "x") - f(i, "tx")) ** 2 + (f(i, "z") - f(i, "tz")) ** 2) ** .5
            step = lambda k, i: ((f(i, k + "x") - f(i - 1, k + "x")) ** 2 + (f(i, k + "y") - f(i - 1, k + "y")) ** 2 + (f(i, k + "z") - f(i - 1, k + "z")) ** 2) ** .5
            soon = [i for i in loose if i < loose[0] + 80]
            far = max(loose, key=gap)
            out["uncoupled"] = {"ticks": len(loose), "gap at": round(gap(loose[0]), 2), "fastest truck step, 4 s after": round(max(step("", i) for i in soon), 3), "fastest trailer step, 4 s after": round(max(step("t", i) for i in soon), 3),
                                "farthest gap": round(gap(far), 2), "closest gap after": round(min(gap(i) for i in loose if i >= far), 2),
                                "trailer pushed": round(((f(far, "tx") - f(end, "tx")) ** 2 + (f(far, "tz") - f(end, "tz")) ** 2) ** .5, 2), "trailer roll": [min(f(i, "troll") for i in loose), max(f(i, "troll") for i in loose)], "truck roll": [min(f(i, "rollDeg") for i in loose), max(f(i, "rollDeg") for i in loose)]}
        angle = lambda i: abs((f(i, "yaw") - f(i, "tyaw") + 540) % 360 - 180)
        joined = [i for i in span if int(data[i]["towing"]) > 0]
        if joined:
            out["trailer"]["sharpest angle while coupled"] = round(max(map(angle, joined)), 1)
            spans = {f"{number}:{what}": (int(data[a]["tick"]), int(data[b]["tick"])) for number, ((_, a), (what, b)) in enumerate(zip(marks, marks[1:]))}
            out["trailer"]["sharpest angle in"] = {what: round(max((angle(i) for i in joined if a <= int(data[i]["tick"]) <= b), default=0), 1) for what, (a, b) in spans.items()}
            try:
                out["trailer"]["against a trailer that only rolls"] = trailer_path.study([(int(data[i]["tick"]), *(f(i, k) for k in ("x", "z", "yaw", "tx", "tz", "tyaw"))) for i in joined], spans)
            except ZeroDivisionError:
                pass
        out["trailer"]["coupled at the end"] = int(data[end]["towing"])
    hop = lambda k, i: ((f(i, k + "x") - f(i - 1, k + "x")) ** 2 + (f(i, k + "y") - f(i - 1, k + "y")) ** 2 + (f(i, k + "z") - f(i - 1, k + "z")) ** 2) ** .5 / max(1, int(data[i]["tick"]) - int(data[i - 1]["tick"]))
    out["farthest in one tick"] = {who: round(max(hop(k, i) for i in range(first + 1, end + 1)), 3) for who, k in (("driven vehicle", ""), ("trailer", "t")) if not k or os.environ.get("TRY_TRAILER")}
    if STATE["scene"]:
        span = range(first, end + 1)
        far = max(span, key=lambda i: f(i, "z"))
        out["reach"] = {"z past ramp foot": round(f(far, "z") - FOOT, 2), "highest": round(max(f(i, "y") for i in span) - f(first, "y"), 2),
                        "minUp": round(min(f(i, "upY") for i in span), 3)}
    out["gapMeanMs"] = round(sum(gaps) / len(gaps), 1)
    return out, first, end


def stacks():
    """What a server that takes long to stop is doing."""
    log = STATE["logs"] / "server.log"
    if log.is_file():
        for line in log.read_text(encoding="utf-8", errors="replace").splitlines()[-25:]:
            print("STOPPING " + line[:230], flush=True)
    for line in subprocess.run(["jps", "-l"], capture_output=True, text=True).stdout.splitlines():
        pid, _, what = line.partition(" ")
        if "jps" in what.lower() or "gradle" in what.lower():
            continue
        dump = subprocess.run(["jstack", pid], capture_output=True, text=True, timeout=30).stdout
        for block in dump.split("\n\n"):
            if re.match(r'"(Server thread|main|DestroyJavaVM|Thread-\d|Physics|Sable|IO-Worker|Server Watchdog|SIG)', block) or ("github.brooswit" in block) or ("sable" in block) or ('daemon' not in block.split("\n")[0] and "java.lang.Thread.State" in block):
                print("STACK " + "\nSTACK ".join(each[:170] for each in block.splitlines()[:32]), flush=True)


for kind in [each for each in vars(world).values() if isinstance(each, type) and "shutdown" in vars(each)]:
    def shutdown(self, _original=kind.shutdown):
        timers = [threading.Timer(after, stacks) for after in (45, 100)]
        for timer in timers:
            timer.daemon = True
            timer.start()
        began = time.monotonic()
        try:
            return _original(self)
        finally:
            for timer in timers:
                timer.cancel()
            print(f"      server took {time.monotonic() - began:.0f}s to stop", flush=True)
    kind.shutdown = shutdown


def drive(name, base, work, vehicle, neoforge, project):
    build, _, scene = name.partition("@")
    jar, extra = RUNS[build]
    STATE["scene"] = scene
    STATE["reload"] = extra if extra and extra.startswith("reload") else ""
    os.environ.pop("DIVT_GAS", None)
    for each in ("DIVT_NOLIFT", "DIVT_BACK", "DIVT_EVEN"):
        os.environ.pop(each, None)
    os.environ.pop("DIVT_FIXTURE", None)
    if scene == "steepcut":
        os.environ["DIVT_FIXTURE"] = "1"
    if scene == "dense" and build.startswith("base") and os.environ.get("NOLIFT"):  # the same scene and the same build, only nothing looks for the ground below the hull
        os.environ["DIVT_NOLIFT"] = "1"
    if os.environ.get("VARY"):  # one shape of the nose per run: "BACK=0,BACK=.1,EVEN=1"
        shape, _, value = os.environ["VARY"].split(",")[STATE.setdefault("turn", 0)].partition("=")
        STATE["turn"] += 1
        os.environ["DIVT_" + shape] = value
        print(f"VARIANT {name} {shape}={value} hull={os.environ.get('DIVT_HULL')}", flush=True)
    os.environ["TRY_RUN"] = build
    os.environ["TRY_AIR_PLAN"] = scene if STATE["air"] else ""
    os.environ["TRY_LEAVES"] = "1" if scene == "towleave" else ""
    os.environ["TRY_SEEN"] = "1" if scene in ("handback", "refittow") else ""
    if scene.startswith("restart"):
        os.environ["DIVT_GAS"] = ".8"
    if os.environ.get("CUTS"):  # "start:cut:rider" of the first and of the second run
        start, os.environ["DIVT_CUT"], os.environ["DIVT_LESS"] = os.environ["CUTS"].split(",")[0 if build.startswith("base") else 1].split(":")
    os.environ["QUAD_ROUTE"] = f"{SCENES[scene][0]} 160 {int(start) if os.environ.get('CUTS') else 994 if scene in ('steepnear', 'steepcut') else 996 if scene == 'steepfoot' else 985} 0 1" if scene else "171 160 985 0 1"
    name = name.replace("@", "-")
    logs, root, game = work / "logs" / name, base / "server", work / name
    logs.mkdir(parents=True)
    STATE["logs"] = logs
    for folder in ("world", "config", "mods", "logs", "crash-reports"):
        shutil.rmtree(root / folder, ignore_errors=True)
    for folder in ("world", "config", "mods"):
        shutil.copytree(base / "kept" / folder, root / folder)
    shutil.copytree(base / "client", game)
    for place in (root, game):
        jars = list((place / "mods").glob(old.DIV_JAR))
        require(len(jars) == 1 and "experimental.9" in jars[0].name, f"{name}: DIV jars {jars}")
        jars[0].unlink()
        if jar:
            shutil.copy(STATE["jars"][jar], place / "mods")
        if extra == "bare":  # an existing settings file without the quad's own entry
            (place / "config" / SETTINGS).write_text(json.dumps({"templates": {}, "vehicles": {}, "parts": {}}), encoding="utf-8")
    if extra == "pack":  # a data pack that speaks about this vehicle, next to a broken file and a tag nobody knows
        made = root / "world" / "datapacks" / "grouptest"
        files = made / "data" / "grouptest" / "dynamicimmersivevehicles" / "vehicle_groups"
        files.mkdir(parents=True)
        (made / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 48, "description": "test"}}), encoding="utf-8")
        both = ["dynamicimmersivevehicles:narrow_track", "dynamicimmersivevehicles:single_track"]
        (files / "good.json").write_text(json.dumps({"format": 1, "vehicles": {f"{STATE['pack']}:{vehicle}": {"add": ["grouptest:unknown"], "remove": both}}}), encoding="utf-8")
        (files / "broken.json").write_text(json.dumps({"format": 7, "vehicles": {}}), encoding="utf-8")
    trace = "" if os.environ.get("TRACE_TRUCK") == "off" else f" -Ddiv.debugChassisContact=true -Ddiv.debugChassisContactVehicle={(not os.environ.get('TRACE_TRUCK') and os.environ.get('TRY_TRAILER')) or STATE['pack'] + ':' + vehicle} -Ddiv.debugChassisContactTicks={1800 if scene else 6000}" if scene or vehicle.startswith("merc230") else ""
    (root / "user_jvm_args.txt").write_text(f"-Xmx6G\n{DEBUG}{trace}\n".replace(" -D", "\n-D"), encoding="utf-8")
    STATE["csv"] = root / "quad-trace.csv"
    STATE["csv"].unlink(missing_ok=True)
    for made in ("air-go", "air-phases.txt", "qa-watch", "qa-wheels", "qa-gone", "qa-truckgone", "qa-uncouple", "qa-recouple", "qa-rehook", "qa-refit", "qa-newbody", "qa-handback", "qa-rejoin", "qa-try"):
        (root / made).unlink(missing_ok=True)
    STATE["game"] = game
    (game / "qa-done").unlink(missing_ok=True)
    os.environ.pop("TRY_AGAIN", None)
    client.DROVE.clear()
    slow = None
    try:
        world.boot(root, "server", logs, lambda server: client.play(server, game, project, neoforge, logs / "client.log"))
    except subprocess.TimeoutExpired as error:  # it drove, but the server didn't stop in time: show the drive, then fail
        slow = error
    finally:
        for path in (STATE["csv"], root / "config" / SETTINGS, game / "sickos-drive.json"):
            if path.is_file():
                shutil.copy(path, logs)
        text = (logs / "server.log").read_text(encoding="utf-8").splitlines() if (logs / "server.log").is_file() else []
        for line in text:
            if "QUAD " in line and ("QUAD vehicle" not in line and "QUAD part" not in line or name in ("base-1", "iv-1", "base-1-ramp", "new-1", "new-1-hill")):
                print(f"DUMP {name} " + line.split("QUAD ", 1)[1][:600])
        forces = [re.search(r"tick=(\d+) mass=(\S+).* grade=(\S+) groundDriveForce=(\S+) groundBrakeForce=(\S+)", line) for line in text if " grade=" in line]
        for mass in sorted({m[2] for m in forces if m}):  # what the slope added, over the whole drive
            mine = [m for m in forces if m and m[2] == mass]
            print(f"HILL {name} mass={mass} ticks={len(mine)} " + " ".join(f"{what}={min(float(m[k]) for m in mine):.4f}..{max(float(m[k]) for m in mine):.4f}" for what, k in (("grade", 3), ("drive", 4), ("brake", 5)))
                  + " other than default: " + str(sum(float(m[4]) != 8000 or float(m[5]) != 12000 for m in mine)))
            if scene:
                print(f"HILLS {name} mass={mass} " + " ".join(f"{m[1]}:{float(m[3]):.3f}/{float(m[4]):.0f}/{float(m[5]):.0f}" for m in mine[::15]))
        for line in [line for line in text if "tipSafeLimit=" in line][-1:]:
            print(f"LIMIT {name} mass=" + line.split("mass=", 1)[-1][:40] + " ... " + line[line.index("tipSafeLimit="):])
        for line in {re.search(r" key=(\S+)", line)[1]: line for line in reversed(text) if "chassisReceipt" in line and " key=" in line}.values():
            print(f"HULL {name} " + line.split("chassisReceipt", 1)[1][:900])
        for line in list(dict.fromkeys(re.sub(r"^\[[^\]]*\] ", "", line)[:200] for line in text if re.search(r"/(WARN|ERROR)\]", line) and "brooswit" in line))[:12]:
            print(f"WARNED {name} " + line)
        for line in [line for line in text if "driveForce=" in line and "tipSafeLimit" not in line][:1]:
            print(f"BODY {name} " + line[-900:])
        for line in [line for line in text if "[DIV physics groups]" in line][:12]:
            print(f"GROUPS {name} " + line.split("[DIV physics groups] ", 1)[1][:300])
        for line in [line for line in text if "rollSupport " in line][:12]:
            print(f"ROLL {name} " + line.split("rollSupport ", 1)[1])
        for line in [line for line in text if "axleLevel " in line][:4]:
            print(f"AXLE {name} " + line.split("axleLevel ", 1)[1])
        for line in [line for line in text if "[DIV chassisEndTaper]" in line][:6]:
            print(f"TAPER {name} " + line.split("[DIV chassisEndTaper] ", 1)[1][:420])
        said_by = {}
        for line in text:
            if "chassisContact tick=" in line:
                key = (re.search(r" box=(\S+)", line)[1], re.search(r" verdict=(\S+)", line)[1])
                said_by[key] = said_by.get(key, 0) + 1
        print(f"TOUCHES {name} {sorted(said_by.items())}")
        shown = 0
        for line in text:  # which part of the box touches which block, whenever that changes
            if "chassisContact tick=" in line and "block=" in line.split("contacts=", 1)[1].split("] wheels=")[0]:
                hits = re.findall(r"block=(\S+) face=(\S+) horizontal=(\S+) gap=(\S+) .*?pointLocal=(\([^)]*\)|\[[^\]]*\]|\S+)", line.split("] wheels=")[0])
                side = [hit for hit in hits if hit[2] == "true"] or hits
                now = str([(hit[0], hit[1]) for hit in side[:3]])
                box = re.search(r" box=(\S+)", line)[1]
                touch = STATE.setdefault("touch", {})
                if now != touch.get((name, box)) and shown < 200:
                    shown += 1
                    print(f"TOUCH {name} tick={re.search(r'tick=(\d+)', line)[1]} box={re.search(r' box=(\S+)', line)[1]} v={line.split('localVelocity=')[1][:32]} {side[:3]}"[:420])
                touch[name, box] = now
    loaded = world.loaded_mods(logs, "server")
    require(("dynamicimmersivevehicles" in loaded) == bool(jar), f"{name}: DIV loaded: {not jar}")
    require("mts" in loaded and "sable" in loaded, f"{name}: IV or Sable is missing")
    seen = json.loads((game / "sickos-drive.json").read_text(encoding="utf-8"))
    require(seen["end"] == "drove", f"{name}: {seen}")
    data = list(csv.DictReader((logs / "quad-trace.csv").open(encoding="utf-8")))
    result, first, end = summarize(name, data)
    result["vehicle"] = vehicle
    result["client"] = {k: v for k, v in seen.items() if k.startswith("client")}
    print("CLIENT " + name + " " + json.dumps(result["client"]), flush=True)
    said = (logs / "server.log").read_text(encoding="utf-8").splitlines()
    print(f"REBUILT {name} " + str(sum("DIVT B " in line for line in said)))
    rest = {line.split("DIVP ", 1)[1].split()[1]: line.split("DIVP ", 1)[1] for line in said if "DIVP " in line}
    print(f"REST {name} everything stands: {STATE.get('stood')}")
    for line in rest.values():
        print(f"REST {name} server {line}")
    for line in seen.get("clientRest", []):
        print(f"REST {name} client {line}")
    if STATE["air"] and scene in ("refit", "dense"):
        STATE.setdefault("refit", {})[name] = refit(name, said, (logs / "client.log").read_text(encoding="utf-8", errors="replace").splitlines())
    if os.environ["TRY_SEEN"]:
        told(name, said, (logs / "client.log").read_text(encoding="utf-8", errors="replace").splitlines())
    print("RESULT " + json.dumps(result), flush=True)
    for row in data[max(0, first - 60):end:2]:
        print(f"ROW {name} " + ",".join(row[k] for k in ("tick", "x", "y", "z", "noseUp", "rollDeg", "yaw", "speed", "throttle", "brake", "gear", "rpm", "grounded", "steer") + (("towing", "tx", "ty", "tz", "tnose", "troll", "tyaw", "tgrounded") if os.environ.get("TRY_TRAILER") else ())))
    require(result["vehicles"] == [1], f"{name}: vehicles in the world: {result['vehicles']}")
    if scene in ("dense", "towleave"):
        rejoined(name, "stay", said)
        os.environ["TRY_AGAIN"] = "1"
        try:
            world.boot(root, "again", logs, nobody)
        finally:
            os.environ.pop("TRY_AGAIN", None)
            if (logs / "again.log").is_file():
                rejoined(name, "restart", (logs / "again.log").read_text(encoding="utf-8", errors="replace").splitlines())
            else:
                print("REJOIN logs", sorted(p.name for p in logs.iterdir()))
    shutil.rmtree(game)
    if slow:
        raise slow
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--work", required=True, type=Path)
    parser.add_argument("--vehicle", required=True)
    parser.add_argument("--item", required=True)
    parser.add_argument("--pack", default="mtsofficialpack")
    parser.add_argument("--extra", type=Path)
    parser.add_argument("--base", type=Path)
    parser.add_argument("--new", type=Path)
    parser.add_argument("--hold", type=Path)
    parser.add_argument("--runs", required=True)
    parser.add_argument("--trailer", default="")
    parser.add_argument("--air", action="store_true")
    parser.add_argument("--expect-fault", action="store_true")
    parser.add_argument("--bootstrap", required=True, type=Path)
    parser.add_argument("--installer", required=True, type=Path)
    args = parser.parse_args()
    require(os.environ.get("DISPLAY"), "a client needs a screen; run this under xvfb-run")
    os.environ["TRY_TRAILER"] = args.trailer
    os.environ["TRY_AIR"] = "1" if args.air else "0"
    STATE["air"] = args.air
    STATE["pack"] = args.pack
    STATE["jars"] = {"base": args.base and args.base.resolve(), "new": args.new and args.new.resolve(), "hold": args.hold and args.hold.resolve()}
    extras = sorted(args.extra.resolve().glob("*.jar")) if args.extra else []
    roster, work = sickos_pack.load_roster(), args.work.resolve()
    base, neoforge = work / "base", roster["pack"]["versions"]["neoforge"]
    (work / "logs").mkdir(parents=True)
    fixture = work / "logger"
    shutil.copytree(old.FIXTURE, fixture)
    shutil.copy(HERE / "logger" / "QuadTrace.java", fixture / "src" / "sickostest" / "QuadTrace.java")
    old.FIXTURE = fixture
    root = base / "server"
    world.install(root, args.bootstrap.resolve(), args.installer.resolve(), "server")
    world.check_install(roster, root, "server")
    for jar in extras:
        shutil.copy(jar, root / "mods")
    if args.air:  # names only: which aircraft the packs hold, and which of them carry a rotor
        import re, zipfile
        for jar in (root / "mods").glob("*.jar"):
            with zipfile.ZipFile(jar) as pack:
                for entry in pack.namelist():
                    if "/vehicles/" in entry and entry.endswith(".json"):
                        said = pack.read(entry).decode("utf-8-sig", "replace")
                        if re.search(r'"isAircraft"\s*:\s*true', said):
                            print("AIRCRAFT", entry.split("/")[1], entry.split("/")[-1][:-5], "rotor slots:", len(re.findall(r'"propeller_(?:rotor|heli)[^"]*"', said)), flush=True)
    if args.item == "auto":  # the first colour the pack lists
        import re, zipfile
        for jar in (root / "mods").glob("*.jar"):
            with zipfile.ZipFile(jar) as pack:
                for entry in pack.namelist():
                    if "/vehicles/" in entry and entry.endswith(f"/{args.vehicle}.json"):
                        found = re.search(r'"subName"\s*:\s*"([^"]*)"', pack.read(entry).decode("utf-8-sig"))
                        args.item = args.vehicle + (found.group(1) if found else "")
        print("item", args.item, flush=True)
    os.environ.update(SICKOS_DRIVE="true", TRY_VEHICLE=f"mts:{args.pack}.{args.item}", TRY_NAME=args.vehicle)
    world.install_neoforge(root, neoforge)
    world.write_preset(root, work / "logs")
    shutil.copytree(root / "config", base / "kept" / "config")
    old.add_logger(root)
    world.boot(root, "make-ground", work / "logs", make_ground)
    shutil.copytree(root / "world", base / "kept" / "world")
    shutil.copytree(root / "mods", base / "kept" / "mods")
    world.install(base / "client", args.bootstrap.resolve(), args.installer.resolve(), "client")
    world.check_install(roster, base / "client", "client")
    for jar in extras:
        shutil.copy(jar, base / "client" / "mods")
    (base / "client" / "options.txt").write_text(client.OPTIONS, encoding="utf-8")
    project = work / "probe"
    shutil.copytree(client.FIXTURE, project)
    shutil.copy(HERE / "DriveProbe.java", project / "src/main/java/sickostest/DriveProbe.java")

    results, failed = [], []
    for name in args.runs.split(","):
        print(f"::group::{name} with {args.vehicle}", flush=True)
        try:
            results.append(drive(name, base, work, args.vehicle, neoforge, project))
        except (SuiteError, OSError, ValueError, KeyError, IndexError, subprocess.SubprocessError):
            failed.append(name)
            traceback.print_exc()
            log = work / "logs" / name.replace("@", "-") / "client.log"
            if log.is_file():
                lines = log.read_text(encoding="utf-8", errors="replace").splitlines()
                print("\n".join([line for line in lines if "SICKOS DRIVE" in line][-25:] + lines[-15:]))
            why = base / "server"
            for report in sorted((why / "crash-reports").glob("*")) if (why / "crash-reports").is_dir() else []:
                print("\n".join("CRASH " + line[:220] for line in report.read_text(encoding="utf-8", errors="replace").splitlines()[:60]))
            for log in sorted((work / "logs" / name.replace("@", "-")).glob("*server*")) + [why / "logs" / "latest.log"]:
                if log.is_file():
                    lines = log.read_text(encoding="utf-8", errors="replace").splitlines()
                    print(f"SERVER {log.name} {len(lines)} lines")
                    print("\n".join("SERVER " + line[:220] for line in lines[-45:]))
        print("::endgroup::", flush=True)
    judged = {}
    for result in results:
        print("FINAL " + json.dumps(result))
        judged[result["run"]] = STATE["refit"][result["run"]] if result["run"] in STATE.get("refit", {}) else faults(result)
        print(f"JUDGED {result['run']}: {judged[result['run']] or 'upright, no jackknife, no jump'}")
    if args.expect_fault:  # a build that is known to fail: this drive shows that the judging notices it
        missed = [run for run, found in judged.items() if not found]
        print(f"known to fail, and not noticed: {missed or 'none'}")
        return 1 if missed or failed else 0
    if STATE["air"]:  # the road's limits don't fit a flight: flight.py judges it in a step of its own
        judged = {run: found for run, found in judged.items() if run in STATE.get("refit", {}) and not run.startswith("base")}
    failed += [run for run, found in judged.items() if found]
    print(f"failed runs: {failed or 'none'}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
