"""python3 -m unittest discover -s tools/drive -v"""
import copy
import io
import json
import sys
import unittest
from contextlib import redirect_stdout
from math import cos, degrees, dist, exp, radians, sin, tan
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

    def test_a_tremble_is_no_slide_but_a_drift_is(self):
        steps = lambda *sideways: [(tick, side, 0., .2, 1) for tick, side in enumerate(sideways)]
        self.assertAlmostEqual(max(trailer_path.slides(steps(0., .07, -.07, .07, 0.), 0.)), .035)
        self.assertAlmostEqual(max(trailer_path.slides(steps(0., .07, .07, 0.), 0.)), .07)
        self.assertAlmostEqual(max(trailer_path.slides([(2, .14, 0., .4, 2)], 0.)), .07)

    def test_a_trailer_that_never_turned_says_nothing(self):
        self.assertEqual(trailer_path.study(drive(10, 2.1, 0), {"0:all": (0, 50)}), {})

    def test_reads_rows_from_a_log(self):
        line = "2026-01-01T00:00:00Z ROW new " + ",".join(["7", "1.5", "160", "9", "0", "0", "3", ".2"] + ["0"] * 6 + ["%d", "1", "160", "5", "0", "0", "4", "2"])
        self.assertEqual(trailer_path.tracks([line % 1, line % 0, "ROW too,short"]), {"new": [(7, 1.5, 9., 3., 1., 5., 4.)]})


class Judge(unittest.TestCase):
    def faulty(self, words, *changes):
        for change in changes:
            result = copy.deepcopy(GOOD)
            change(result)
            found = judge.faults(result)
            self.assertEqual([words in fault for fault in found], [True], found)

    def later(self, coupled, end, **phases):
        """GOOD, then more phases with the blocks driven in each: the trailer let go, taken again, ..."""
        result = copy.deepcopy(GOOD)
        for name, blocks in phases.items():
            name = f"{len(result)}:{name.replace('_', '-').replace('drive-on', 'drive on')}"
            result[name] = {"minUp": 1, "blocks": blocks}
            result["trailer"]["sharpest angle in"][name] = 2.
        result["trailer"]["sharpest angle in"]["1:back unsteered"] = 20.  # nothing excuses a fold once the hook changed
        result["trailer"].update({"coupled": coupled, "coupled at the end": end})
        return result

    def test_a_fold_the_wheels_rolled_into_is_no_fault(self):
        self.assertEqual(judge.faults(GOOD), [])

    def test_other_folds_are(self):
        self.faulty("jackknifed", lambda r: r["trailer"].pop(judge.ROLLING), lambda r: r["trailer"][judge.ROLLING].pop("1:back unsteered"))

    def test_no_excuse_for_a_fold_once_the_hook_changed(self):
        for change in ("qa_recouple", "qa_rehook"):
            result = self.later([0, 1], 1, qa_uncouple=0, **{change: 0}, drive_on=5)
            self.assertEqual(judge.faults(result), [])
            result["trailer"]["sharpest angle in"]["1:back unsteered"] = 180.
            self.assertEqual(len(judge.faults(result)), 1)
            self.assertIn("jackknifed", judge.faults(result)[0])

    def test_a_dragged_trailer(self):
        self.faulty("pushed sideways", lambda r: r["trailer"][judge.ROLLING]["0:forward"].update({judge.SLIDE: .11}))

    def test_tipping_and_throwing(self):
        self.faulty("the driven vehicle tips over", lambda r: r["0:forward"].update(minUp=-.9))
        self.faulty("the trailer tips over", lambda r: r["trailer"].update(minUp=.3))
        self.faulty("moves 1.134 blocks", lambda r: r["farthest in one tick"].update({"driven vehicle": 1.134}))

    def test_a_trailer_that_comes_off(self):
        self.faulty("never coupled", lambda r: r["trailer"].update({"coupled": [0, 0], "coupled at the end": 0}))
        self.faulty("isn't coupled at the end", lambda r: r["trailer"].update({"coupled at the end": 0}))
        self.faulty("came off", lambda r: r["trailer"].update(coupled=[0, 1]))
        for result, words in ((self.later([0, 1], 0, qa_uncouple=0), None), (self.later([0, 1], 1, qa_uncouple=0), "still coupled"),
                              (self.later([0, 1], 1, qa_uncouple=0, qa_recouple=0, drive_on=5), None),
                              (self.later([0, 1], 0, qa_uncouple=0, qa_recouple=0, drive_on=5), "isn't coupled at the end"),
                              (self.later([0, 1], 0, qa_rehook=0, drive_on=5), "isn't coupled at the end")):
            found = judge.faults(result)
            self.assertEqual([words in fault for fault in found], [True] if words else [], found)

    def test_a_drive_that_didnt_happen(self):
        self.faulty("doesn't move in '0:forward'", lambda r: r["0:forward"].update(blocks=0))
        found = judge.faults(self.later([0, 1], 1, qa_uncouple=0, qa_recouple=0, drive_on=.85))
        self.assertEqual(found, ["doesn't drive on after coupling: 0.85 blocks"])
        steps = {"farthest in one tick": {"driven vehicle": 0}}
        self.assertEqual(judge.faults({"run": "new", **steps}), ["nothing was driven"])
        self.assertEqual(judge.faults({"run": "new", **steps, "0:still": {"minUp": 1, "blocks": 0}, "1:brake": {"minUp": 1, "blocks": 0}}), ["nothing was driven"])
        self.assertEqual(judge.faults({"run": "new", **steps, "0:still": {"minUp": 1, "blocks": 0}, "1:forward": {"minUp": 1, "blocks": 4}, "2:coast": {"minUp": 1, "blocks": 0}}), [])

    def test_every_figure_has_to_be_there(self):
        places = ((("0:forward",), "minUp"), (("0:forward",), "blocks"), (("trailer",), "minUp"), (("trailer",), "coupled"), (("trailer",), "coupled at the end"),
                  (("trailer", "sharpest angle in"), "0:forward"), (("trailer", judge.ROLLING, "0:forward"), judge.SLIDE),
                  (("farthest in one tick",), "driven vehicle"), (("farthest in one tick",), "trailer"))
        for path, key in places:
            for value in ("gone", None, float("nan"), float("inf"), -float("inf"), "1", True, []):
                result = copy.deepcopy(GOOD)
                holder = result
                for step in path:
                    holder = holder[step]
                if value == "gone":
                    del holder[key]
                else:
                    holder[key] = value
                found = json.loads(json.dumps(result)) and judge.faults(result)
                self.assertEqual(["measured" in fault for fault in found], [True], (path, key, value, found))
        for key in ("trailer", "farthest in one tick", "0:forward"):
            self.assertTrue(judge.faults({**copy.deepcopy(GOOD), key: None}), key)
        self.assertTrue(judge.faults({key: value for key, value in GOOD.items() if key != "farthest in one tick"}))

    def test_a_vehicle_without_a_trailer(self):
        self.assertEqual(judge.faults({"run": "new", "0:forward": {"minUp": .9, "blocks": 3}, "farthest in one tick": {"driven vehicle": .2}}), [])


