"""Says what went wrong in a drive that ran to its end: running to the end is no pass by itself.

Works on what compare.summarize returns, so an earlier drive's printed RESULT can be judged again:
    python3 judge.py < job.log
"""
import json
import sys

UPRIGHT = .5        # upY of truck and trailer: 60 degrees from level. The ramp is 14, a car towed by its nose 33.
JACKKNIFE = 90      # degrees between a truck and the trailer it holds
STEP = .5           # blocks in one tick: twice what these drives reach, so more is a throw or a jump
FOLDS = ("back unsteered", "brake backing", "pull straight")  # folded by an unsteered reverse, or still coming out of it
DROVE_ON = 3        # blocks after the last change of hook


def faults(result):
    found = []
    phases = {what: said for what, said in result.items() if isinstance(said, dict) and what[0].isdigit()}
    for what, said in phases.items():
        if said["minUp"] < UPRIGHT:
            found.append(f"the driven vehicle tips over in '{what}': up {said['minUp']}")
    trailer = result.get("trailer")
    if trailer:
        if trailer["minUp"] < UPRIGHT:
            found.append(f"the trailer tips over: up {trailer['minUp']}")
        # Backing up with nobody steering folds any trailer; whether the coupling helped is what passive.py measures.
        where = trailer.get("sharpest angle in") or {"0:the drive": trailer.get("sharpest angle while coupled", 0)}
        for what, angle in where.items():
            if angle >= JACKKNIFE and what.split(":", 1)[1] not in FOLDS:
                found.append(f"jackknifed: {angle} degrees while coupled in '{what}'")
        if trailer["coupled"][1] < 1:
            found.append("the trailer was never coupled")
        if trailer.get("coupled at the end") == 0 and any("qa-recouple" in what for what in phases):
            found.append("the trailer isn't coupled at the end")
    for who, step in result.get("farthest in one tick", {}).items():
        if step > STEP:
            found.append(f"the {who} moves {step} blocks in one tick")
    for what, said in phases.items():
        if what.endswith(":drive on") and said["blocks"] < DROVE_ON:
            found.append(f"doesn't drive on after coupling: {said['blocks']} blocks")
    return found


if __name__ == "__main__":
    for line in sys.stdin:
        if "RESULT {" in line:
            result = json.loads(line[line.index("RESULT {") + 7:])
            print(result["run"], result.get("vehicle"), "FAULTS" if faults(result) else "ok", faults(result))
