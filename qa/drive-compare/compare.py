#!/usr/bin/env python3
"""THROWAWAY, branch claude/gentle-slope-drive only: never merge.

Drives one vehicle, with one Dynamic Immersive Vehicles build, up the same newly generated 1:10 and
1:5 land, smoothed for real by two builds of Layered Block Generation: main (base) and the candidate
(new). Uses the drive test kept in the Sickos repository, read only.
"""
from __future__ import annotations

import argparse, csv, json, os, re, shutil, subprocess, sys, time, traceback
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, os.environ["SICKOS_SCRIPTS"])
import prove_sickos_client as client  # noqa: E402
import prove_sickos_world as world  # noqa: E402
import sickos_pack  # noqa: E402
import quad_trace as old  # noqa: E402
from active_suite import SuiteError, require  # noqa: E402

DEBUG = "-Ddiv.debugGroundContact=true -Ddiv.debugGroundContactTicks=60"
SETTINGS = "dynamic-immersive-vehicles.json"
TARGET, STOPPED = 0.35, 0.015  # blocks per tick, from the real position
# name: which Layered Block Generation build made the land and is installed
RUNS = {f"{kind}-{n}": kind for kind in ("base", "new") for n in (1, 2, 3)}
LAYERS = ("layeredslopes-*.jar", "smoothslopes-*.jar", "layeredslopegrading-*.jar", "layeredslopesflowingfluids-*.jar")  # swapped for the pack's newest
END = 1136  # where the drive stops: past the last step of the 1:5 part
ZONES = {"1:10": (998, 1054, 0.1), "between": (1060, 1074, 0), "1:5": (1078, 1119, 0.2), "after": (1124, 1135, 0)}
STATE = {}


def make_ground(server):
    """Generate the lane and wait until the mod has nothing left to change on it."""
    began = time.monotonic()
    server.run("forceload add 160 960 191 1167", r"chunks? in minecraft:overworld|Marked", 300)
    last, same = None, 0
    while same < 6 or time.monotonic() - began < 60:
        require(time.monotonic() - began < 900, "the land never came to rest")
        now = server.expect(r"QUAD GROUND ([0-9a-f]+)\s*$", 400, "the lane's heights").group(1)
        same = same + 1 if now == last else 0
        last = now
    print(f"      land at rest after {time.monotonic() - began:.0f}s: {last}", flush=True)
    server.run("forceload remove all", r"[Uu]nmarked|no longer|removed", 60)
    server.run("save-all flush", r"Saved the game", 300)


def make_datapack(root):
    """The Overworld made of the logger's own 1:10 and 1:5 land."""
    pack = root / "world" / "datapacks" / "grades"
    (pack / "data/minecraft/dimension").mkdir(parents=True)
    (pack / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 48, "description": "test land"}}))
    (pack / "data/minecraft/dimension/overworld.json").write_text(json.dumps({"type": "minecraft:overworld", "generator": {
        "type": "sickostest:grades", "biome_source": {"type": "minecraft:fixed", "biome": "minecraft:plains"}}}))


def rows():
    lines = STATE["csv"].read_text(encoding="utf-8").split("\n")
    return list(csv.DictReader(lines[:-1]))


def speed(data, index):
    a, b = data[max(0, index - 4)], data[index]
    return (((float(b["x"]) - float(a["x"])) ** 2 + (float(b["z"]) - float(a["z"])) ** 2) ** 0.5) / 4


def key(kind, name):
    subprocess.run(["xdotool", kind, name], check=True, timeout=20)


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
    STATE["marks"] = [("start", int(rows()[-1]["tick"]))]
    ramp_script(said)
    print("      keys:", ", ".join(said), flush=True)
    client.DROVE.append(1)


def ramp_script(said):
    """Straight up both grades with W, let go whenever it is faster than 6 m/s."""

    def cruise(name, turn, until, limit, top=0.3):
        began, down = time.monotonic(), False
        if turn:
            key("keydown", turn)
        try:
            while time.monotonic() - began < limit:
                time.sleep(0.02)
                data = rows()
                if until(float(data[-1]["z"])):
                    break
                want = speed(data, len(data) - 1) < top
                if want != down:
                    key("keydown" if want else "keyup", "w")
                    down = want
        finally:
            if down:
                key("keyup", "w")
            if turn:
                key("keyup", turn)
        said.append(f"{name} {time.monotonic() - began:.1f}s")
        STATE["marks"].append((name, int(rows()[-1]["tick"])))
    never = lambda z: False
    time.sleep(1)
    STATE["marks"].append(("still", int(rows()[-1]["tick"])))
    cruise("up", None, lambda z: z > END, 60)
    time.sleep(1.5)
    STATE["marks"].append(("coast", int(rows()[-1]["tick"])))


ORIGINAL, client.drive_step = client.drive_step, drive_step