def rows(run, *ticks, towing=1):
    return [f"ROW {run} {tick}," + ",".join(["0"] * 13 + [str(towing)] + ["0"] * 7) for tick in ticks]


def fast(change=None, trailer=False, every=2, start=0.):
    """A result and rows of a car that is driven to .75 blocks a tick, brakes and stands: 100 ticks in all.
    change(tick, ticks): edits what one tick holds before it's driven, or any other."""
    steps = [min(start + .015 * tick, .75) for tick in range(65)] + [max(0, .75 - .03 * tick) for tick in range(1, 36)]
    ticks = [{"move": [0., 0., step], "throttle": float(tick < 65), "wheels": 4, "towing": 1, "twheels": 2, "tmove": [0., 0., step]} for tick, step in enumerate(steps)]
    if change:
        change(ticks)
    lines, place, tplace, most, tmost = [], [0., 160., 0.], [0., 160., -8.], 0., 0.
    for tick, now in enumerate([{**ticks[0], "move": [0.] * 3, "tmove": [0.] * 3}] + ticks):
        most, tmost = max(most, dist(now["move"], (0, 0, 0))), max(tmost, dist(now["tmove"], (0, 0, 0)))
        place, tplace = ([x + step for x, step in zip(*pair)] for pair in ((place, now["move"]), (tplace, now["tmove"])))
        row = [tick, *place, 0, 0, 0, 0, now["throttle"], 0, 1, 900, now["wheels"], 0] + trailer * [now["towing"], *tplace, 0, 0, 0, now["twheels"]]
        if tick % every == 0 and not now.get("unseen"):
            lines.append("ROW new " + ",".join(f"{value:.4f}" if isinstance(value, float) else str(value) for value in row))
    result = {"run": "new", "0:w": {"minUp": 1, "blocks": 30, "ticks": 65}, "1:brake": {"minUp": 1, "blocks": 8, "ticks": 35}, judge.TICKS: [0, 100],
              "farthest in one tick": {"driven vehicle": round(most, 3), **({"trailer": round(tmost, 3)} if trailer else {})}}
    if trailer:
        result["trailer"] = {"minUp": 1, "coupled": [1, 1], "coupled at the end": 1, "sharpest angle in": {"0:w": 1., "1:brake": 1.}}
    return result, lines


