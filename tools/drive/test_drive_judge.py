"""python3 -m unittest discover -s tools/drive -v"""
import copy
import io
import json
import sys
import unittest
from contextlib import redirect_stdout
from math import cos, degrees, exp, radians, sin, tan
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import judge  # noqa: E402
import trailer_path  # noqa: E402

GOOD = {"run": "new", "vehicle": "truck", "0:forward": {"minUp": .999, "blocks": 20}, "1:back unsteered": {"minUp": .999, "blocks": 18},
        "trailer": {"minUp": .97, "coupled": [1, 1], "coupled at the end": 1, "sharpest angle in": {"0:forward": 1.4, "1:back unsteered": 180.0},
                    judge.ROLLING: {"hook to axle": 2.1, "0:forward": {judge.SLIDE: .005}, "1:back unsteered": {judge.SLIDE: .013}}},
        "farthest in one tick": {"driven vehicle": .24, "trailer": .24}}


def drive(blocks, length, start, twist=0., steer=0., hitch=-1.5, hook=2.):
    """Rows of a truck that drives so many blocks (back when negative) and a trailer that rolls after it. twist: degrees a tick on top."""
    x = z = 0.
    yaw, tyaw, rows, speed = 0., radians(start), [], .2 if blocks > 0 else -.2
    for tick in range(int(abs(blocks) / .2) + 1):
        hx, hz = x + hitch * sin(yaw), z + hitch * cos(yaw)
        rows.append((tick, x, z, degrees(yaw), hx - hook * sin(tyaw), hz - hook * cos(tyaw), degrees(tyaw)))
        for _ in range(50):
            x, z, yaw = x + speed / 50 * sin(yaw), z + speed / 50 * cos(yaw), yaw + speed / 50 * tan(radians(steer)) / 3
            nx, nz = x + hitch * sin(yaw), z + hitch * cos(yaw)
            tyaw += ((nx - hx) * cos(tyaw) - (nz - hz) * sin(tyaw)) / length + radians(twist) / 50
            hx, hz = nx, nz
    return rows


def judged(rows):
    said = trailer_path.study(rows, {"0:all": (0, len(rows))})
    return said, said["0:all"]


class TrailerPath(unittest.TestCase):
    def test_finds_hitch_hook_and_axle(self):
        for length in (2.1, 5.):
            for blocks, steer in ((15, 15), (-6, 0), (-6, 10)):
                said, _ = judged(drive(blocks, length, 5, steer=steer))
                self.assertAlmostEqual(said["hitch z"], -1.5, 1)
                self.assertAlmostEqual(said["hook z"], 2., 1)
                self.assertAlmostEqual(said["hook to axle"], length, 1)

    def test_a_rolling_trailer_folds_by_itself_when_pushed_back(self):
        _, short = judged(drive(-16, 2.1, 1))
        _, long = judged(drive(-5, 5., 1))
        self.assertGreater(abs(short["angle"][1]), 170)
        self.assertAlmostEqual(abs(long["angle"][1]), exp(1), 1)
        for said in (short, long):
            self.assertLess(said[judge.SLIDE], .005)
            self.assertLess(said["farthest from it"], 2)

    def test_a_twist_from_the_coupling_is_seen(self):
        rows = drive(15, 2.1, 5) + [(t + 200, *rest) for t, *rest in drive(15, 2.1, 5, twist=4.)]
        said = trailer_path.study(rows, {"0:rolls": (0, 75), "1:twisted": (200, 275)})
        self.assertLess(said["0:rolls"][judge.SLIDE], judge.SIDEWAYS)
        self.assertGreater(said["1:twisted"][judge.SLIDE], judge.SIDEWAYS)

    def test_a_trailer_that_never_turned_says_nothing(self):
        self.assertEqual(trailer_path.study(drive(10, 2.1, 0), {"0:all": (0, 50)}), {})

    def test_reads_rows_from_a_log(self):
        line = "2026-01-01T00:00:00Z ROW new " + ",".join(["7", "1.5", "160", "9", "0", "0", "3", ".2"] + ["0"] * 6 + ["%d", "1", "160", "5", "0", "0", "4", "2"])
        self.assertEqual(trailer_path.tracks([line % 1, line % 0, "ROW too,short"]), {"new": [(7, 1.5, 9., 3., 1., 5., 4.)]})


