"""python3 -m unittest discover -s tools/drive -v"""
import io
import json
import sys
import unittest
from contextlib import redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import flight  # noqa: E402
import judge  # noqa: E402

GROUND, WHEELS = 161., 3
# phase, ticks, blocks a tick up, blocks a tick ahead at its end, nose
PLANE = (("rest", 40, 0, 0, 1), ("run-up", 200, 0, .8, 1), ("lift-off", 40, .05, .8, 4), ("climb", 200, .05, .9, 8), ("level", 100, 0, .9, 2),
         ("descend", 200, -.065, .8, -2), ("roll-out", 200, 0, 0, 1), ("end", 40, 0, 0, 1))
ROTOR = (("rest", 40, 0, 0, 0), ("spin-up", 100, 0, 0, 0), ("rise", 100, .05, 0, 1), ("hover", 100, 0, 0, 1),
         ("let-down", 100, -.065, 0, 1), ("shut-down", 60, 0, 0, 0), ("end", 40, 0, 0, 0))


def fly(plan=PLANE, change=lambda row: row, run="new", keep=lambda tick: True):
    """The log of a flight. change may alter each row: [tick, x, y, z, nose, roll, yaw, speed, throttle, brake, gear, rpm, grounded, steer]."""
    tick, y, z, ahead, lift = 100, GROUND, 0., 0., 0.
    result, lines, started = {"run": run, "vehicle": "craft", judge.TICKS: [tick, tick + sum(part[1] for part in plan)]}, [], False
    for number, (name, ticks, up, pace, nose) in enumerate(plan):
        result[f"{number}:{name}"] = {"ticks": ticks}
        slope = (pace - ahead) / ticks
        for step in range(1 if started else 0, ticks + 1):
            lift += max(-.005, min(.005, up - lift))
            ahead += slope if step else 0
            y, z = max(GROUND, y + lift), z + ahead
            wheels = WHEELS if y < GROUND + .02 else 0
            if tick % 2 == 0 and keep(tick):
                row = change([tick, 0., y, z, float(nose), 0., 0., ahead, 1., 0., 1, 2000, wheels, 0.])
                lines.append(f"ROW {run} " + ",".join(map(str, row)))
            tick += 1
        started = True
    return lines + ["RESULT " + json.dumps(result)]


def at(first, last=10**9, **columns):
    """Sets columns of the rows between two ticks; a function gets the value and the ticks since the first."""
    place = {"x": 1, "y": 2, "z": 3, "nose": 4, "roll": 5, "yaw": 6, "wheels": 12}

    def change(row):
        if first <= row[0] <= last:
            for name, value in columns.items():
                row[place[name]] = value(row[place[name]], row[0] - first) if callable(value) else value
        return row
    return change


def said(lines, *options, wall=None):
    out = io.StringIO()
    with redirect_stdout(out):
        code = flight.main(lines, options, wall)
    return code, out.getvalue()