class FastCar(unittest.TestCase):
    """More than STEP in a tick is a fault, unless the rows show that the car was driven that fast."""

    def found(self, result, lines):
        return judge.faults(result, judge.path(lines, "new"))

    def jumps(self, words, *changes, **options):
        for change in changes:
            result, lines = fast(change, **options)
            found = self.found(result, lines)
            self.assertTrue([fault for fault in found if "in one tick" in fault and words in fault], (words, found))

    def test_a_car_driven_fast_is_no_jump(self):
        for options in ({}, {"every": 1}, {"trailer": True}):
            result, lines = fast(**options)
            self.assertEqual(self.found(result, lines), [])

    def test_a_real_jump_at_any_speed(self):
        def moves(tick, *step):
            return lambda ticks: ticks[tick].update(move=list(step))

        def thrown(ticks):  # from .15 blocks a tick to .9, and slower from there
            for i in range(10, 40):
                ticks[i]["move"] = [0., 0., .9 - .02 * (i - 10)]

        self.jumps("at once", thrown, moves(5, 0., 0., 1.), moves(60, 0., 0., 1.4), moves(60, 0., .6, .75), moves(60, 0., 0., -.75), moves(90, 0., 0., 1.4))

    def test_a_sideways_kick_at_full_speed(self):
        self.jumps("at once", lambda ticks: [ticks[i].update(move=[.4, 0., .63]) for i in range(56, 65)])

    def test_a_dead_stop_just_over_the_limit(self):
        """The rows show the mean of two ticks, so they can stay under the limit that the result is over."""
        def stops(ticks):
            for i, tick in enumerate(ticks):
                tick["move"] = [0., 0., min(.0085 * i, .507) if i < 60 else .05]

        result, lines = fast(stops)
        self.assertLess(max(float(b.split(",")[3]) - float(a.split(",")[3]) for a, b in zip(lines, lines[1:])) / 2, judge.STEP)
        self.jumps("at once", stops)
        self.jumps("at once", lambda ticks: [tick.update(move=[0., 0., 0.]) for tick in ticks[60:]], lambda ticks: ticks[64].update(move=[0., 0., 0.]))

    def test_a_flying_car_and_one_nobody_drives(self):
        self.jumps("no wheel on the ground", lambda ticks: [ticks[i].update(wheels=0) for i in (40, 41, 42)])
        self.jumps("with the throttle off", lambda ticks: [tick.update(throttle=0.) for tick in ticks])

    def test_a_trailer_has_to_be_pulled(self):
        self.jumps("nothing pulls it", lambda ticks: [ticks[i].update(towing=0) for i in range(50, 60)], trailer=True)
        self.jumps("the trailer moves 1.2 blocks in one tick, and its step changes", lambda ticks: ticks[50].update(tmove=[0., 0., 1.2]), trailer=True)

    def test_what_the_rows_dont_show_counts(self):
        self.jumps("no rows between tick 38 and 52", lambda ticks: [ticks[i].update(unseen=True) for i in range(39, 50)])
        self.jumps("from everyday speed", None, start=.4)
        result, lines = fast()
        for changed, rows, words in ((result, [], "no rows"), (result, ["ROW other" + line[7:] for line in lines], "no rows"),
                                     (result, lines + [lines[30].replace("160.0000", "160.1000")], "no rows"),
                                     ({**result, judge.TICKS: None}, lines, "no rows"), ({**result, judge.TICKS: [70, 100]}, lines, "from everyday speed"),
                                     ({**result, "farthest in one tick": {"driven vehicle": 1.1}}, lines, "don't show that step")):
            found = self.found(changed, rows)
            self.assertEqual([words in fault for fault in found], [True], (words, found))
        self.assertEqual(len(judge.faults(result)), 1)

    def test_a_jump_where_rows_are_missing(self):
        """However slow the car is there: at the start, at the end, in between, and with a single row gone."""
        for jump, gone, words in ((1, range(0, 10), "tick 0 and 10"), (96, range(91, 101), "tick 90 and 100"), (12, range(6, 16), "tick 4 and 16"),
                                  (5, [6], "tick 4 and 8")):
            result, lines = fast(lambda ticks: ticks[jump].update(move=[0., 0., .75]))
            kept = [line for line in lines if int(line.split()[2].split(",")[0]) not in gone]
            self.assertLess(len(kept), len(lines))
            found = self.found(result, kept)
            self.assertEqual([f"no rows between {words}" in fault for fault in found], [True], found)

    def test_a_jump_of_a_slow_car_as_far_as_the_fast_car_goes(self):
        """The result then names a step that the rows do show, and the jump shows as half of one."""
        for far in (.55, .65, .75):
            self.jumps("at once", *(lambda ticks, tick=tick: ticks[tick].update(move=[0., 0., far]) for tick in (4, 5, 12, 95)))