class Judge(unittest.TestCase):
    def faulty(self, words, change):
        result = copy.deepcopy(GOOD)
        change(result)
        self.assertEqual([words in fault for fault in judge.faults(result)], [True])

    def test_a_fold_the_wheels_rolled_into_is_no_fault(self):
        self.assertEqual(judge.faults(GOOD), [])

    def test_other_folds_are(self):
        self.faulty("jackknifed", lambda r: r["trailer"].pop(judge.ROLLING))
        self.faulty("jackknifed", lambda r: r["trailer"][judge.ROLLING].pop("1:back unsteered"))
        self.faulty("jackknifed", lambda r: r.update({"2:qa-recouple": {"minUp": 1, "blocks": 0}}))

    def test_a_dragged_trailer(self):
        self.faulty("pushed sideways", lambda r: r["trailer"][judge.ROLLING]["0:forward"].update({judge.SLIDE: .11}))

    def test_tipping_throwing_and_not_coupling(self):
        self.faulty("the driven vehicle tips over", lambda r: r["0:forward"].update(minUp=-.9))
        self.faulty("the trailer tips over", lambda r: r["trailer"].update(minUp=.3))
        self.faulty("never coupled", lambda r: r["trailer"].update(coupled=[0, 0]))
        self.faulty("moves 1.134 blocks", lambda r: r["farthest in one tick"].update({"driven vehicle": 1.134}))
        self.faulty("doesn't drive on", lambda r: r.update({"2:drive on": {"minUp": 1, "blocks": .85}}))
        self.assertEqual(judge.faults({"run": "new"}), ["nothing was driven"])

    def test_a_vehicle_without_a_trailer(self):
        self.assertEqual(judge.faults({"run": "new", "0:forward": {"minUp": .9, "blocks": 3}}), [])

    def test_the_joint_itself(self):
        rows = ["ROW new 100,0", "ROW new 200,0"]
        line = lambda tick, joint=7, valid="true", filters="20/20": f"DIVT K {tick} trailer joint={joint} valid={valid} impulse=(0) filters={filters}"
        once = {**GOOD, "2:qa-recouple": {"minUp": 1, "blocks": 0}}
        for lines, result, words in ((["no joint"], GOOD, None), ([line(110), line(120)], GOOD, None), ([line(110), line(120, joint=8)], GOOD, "built anew 1 times"),
                                     ([line(110), line(120, joint=8)], once, None), ([line(110), line(120, 8), line(130, 9)], once, "built anew 2 times"),
                                     ([line(110, valid="false")], GOOD, "broken at tick 110"), ([line(110, filters="19/20")], GOOD, "19 of 20"),
                                     ([line(50, valid="false"), line(110), line(201, 8), line(203, 9)], GOOD, None)):
            found = judge.joint_faults(rows + lines, result)
            self.assertEqual([words in fault for fault in found], [True] if words else [], (lines, found))

    def test_exit_codes(self):
        bad = {**GOOD, "0:forward": {"minUp": 0, "blocks": 1}}
        say = lambda *results: [f"2026-01-01T00:00:00Z RESULT {json.dumps(result)}\n" for result in results]
        for lines, expect_fault, code in ((say(GOOD), False, 0), (say(GOOD, bad), False, 1), (say(bad), True, 0), (say(bad, GOOD), True, 1), ([], False, 1), ([], True, 1)):
            with redirect_stdout(io.StringIO()):
                self.assertEqual(judge.main(lines, expect_fault), code)


if __name__ == "__main__":
    unittest.main()
