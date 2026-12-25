#!/usr/bin/env python3
"""THROWAWAY, branch claude/quad-drive-compare only: never merge.

Drives one vehicle over the same flat ground with Immersive Vehicles alone, with the current
Dynamic Immersive Vehicles release and with the pull request's build: hold W up to a set speed,
then hold S until it stands still. Uses the drive test kept in the Sickos repository, read only.
"""
from __future__ import annotations

import argparse, csv, json, os, shutil, subprocess, sys, time, traceback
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
# name: (which DIV jar, extra settings for the vehicle)
RUNS = {"iv-1": (None, None), "current-1": ("current", None), "fixed-1": ("fixed", None),
        "iv-2": (None, None), "current-2": ("current", None), "fixed-2": ("fixed", None),
        "fixed-set": ("fixed", {"driveForce": 8000.0, "brakeForce": 12000.0})}
STATE = {}


def make_ground(server):
    server.run("forceload add 150 930 190 1140", r"chunks? in minecraft:overworld|Marked", 300)
    for corner in ("150 100 930", "190 100 1140", "150 100 1140", "190 100 930", "170 100 1030"):
        deadline = time.monotonic() + 300
        while server.run(f"execute if loaded {corner}", r"Test (passed|failed)").group(1) != "passed":
            require(time.monotonic() < deadline, f"never generated {corner}")
            time.sleep(2)
    server.run("fill 156 159 935 186 159 1135 minecraft:stone", r"Successfully filled")
    server.run("forceload remove all", r"[Uu]nmarked|no longer|removed", 60)
    server.run("save-all flush", r"Saved the game", 300)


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
    for name, limit, done in (("w", 9, lambda now: now >= TARGET), ("s", 9, lambda now: now <= STOPPED)):
        key("keydown", name)
        began = time.monotonic()
        try:
            while time.monotonic() - began < limit:
                time.sleep(0.02)
                data = rows()
                if time.monotonic() - began > 0.6 and done(speed(data, len(data) - 1)):
                    break
        finally:
            key("keyup", name)
        said.append(f"{name} {time.monotonic() - began:.1f}s")
    time.sleep(2)
    print("      keys:", ", ".join(said), flush=True)
    client.DROVE.append(1)


ORIGINAL, client.drive_step = client.drive_step, drive_step


def summarize(name, data):
    first = next((i for i, row in enumerate(data) if float(row["throttle"]) > 0.5), None)
    require(first is not None, f"{name}: the throttle never opened")
    brake = next((i for i in range(first + 5, len(data)) if float(data[i]["brake"]) > 0.5), None)
    require(brake is not None, f"{name}: the brake never came on")
    rest = float(data[first - 1]["noseUp"])
    speeds = [speed(data, i) for i in range(len(data))]
    stop = next((i for i in range(brake, len(data)) if speeds[i] <= 0.02), None)
    end = min(len(data), (stop or len(data) - 1) + 20)

    def path(a, b):
        return ((float(data[b]["x"]) - float(data[a]["x"])) ** 2 + (float(data[b]["z"]) - float(data[a]["z"])) ** 2) ** 0.5

    def reach(value):
        at = next((i for i in range(first, brake + 5) if speeds[i] >= value), None)
        return None if at is None else at - first

    def lean(a, b):
        values = [float(row["noseUp"]) - rest for row in data[a:b]]
        return round(max(values), 1), round(-min(values), 1)
    up, back = lean(first, brake), lean(brake, end)
    gaps = [float(row["gapMs"]) for row in data[first:end]]
    top = max(speeds[first:brake + 5])
    return {"run": name, "vehicles": sorted({int(row["vehicles"]) for row in data}), "mass": float(data[first]["mass"]),
            "ticksTo.1": reach(.1), "ticksTo.2": reach(.2), "ticksTo.3": reach(.3), "driveTicks": brake - first,
            "driveBlocks": round(path(first, brake), 1), "topSpeed": round(top, 3),
            "driveNoseUp": up[0], "driveNoseDown": up[1], "brakeFrom": round(speeds[brake], 3),
            "brakeTicks": None if stop is None else stop - brake, "brakeBlocks": None if stop is None else round(path(brake, stop), 2),
            "brakeNoseUp": back[0], "brakeNoseDown": back[1], "minUpright": min(float(row["upY"]) for row in data[first:end]),
            "gapMeanMs": round(sum(gaps) / len(gaps), 1)}, first, end