def joint(tick, number=7, valid="true", filters="20/20"):
    return f"DIVT K {tick} trailer joint={number} valid={valid} impulse=(0) filters={filters}"


def timed(first, *ticks, result=GOOD):
    """The result with the ticks it drove: so many in each phase."""
    result = copy.deepcopy(result)
    for name, count in zip(judge.drive_phases(result), ticks):
        result[name]["ticks"] = count
    return {**result, judge.TICKS: [first, first + sum(ticks)]}


def coupled_again(first, *ticks):
    """A drive whose trailer is let go in its third phase and coupled again in its fourth."""
    more = {"2:qa-uncouple": {"minUp": 1, "blocks": 0}, "3:qa-recouple": {"minUp": 1, "blocks": 0}, "4:drive on": {"minUp": 1, "blocks": 9}}
    return timed(first, *ticks, result={**GOOD, **dict(list(more.items())[:len(ticks) - 2]), "trailer": {**GOOD["trailer"], "coupled": [0, 1]}})


class Joint(unittest.TestCase):
    def test_one_joint_whole_until_somebody_couples_again(self):
        good = timed(100, 20, 20)
        once = timed(100, 20, 10, 10, result={**GOOD, "2:qa-recouple": {"minUp": 1, "blocks": 0}})
        for lines, result, words in (([joint(110), joint(130)], good, None), ([joint(110), joint(130, 8)], good, "between tick 110 and 130"),
                                     ([joint(120), joint(140, 8)], once, None), ([joint(110), joint(120, 8), joint(130, 9)], once, "between tick 110 and 120"),
                                     ([joint(110, valid="false")], good, "broken at tick 110"), ([joint(110, filters="19/20")], good, "19 of 20"),
                                     ([joint(50, valid="false"), joint(110), joint(141, 8), joint(143, 9)], good, None)):
            found, unseen = judge.joint_check(rows("new", *range(100, 141, 2)), lines, result)
            self.assertEqual([words in fault for fault in found], [True] if words else [], (lines, found))
            self.assertEqual(unseen, "")

    def unseen(self, ticks, joints, result):
        found, unseen = judge.joint_check(ticks, joints, result)
        self.assertEqual(found, [])
        return unseen

    def test_ticks_between_two_looks_at_the_joint(self):
        ticks, good = rows("new", *range(100, 401, 2)), timed(100, 200, 100)
        every = [joint(tick) for tick in range(100, 401, 10)]
        self.assertEqual(self.unseen(ticks, every, good), "")
        self.assertEqual(self.unseen(ticks, every[::4] + every[-1:], good), "")
        self.assertEqual(self.unseen(ticks, [], good), "the hitch joint isn't in this log")
        for left, words in ((every[::8] + every[-1:], "between tick 100 and 180"), (every[:12], "between tick 210 and 400"),
                            (every[12:], "between tick 100 and 220"), (every[:3] + every[20:], "between tick 120 and 300"),
                            ([joint(100)] + [joint(tick) for tick in range(141, 401, 10)], "between tick 100 and 141")):
            self.assertIn(words, self.unseen(ticks, left, good))

    def test_every_time_it_is_coupled_counts(self):
        result = coupled_again(100, 60, 40, 100, 100)
        apart = rows("new", *range(100, 201, 2)) + rows("new", *range(202, 301, 2), towing=0) + rows("new", *range(302, 401, 2))
        first, second = ([joint(tick, number) for tick in range(start, start + 101, 10)] for start, number in ((100, 7), (302, 8)))
        self.assertEqual(self.unseen(apart, first + second, result), "")
        self.assertIn("between tick 302 and 400", self.unseen(apart, first, result))
        short = rows("new", *range(100, 380, 2)) + rows("new", *range(380, 390, 2), towing=0) + rows("new", *range(390, 401, 2))
        self.assertIn("between tick 390 and 400", self.unseen(short, [joint(tick) for tick in range(100, 380, 10)], coupled_again(100, 260, 19, 10, 11)))

    def hitch(self, coupled, looks, result, words):
        """What the judge says of a drive whose trailer is held at the ticks `coupled` says. words: None = proven whole."""
        first, last = result[judge.TICKS]
        lines = [line for tick in range(first, last + 1, 2) for line in rows("new", tick, towing=int(coupled(tick)))]
        found, unseen = judge.joint_check(lines, looks, result)
        if words is None:
            self.assertEqual((found, unseen), ([], ""))
        else:
            self.assertTrue(any(words in said for said in (*found, unseen)), (words, found, unseen))
        return found

    def test_a_trailer_lets_go_only_in_the_phase_that_asks(self):
        result = coupled_again(0, 20, 0, 6, 6, 20)
        right = lambda tick: not 20 < tick <= 28
        looks = [joint(2), joint(20), joint(30, 8), joint(50, 8)]
        self.hitch(right, looks, result, None)
        self.hitch(right, looks + [joint(22)], result, None)  # its joint goes within the tick
        early = lambda tick: not 6 <= tick <= 12
        found = self.hitch(early, [joint(2), joint(14, 8), joint(50, 8)], result, "comes off at tick 6 in '0:forward'")
        self.assertTrue(any("built anew between tick" in fault for fault in found), found)
        self.hitch(lambda tick: True, [joint(2), joint(30, 8), joint(50, 8)], result, "still held at the end of '2:qa-uncouple'")
        self.hitch(lambda tick: tick <= 20, [joint(2), joint(20)], result, "not coupled at the end of '3:qa-recouple'")
        self.hitch(lambda tick: right(tick) and tick != 40, looks, result, "comes off at tick 40 in '4:drive on'")
        self.hitch(lambda tick: right(tick) or tick == 24, looks, result, "is coupled at tick 24 in '2:qa-uncouple'")
        self.hitch(right, [joint(2), joint(20), joint(30), joint(50)], result, "no look shows the new joint of '3:qa-recouple'")
        self.hitch(right, looks[:-1] + [joint(40, 9), joint(50, 9)], result, "built anew between tick 30 and 40")
        self.hitch(right, looks + [joint(26)], result, "there is a hitch joint at tick 26, but no trailer is held")

    def test_a_trailer_that_moves_to_another_hook(self):
        result = timed(0, 20, 0, 20, 20, result={**GOOD, "2:qa-rehook": {"minUp": 1, "blocks": 0}, "3:drive on": {"minUp": 1, "blocks": 9}})
        always = lambda tick: True
        self.hitch(always, [joint(10), joint(20), joint(22, 8), joint(50, 8)], result, None)
        self.hitch(always, [joint(10), joint(22), joint(40, 8), joint(50, 8)], result, None)
        self.hitch(always, [joint(8), joint(40, 8), joint(50, 8)], result, "don't show that the joint was built anew in '2:qa-rehook'")
        self.hitch(always, [joint(21), joint(52, 8)], result, "don't show that the joint was built anew in '2:qa-rehook'")
        self.hitch(always, [joint(10), joint(15, 8), joint(22, 9), joint(50, 9)], result, "built anew between tick 10 and 15")
        away = {**result, "trailer": {**result["trailer"], "coupled": [0, 1]}}
        self.hitch(lambda tick: not 24 <= tick <= 28, [joint(10), joint(20), joint(30, 8), joint(50, 8)], away, None)
        self.hitch(lambda tick: tick not in (24, 30), [joint(10), joint(20), joint(32, 8), joint(50, 8)], away, "comes off at tick 30")

    def test_the_result_and_the_rows_have_to_agree(self):
        result, looks = coupled_again(0, 20, 0, 6, 6, 20), [joint(0), joint(20), joint(30, 8), joint(50, 8)]
        right = lambda tick: not 20 < tick <= 28
        self.hitch(lambda tick: right(tick) and tick < 52, looks, result, "1 trailers were held at the end, the last row says 0")
        plain = timed(0, 26, 26)
        self.hitch(lambda tick: tick < 52, [joint(0), joint(40)], plain, "comes off at tick 52")
        said = lambda result, *held: {**result, "trailer": {**result["trailer"], "coupled": list(held)}}
        self.hitch(right, looks, said(result, 1, 1), "the result says that [1, 1] trailers were held, the rows say [0, 1]")
        self.hitch(lambda tick: True, [joint(0), joint(40)], said(plain, 0, 1), "the rows only show [1, 1]")

    def test_a_log_that_contradicts_itself(self):
        good, ticks, looks = timed(100, 20, 20), rows("new", *range(100, 141, 2)), [joint(110), joint(130)]
        self.assertEqual(judge.joint_check(ticks * 2, looks * 2, good), ([], ""))
        for more, look in ((rows("new", 120, towing=0), []), ([line.replace("0,0,1", "0,9,1") for line in rows("new", 120)], []),
                           ([], [joint(110, 8)]), ([], [joint(110, valid="false")]), ([], [joint(110, filters="19/20")])):
            for order in (1, -1):
                found, _ = judge.joint_check((ticks + more)[::order], (looks + look)[::order], good)
                self.assertTrue(any("contradicts itself" in fault for fault in found), (more, look, found))

    def test_what_is_outside_the_declared_drive_doesnt_count(self):
        good, looks = timed(100, 20, 20), [joint(110), joint(130)]
        around = rows("new", *range(40, 100, 2), towing=0) + rows("new", *range(142, 200, 2), towing=0)
        self.assertEqual(judge.joint_check(rows("new", *range(100, 141, 2)) + around, looks + [joint(60, 3), joint(60, 4), joint(150, 9, "false")], good), ([], ""))
        self.assertEqual(self.unseen(rows("new", *range(40, 100, 2)), looks, good), "the hitch joint isn't in this log")
        self.assertIn("no rows between tick 100 and 120", self.unseen(rows("new", *range(40, 100, 2), *range(120, 200, 2)), looks, good))
        self.assertEqual(self.unseen(rows("new", *range(100, 141, 2)), [joint(98), joint(142)], good), "the hitch joint isn't in this log")

    def test_rows_have_to_cover_the_drive(self):
        every, good = [joint(tick) for tick in range(100, 401, 10)], timed(100, 200, 100)
        for ticks, words in ((rows("new", 140), "no rows between tick 100 and 140"), ([], "isn't in this log"),
                             (rows("new", *range(100, 300, 2)), "no rows between tick 298 and 400"),
                             (rows("new", *range(200, 401, 2)), "no rows between tick 100 and 200"),
                             (rows("new", *range(100, 200, 2), *range(206, 401, 2)), "no rows between tick 198 and 206"),
                             (rows("new", *range(100, 200, 2)) + ["ROW new 2x0,1,2"] * 9 + rows("new", *range(260, 401, 2)), "no rows between tick 198 and 260")):
            self.assertIn(words, self.unseen(ticks, every, good))

    def test_the_result_has_to_say_what_it_drove(self):
        ticks, every = rows("new", *range(100, 401, 2)), [joint(tick) for tick in range(100, 401, 10)]
        for span in (None, [], [100], [400, 100], [100, "400"], [100, float("nan")], [True, 400], 300):
            self.assertIn("doesn't say from which tick", self.unseen(ticks, every, {**timed(100, 200, 100), judge.TICKS: span}))
        for counts in ((200, 90), (200, None), (400, -100), (200, 100.)):
            result = {**timed(100, 200, 100), **{name: {**GOOD[name], "ticks": count} for name, count in zip(judge.drive_phases(GOOD), counts)}}
            self.assertIn("don't make up the drive", self.unseen(ticks, every, result))

    def test_every_drive_in_a_log_has_its_own(self):
        lines = ["FORCES logs/a/", joint(1), "FORCES logs/b/", joint(2), joint(3), "FORCES logs/other", joint(4)]
        self.assertEqual({run: len(mine) for run, mine in judge.joint_lines(lines, ["a", "b"]).items()}, {"a": 1, "b": 2})
        self.assertEqual({run: len(mine) for run, mine in judge.joint_lines([joint(1)], ["a", "b"]).items()}, {"a": 0, "b": 0})
        self.assertEqual({run: len(mine) for run, mine in judge.joint_lines([joint(1)], ["a"]).items()}, {"a": 1})