class FlightTest(unittest.TestCase):
    def fails(self, words, lines):
        code, text = said(lines)
        self.assertIn(words, text)
        self.assertEqual(code, 1)

    def test_a_plane_and_a_helicopter_that_fly_and_land_pass(self):
        for plan in (PLANE, ROTOR):
            code, text = said(fly(plan))
            self.assertIn("no fault found", text)
            self.assertIn("flight: in the air from tick", text)
            self.assertEqual(code, 0)

    def test_no_flight_is_no_pass(self):
        self.fails("no flight in this log", [])
        self.fails("it never flies: at most 0.00 blocks up", fly(change=at(0, y=GROUND, wheels=3)))
        self.fails("it never flies: at most 1.00 blocks up", fly(change=lambda row: at(0, y=min(row[2], GROUND + 1))(row)))
        self.fails("nothing says that it was meant to fly", fly((("forward", 200, 0, .5, 0), ("brake", 100, 0, 0, 0))))

    def test_a_phase_has_to_happen_not_only_to_be_named(self):
        self.fails("it never got to 'roll-out'", fly(PLANE[:6]))
        self.fails("it never got to 'climb', 'level', 'descend', 'roll-out'", fly((*PLANE[:2], ("never-off", 300, 0, 0, 1))))
        self.fails("the phases are out of order", fly((*PLANE[:3], PLANE[4], PLANE[3], *PLANE[5:])))
        self.fails("it touches the ground in '4:level'", fly(change=at(620, 630, wheels=1)))
        self.fails("it doesn't climb in '3:climb'", fly(change=at(382, 580, y=lambda y, t: GROUND + 4 - t * .001)))
        self.fails("it doesn't come down from the air in '5:descend'", fly(change=at(682, 880, y=GROUND + 10)))
        self.fails("it isn't on the ground in '1:run-up'", fly(change=at(142, 340, wheels=0)))

    def test_level_flight_keeps_its_height(self):
        def level(up, ticks=100, down=-.09):
            return (*PLANE[:4], ("level", ticks, up, .9, 2), ("descend", 200, down, .8, -2), *PLANE[6:])
        self.fails("it doesn't keep its height in '4:level': 2.4 blocks in the last 60 ticks", fly(level(.04)))
        self.fails("it doesn't keep its height in '4:level'", fly(level(-.03, down=-.065)))
        self.fails("it doesn't keep its height in '4:level'", fly(change=at(582, 681, y=lambda y, t: y + 1.5 * (t // 20 % 2))))
        self.fails("'4:level' is over before it can show anything: 38 ticks", fly(level(0, ticks=40)))
        self.assertIn("no fault found", said(fly(level(.01, down=-.075)))[1])

    def test_a_plane_flies_on_while_level(self):
        words = "it doesn't fly on in 'level'"
        still = [part if part[0] not in ("climb", "level", "descend") else (*part[:3], 0, part[4]) for part in PLANE]
        self.fails(words, fly(still))
        self.fails(words, fly((*PLANE[:4], ("level", 100, 0, 0, 2), *PLANE[5:])))  # it stops only at the end of the phase
        straight_up = [(*part[:3], 0, part[4]) for part in PLANE]
        self.fails(words, fly(straight_up))
        slower = fly((*PLANE[:4], ("level", 100, 0, .6, 2), *PLANE[5:]))
        self.assertEqual(said(slower)[0], 0, said(slower)[1])

    def test_a_hover_stays_in_its_place(self):
        self.fails("it doesn't stay in its place in '3:hover'", fly((*ROTOR[:3], ("hover", 100, 0, .3, 1), ("let-down", 100, -.065, .3, 1), *ROTOR[5:])))
        self.fails("it doesn't stay in its place in '3:hover'", fly(ROTOR, change=at(340, 440, x=lambda x, t: .02 * t)))
        self.fails("it doesn't stay in its place in '3:hover'", fly(ROTOR, change=at(340, 440, z=lambda z, t: z + .05 * min(t % 60, 60 - t % 60))))
        self.fails("it doesn't keep its height in '3:hover'", fly((*ROTOR[:3], ("hover", 100, -.02, 0, 1), *ROTOR[4:])))
        self.assertIn("no fault found", said(fly(ROTOR, change=at(340, x=lambda x, t: .01 * min(t, 100))))[1])

    def test_a_helicopter_sets_down_without_sliding(self):
        slides = (*ROTOR[:4], ("let-down", 100, -.065, .3, 1), ("shut-down", 200, 0, 0, 0), ROTOR[6])
        self.fails("it slides over the ground at 5.", fly(slides))
        self.assertEqual(said(fly())[0], 0)  # a plane rolls out

    def test_it_stays_in_the_air_until_it_lands(self):
        self.fails("it touches the ground between two flights", fly(change=at(740, 750, wheels=2)))
        self.fails("it is still in the air when the log ends", fly(change=at(740, wheels=0)))

    def test_upright_and_steady_in_the_air(self):
        self.fails("it tips over at tick 640: nose 2, roll 60 degrees", fly(change=at(640, 640, roll=60.)))
        self.fails("it tips over", fly(change=at(640, 680, nose=-50.)))
        self.fails("its movement changes by", fly(change=at(640, x=2.)))
        self.assertEqual(said(fly(change=at(640, 680, roll=20.)))[0], 0)

    def test_a_soft_landing(self):
        falls = [list(part) for part in PLANE]
        falls[5][2] = -.25
        self.fails("it comes down at", fly(falls))
        self.fails("it bounces 0.80 blocks up again", fly(change=at(920, 940, y=GROUND + .8)))

    def test_it_stops_and_stands_as_before(self):
        self.fails("it doesn't stand still at the end", fly([*PLANE[:6], ("roll-out", 200, 0, .3, 1), ("end", 40, 0, .3, 1)]))
        self.fails("it ends on 2 of the 3 wheels or skids it stood on", fly(change=at(1040, wheels=2)))
        self.fails("it isn't on the ground at the end", fly(change=at(1110, wheels=0)))
        self.fails("it ends with its nose at -12.0 degrees, and stood at 1.0", fly(change=at(1040, nose=-12.)))
        self.fails("it ends with its roll at 9.0 degrees", fly(change=at(1040, roll=9.)))

    def test_rows_have_to_show_all_of_it(self):
        self.fails("no rows between tick 600 and 606", fly(keep=lambda tick: not 600 < tick < 606))
        self.fails("no rows between", fly(keep=lambda tick: tick < 900))
        self.fails("no rows show this flight", fly(keep=lambda tick: False))
        lines = fly()
        self.fails("they contradict each other", [lines[300].replace(",0.0,", ",7.0,", 1), *lines])
        result = json.loads(lines[-1][7:])
        self.fails("don't make up the drive", [*lines[:-1], "RESULT " + json.dumps({**result, "1:run-up": {"ticks": 3}})])

    def test_a_tail_stops_at_a_wall(self):
        def roll(turn=984.8, pace=.2, back=.12, last=0, **columns):
            """Rolls back until its place is at turn, and comes off the wall again."""
            rows = [[100 + 2 * i, 0., 161., turn + (20 - i) * 2 * pace, 1., 0., 0., pace, 0., 0., 1, 0, 3, 0.] for i in range(20)]
            tick = hit = 140
            for step in range(60):
                rows.append([tick, 0., 161., turn + step * 2 * back, 1., 0., 0., back, 0., 0., 1, 0, 3, 0.])
                tick += 2
            change = at(hit + last, **columns)
            result = {"run": "new", "vehicle": "craft", judge.TICKS: [100, tick], "0:back-into-the-wall": {"ticks": tick - 100}}
            return ["ROW new " + ",".join(map(str, change(row))) for row in rows] + ["RESULT " + json.dumps(result)]

        wall = {"wall": (980, 4.75)}
        self.assertEqual(0, said(roll(), **wall)[0], said(roll(), **wall)[1])
        for words, lines in (("into the wall", roll(turn=982.5)), ("before the wall", roll(turn=986)), ("only touches", roll(pace=.05, back=.02)),
                             ("throws it back", roll(back=.3)), ("tips over", roll(roll=80)), ("hops", roll(y=162)),
                             ("ends on 1 of the 3", roll(last=60, wheels=1)), ("isn't on its wheels at the end", roll(last=60, wheels=0)),
                             ("isn't on its wheels as it comes", roll(last=-40, wheels=0, y=181)), ("isn't on its wheels as it comes", roll(last=-6, wheels=0)),
                             ("doesn't come tail first", roll(last=-40, yaw=180)), ("before the wall", roll(last=-40, yaw=180)),
                             ("doesn't come tail first", roll(last=-40, yaw=-90)), ("doesn't come tail first", roll(last=-40, yaw=340)), ("ends with its nose", roll(last=60, nose=12)),
                             ("into the wall", roll(back=-.2)), ("never rolls into the wall", roll(turn=990, back=-.02)), ("never got to", fly())):
            code, text = said(lines, **wall)
            self.assertIn(words, text)
            self.assertEqual(1, code)
            self.assertEqual(0, said(lines, "--expect-fault", **wall)[0])
        self.assertEqual(0, said(roll(last=-40, yaw=358), **wall)[0], "a heading may be told as 358 or as -2")
        some = roll()
        self.assertIn("no rows between", said(some[:20] + some[30:], **wall)[1])

    def test_a_bad_build_has_to_be_caught(self):
        self.assertEqual(said(fly(), "--expect-fault")[0], 1)
        self.assertEqual(said(fly(change=at(640, 680, nose=-50.)), "--expect-fault")[0], 0)


if __name__ == "__main__":
    unittest.main()