def summarize(name, data):
    """Per key phase: what the vehicle did, from its real position and attitude."""
    index = {int(row["tick"]): i for i, row in enumerate(data)}
    marks = [(what, index[tick]) for what, tick in STATE["marks"]]
    first, end = marks[0][1], marks[-1][1]
    out = {"run": name, "vehicles": sorted({int(row["vehicles"]) for row in data}), "mass": float(data[first]["mass"])}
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
                                   "throttle": round(max(f(i, "throttle") for i in span), 2), "grounded": [min(int(data[i]["grounded"]) for i in span), max(int(data[i]["grounded"]) for i in span)],
                                   "rpm": round(f(b, "rpm")), "gear": f(b, "gear")}
    gaps = [f(i, "gapMs") for i in range(first, end)]
    for zone, (low, high, grade) in ZONES.items():
        span = [i for i in range(first + 1, end) if low <= f(i, "z") <= high]
        if len(span) < 5:
            out[zone] = "never driven"
            continue
        rise = lambda i: 20 * (f(i, "y") - f(i - 1, "y"))
        turn = lambda i: 20 * (f(i, "noseUp") - f(i - 1, "noseUp"))
        along = lambda i: 20 * (f(i, "z") - f(i - 1, "z"))
        jolts = [abs(rise(i) - rise(i - 1)) for i in span]
        turns = [abs(turn(i)) for i in span]
        kicks = [abs(turn(i) - turn(i - 1)) for i in span]
        loss = [along(max(i - 5, first + 1)) - along(i) for i in span]
        off = [f(i, "y") - grade * f(i, "z") for i in span]
        middle = sum(off) / len(off)
        rms = lambda values: (sum(v * v for v in values) / len(values)) ** .5
        out[zone] = {k: round(v, 3) for k, v in {
            "ticks": len(span), "reached z": f(span[-1], "z"), "mean m/s": sum(map(along, span)) / len(span), "slowest m/s": min(map(along, span)),
            "jolt max m/s": max(jolts), "jolt rms": rms(jolts), "pitch rate max deg/s": max(turns), "pitch rate rms": rms(turns),
            "pitch kick max deg/s": max(kicks), "pitch kick rms": rms(kicks), "nose min": min(f(i, "noseUp") for i in span),
            "nose max": max(f(i, "noseUp") for i in span), "speed lost in 5 ticks max": max(loss),
            "off the straight line rms": rms([v - middle for v in off]), "fewest wheels down": min(int(data[i]["grounded"]) for i in span),
            "tick gap ms": sum(f(i, "gapMs") for i in span) / len(span)}.items()}
    out["reached z"] = round(max(f(i, "z") for i in range(first, end + 1)), 1)
    out["gapMeanMs"] = round(sum(gaps) / len(gaps), 1)
    return out, first, end