class Main(unittest.TestCase):
    def run_it(self, lines, *options):
        with redirect_stdout(io.StringIO()) as said:
            code = judge.main(lines, options)
        return code, said.getvalue()

    def log(self, *results):
        return [f"2026-01-01T00:00:00Z RESULT {json.dumps(result)}\n" for result in results]

    def test_exit_codes(self):
        bad = {**GOOD, "0:forward": {"minUp": 0, "blocks": 1}}
        for lines, options, code in ((self.log(GOOD), (), 0), (self.log(GOOD, bad), (), 1), (self.log(bad), ("--expect-fault",), 0),
                                     (self.log(bad, GOOD), ("--expect-fault",), 1), ([], (), 1), ([], ("--expect-fault",), 1)):
            self.assertEqual(self.run_it(lines, *options)[0], code)

    def test_a_missing_joint_is_said_and_can_fail(self):
        code, said = self.run_it(self.log(GOOD))
        self.assertEqual((code, "unverified: the hitch joint isn't in this log" in said), (0, True))
        self.assertEqual(self.run_it(self.log(GOOD), "--need-joint")[0], 1)
        good = self.log(timed(0, 40, 40))
        whole = good + rows("new", *range(0, 81, 2)) + [joint(0), joint(40), joint(80)]
        code, said = self.run_it(whole, "--need-joint")
        self.assertEqual((code, "unverified" in said), (0, False))
        for part in (good + rows("new", *range(81)) + [joint(0), joint(80)], good + rows("new", 40) + [joint(40)],
                     self.log(GOOD) + rows("new", *range(81)) + [joint(0), joint(40), joint(80)]):
            self.assertEqual(self.run_it(part, "--need-joint")[0], 1)
            code, said = self.run_it(part)
            self.assertEqual((code, "unverified" in said), (0, True))

    def test_letting_go_and_coupling_again_from_the_log_alone(self):
        def drive(result, loose, *looks):
            result["trailer"]["sharpest angle in"] = {name: 0 for name in judge.drive_phases(result)}
            lines = [line for tick in range(0, 53, 2) for line in rows("new", tick, towing=int(tick not in loose))]
            return self.run_it(self.log(result) + lines + list(looks), "--need-joint")[0]
        asked = [joint(2), joint(20), joint(30, 8), joint(50, 8)]
        self.assertEqual(drive(coupled_again(0, 20, 0, 6, 6, 20), range(22, 29), *asked), 0)
        self.assertEqual(drive(coupled_again(0, 20, 0, 6, 6, 20), range(6, 13), joint(2), joint(14, 8), joint(50, 8)), 1)
        self.assertEqual(drive(coupled_again(0, 20, 0, 6, 6, 20), [*range(22, 29), 52], *asked), 1)
        self.assertEqual(drive(timed(0, 26, 26), [], joint(0), joint(40)), 0)
        self.assertEqual(drive(timed(0, 26, 26), [52], joint(0), joint(40)), 1)

    def test_a_broken_joint_in_the_second_of_two_drives(self):
        second = {**GOOD, "run": "again"}
        lines = self.log(GOOD, second) + rows("new", 100) + rows("again", 100) + ["FORCES x/new/", joint(100), "FORCES x/again/", joint(100, valid="false")]
        code, said = self.run_it(lines)
        self.assertEqual(code, 1)
        self.assertIn("again truck: the hitch joint is broken at tick 100", said)
        self.assertIn("new truck: no fault found", said)

    def test_the_course_is_a_measurement_apart(self):
        result = copy.deepcopy(GOOD)
        result["trailer"][judge.ROLLING]["1:back unsteered"]["farthest from it"] = 44.
        code, said = self.run_it(self.log(result))
        self.assertEqual(code, 0)
        self.assertIn("course: at most 44.0 degrees", said)
        self.assertIn("Not judged here", said)


if __name__ == "__main__":
    unittest.main()