def drive(name, base, work, vehicle, neoforge, project, previous):
    jar, extra = RUNS[name]
    logs, root, game = work / "logs" / name, base / "server", work / name
    logs.mkdir(parents=True)
    for folder in ("world", "config", "mods", "logs", "crash-reports"):
        shutil.rmtree(root / folder, ignore_errors=True)
    for folder in ("world", "config", "mods"):
        shutil.copytree(base / "kept" / folder, root / folder)
    shutil.copytree(base / "client", game)
    for place in (root, game):
        jars = list((place / "mods").glob(old.DIV_JAR))
        require(len(jars) == 1 and "experimental.9" in jars[0].name, f"{name}: DIV jars {jars}")
        # "fixed" is the pack exactly as it is; the others only swap or drop this one jar.
        if jar != "fixed":
            jars[0].unlink()
        if jar == "current":
            shutil.copy(previous, place / "mods")
        if isinstance(extra, dict):
            quad = {**old.QUAD, **extra}
            (place / "config" / SETTINGS).write_text(json.dumps({"templates": {}, "vehicles": {f"mtsofficialpack:{vehicle}": quad}, "parts": {}}), encoding="utf-8")
        elif extra and (work / "logs" / "current-1" / SETTINGS).is_file():
            shutil.copy(work / "logs" / "current-1" / SETTINGS, place / "config")
            print("      uses the settings file the current release wrote", flush=True)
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
            if "QUAD " in line and ("QUAD vehicle" not in line and "QUAD part" not in line or name.endswith("-1")):
                print(f"DUMP {name} " + line.split("QUAD ", 1)[1][:600])
        for line in [line for line in text if "tipSafeLimit=" in line][-1:]:
            print(f"LIMIT {name} mass=" + line.split("mass=", 1)[-1][:40] + " ... " + line[line.index("tipSafeLimit="):])
        for line in [line for line in text if "driveForce=" in line and "tipSafeLimit" not in line][:1]:
            print(f"BODY {name} " + line[-900:])
    loaded = world.loaded_mods(logs, "server")
    require(("dynamicimmersivevehicles" in loaded) == bool(jar), f"{name}: DIV loaded: {not jar}")
    require("mts" in loaded and "sable" in loaded, f"{name}: IV or Sable is missing")
    seen = json.loads((game / "sickos-drive.json").read_text(encoding="utf-8"))
    require(seen["end"] == "drove", f"{name}: {seen}")
    data = list(csv.DictReader((logs / "quad-trace.csv").open(encoding="utf-8")))
    result, first, end = summarize(name, data)
    result["vehicle"] = vehicle
    print("RESULT " + json.dumps(result), flush=True)
    for row in data[max(0, first - 3):end]:
        print(f"ROW {name} " + ",".join(row[k] for k in ("tick", "x", "y", "z", "noseUp", "rollDeg", "speed", "throttle", "brake", "gear", "rpm")))
    require(result["vehicles"] == [1], f"{name}: vehicles in the world: {result['vehicles']}")
    shutil.rmtree(game)
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--work", required=True, type=Path)
    parser.add_argument("--vehicle", required=True)
    parser.add_argument("--item", required=True)
    parser.add_argument("--wheel", required=True)
    parser.add_argument("--runs", required=True)
    parser.add_argument("--previous", required=True, type=Path)
    parser.add_argument("--bootstrap", required=True, type=Path)
    parser.add_argument("--installer", required=True, type=Path)
    args = parser.parse_args()
    require(os.environ.get("DISPLAY"), "a client needs a screen; run this under xvfb-run")
    os.environ.update(SICKOS_DRIVE="true", TRY_VEHICLE=f"mts:mtsofficialpack.{args.item}", TRY_NAME=args.vehicle,
                      TRY_WHEEL=args.wheel, QUAD_ROUTE="171 160 955 0 1")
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
    world.install_neoforge(root, neoforge)
    world.write_preset(root, work / "logs")
    shutil.copytree(root / "config", base / "kept" / "config")
    old.add_logger(root)
    world.boot(root, "make-ground", work / "logs", make_ground)
    shutil.copytree(root / "world", base / "kept" / "world")
    shutil.copytree(root / "mods", base / "kept" / "mods")
    world.install(base / "client", args.bootstrap.resolve(), args.installer.resolve(), "client")
    world.check_install(roster, base / "client", "client")
    (base / "client" / "options.txt").write_text(client.OPTIONS, encoding="utf-8")
    project = work / "probe"
    shutil.copytree(client.FIXTURE, project)
    shutil.copy(HERE / "DriveProbe.java", project / "src/main/java/sickostest/DriveProbe.java")

    results, failed = [], []
    for name in args.runs.split(","):
        print(f"::group::{name} with {args.vehicle}", flush=True)
        try:
            results.append(drive(name, base, work, args.vehicle, neoforge, project, args.previous.resolve()))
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