def drive(name, base, work, vehicle, neoforge, project):
    kind = RUNS[name]
    os.environ["QUAD_ROUTE"] = "171 160 985 0 1"
    logs, root, game = work / "logs" / name, base / "server", work / name
    logs.mkdir(parents=True)
    for folder in ("world", "config", "mods", "logs", "crash-reports"):
        shutil.rmtree(root / folder, ignore_errors=True)
    for folder in ("world", "config", "mods"):
        shutil.copytree(base / f"kept-{kind}" / folder, root / folder)
    shutil.copytree(base / "client", game)
    for place in (root, game):
        jars = list((place / "mods").glob(old.DIV_JAR))
        require(len(jars) == 1 and "experimental.9" in jars[0].name, f"{name}: DIV jars {jars}")
        jars[0].unlink()
        shutil.copy(STATE["div"], place / "mods")
    shutil.copy(STATE["jars"][kind], game / "mods" / "smoothslopes-test.jar")
    for place in (root, game):
        print(f"      {name}:", sorted(p.name for pattern in LAYERS for p in (place / "mods").glob(pattern)))
    (root / "user_jvm_args.txt").write_text(f"-Xmx6G\n{DEBUG}\n".replace(" -D", "\n-D"), encoding="utf-8")
    STATE["csv"] = root / "quad-trace.csv"
    STATE["csv"].unlink(missing_ok=True)
    client.DROVE.clear()
    try:
        world.boot(root, "server", logs, lambda server: client.play(server, game, project, neoforge, logs / "client.log"))
    finally:
        for path in (STATE["csv"], root / "config" / SETTINGS, game / "sickos-drive.json"):
            if path.is_file():
                shutil.copy(path, logs)
        text = (logs / "server.log").read_text(encoding="utf-8").splitlines() if (logs / "server.log").is_file() else []
        for line in text:
            if "QUAD " in line and "GROUND" not in line and ("QUAD vehicle" not in line and "QUAD part" not in line or name == "base-1"):
                print(f"DUMP {name} " + line.split("QUAD ", 1)[1][:1800])
    loaded = world.loaded_mods(logs, "server")
    require("dynamicimmersivevehicles" in loaded and "smoothslopes" in loaded, f"{name}: DIV or Generation is missing")
    require("mts" in loaded and "sable" in loaded, f"{name}: IV or Sable is missing")
    seen = json.loads((game / "sickos-drive.json").read_text(encoding="utf-8"))
    require(seen["end"] == "drove", f"{name}: {seen}")
    data = list(csv.DictReader((logs / "quad-trace.csv").open(encoding="utf-8")))
    result, first, end = summarize(name, data)
    result["vehicle"] = vehicle
    print("RESULT " + json.dumps(result), flush=True)
    for row in data[max(0, first - 40):end]:
        print(f"ROW {name} " + ",".join(row[k] for k in ("tick", "x", "y", "z", "noseUp", "rollDeg", "yaw", "speed", "throttle", "brake", "gear", "rpm", "grounded", "steer")))
    require(result["vehicles"] == [1], f"{name}: vehicles in the world: {result['vehicles']}")
    shutil.rmtree(game)
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--work", required=True, type=Path)
    parser.add_argument("--vehicle", required=True)
    parser.add_argument("--item", required=True)
    parser.add_argument("--pack", default="mtsofficialpack")
    parser.add_argument("--extra", type=Path)
    parser.add_argument("--div", type=Path, required=True)
    parser.add_argument("--base", type=Path)
    parser.add_argument("--new", type=Path)
    parser.add_argument("--runs", required=True)
    parser.add_argument("--bootstrap", required=True, type=Path)
    parser.add_argument("--installer", required=True, type=Path)
    args = parser.parse_args()
    require(os.environ.get("DISPLAY"), "a client needs a screen; run this under xvfb-run")
    STATE["pack"] = args.pack
    STATE["jars"] = {"base": args.base and args.base.resolve(), "new": args.new and args.new.resolve()}
    STATE["div"] = args.div.resolve()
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
    if args.item == "auto":  # the first colour the pack lists
        import zipfile
        close = []
        for jar in [*extras, *sorted((root / "mods").glob("*.jar"))]:
            with zipfile.ZipFile(jar) as pack:
                for entry in pack.namelist():
                    if args.vehicle.rstrip("s") in entry and len(close) < 20:
                        close.append(f"{jar.name}: {entry}")
                    if args.item == "auto" and "/vehicles/" in entry and entry.endswith(f"/{args.vehicle}.json"):
                        found = re.search(r'"subName"\s*:\s*"([^"]*)"', pack.read(entry).decode("utf-8-sig"))
                        args.item = args.vehicle + (found.group(1) if found else "")
        require(args.item != "auto", f"no vehicle {args.vehicle} in the packs; near it: {close}")
        print("item", args.item, flush=True)
    os.environ.update(SICKOS_DRIVE="true", TRY_VEHICLE=f"mts:{args.pack}.{args.item}", TRY_NAME=args.vehicle)
    def swap(place):
        for pattern in LAYERS:
            for jar in (place / "mods").glob(pattern):
                jar.unlink()
        for jar in extras:
            shutil.copy(jar, place / "mods")
    swap(root)
    world.install_neoforge(root, neoforge)
    old.add_logger(root)
    shutil.copytree(root / "config", base / "config")
    for kind in sorted({RUNS[name] for name in args.runs.split(",")}):
        for folder in ("world", "config"):
            shutil.rmtree(root / folder, ignore_errors=True)
        shutil.copytree(base / "config", root / "config")
        make_datapack(root)
        shutil.copy(STATE["jars"][kind], root / "mods" / "smoothslopes-test.jar")
        try:
            world.boot(root, f"make-ground-{kind}", work / "logs", make_ground)
        except SuiteError:
            for log in [*(work / "logs").rglob("*.log"), *(root / "crash-reports").glob("*"), root / "logs" / "latest.log"]:
                if log.is_file():
                    lines = log.read_text(encoding="utf-8", errors="replace").splitlines()
                    bad = [i for i, line in enumerate(lines) if "Exception" in line or "ERROR" in line or "FATAL" in line]
                    print(f"--- {log} ({len(lines)} lines)")
                    for i in bad[:12]:
                        print("\n".join(line[:400] for line in lines[i:i + 6]))
                    print("\n".join(line[:400] for line in lines[-40:]), flush=True)
            raise
        for line in (work / "logs" / f"make-ground-{kind}.log").read_text(encoding="utf-8", errors="replace").splitlines():
            if "QUAD PROFILE" in line:
                print(f"DUMP {kind} " + line.split("QUAD ", 1)[1], flush=True)
        for folder in ("world", "config", "mods"):
            shutil.copytree(root / folder, base / f"kept-{kind}" / folder)
    world.install(base / "client", args.bootstrap.resolve(), args.installer.resolve(), "client")
    world.check_install(roster, base / "client", "client")
    swap(base / "client")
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
            log = work / "logs" / name / "client.log"
            if log.is_file():
                lines = log.read_text(encoding="utf-8", errors="replace").splitlines()
                print("\n".join([line for line in lines if "SICKOS DRIVE" in line][-25:] + lines[-15:]))
        print("::endgroup::", flush=True)
    for result in results:
        print("FINAL " + json.dumps(result))
    print(f"failed runs: {failed or 'none'}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
