import dataclasses
import random
import statistics
import tempfile
import unittest
from pathlib import Path

from uwb_sim.model import load_layout, true_distance
from uwb_sim.noise import load_los_noise, load_nlos_noise, measure
from uwb_sim.path import load_path, obstacles_at, pose_at, poses
from uwb_sim.simulate import DELIVERED, DROPPED, OUTAGE, simulate, write_outputs
from uwb_sim.timing import (
    AnchorTiming,
    Outage,
    Timing,
    TimingError,
    check_timing,
    load_timing,
    local_clock_ms,
    parse_outage,
)

ROOT = Path(__file__).resolve().parents[1]


class _Base(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.layout = load_layout(ROOT / "layouts" / "sim-layout-01.json")
        cls.walk = load_path(ROOT / "paths" / "room-to-exit.json", cls.layout)
        cls.los = load_los_noise(ROOT / "noise" / "los-default.json")
        cls.nlos = load_nlos_noise(ROOT / "noise" / "nlos-default.json")
        cls.timing = load_timing(ROOT / "timing" / "default.json")

    def run_sim(self, timing=None, outages=(), seed=1):
        return simulate(self.layout, self.walk, self.los, self.nlos, seed, timing=timing, outages=outages)

    def with_anchors(self, **changes) -> Timing:
        return Timing("test", {a: dataclasses.replace(t, **changes) for a, t in self.timing.anchors.items()})

    @staticmethod
    def join(result) -> list[tuple[dict, dict | None]]:
        by_key = {(r["anchor_id"], r["sequence"]): r for r in result.ranges}
        return [(t, by_key.get((t["anchor_id"], t["sequence"]))) for t in result.truth]


class IdealTimingTest(_Base):
    def test_ideal_file_equals_no_timing(self):
        a = self.run_sim(load_timing(ROOT / "timing" / "ideal.json"))
        b = self.run_sim()
        self.assertEqual(a.ranges, b.ranges)
        self.assertEqual(a.truth, b.truth)

    def test_ideal_reproduces_simultaneous_measurement(self):
        """S15P31C101-117과 같은 방식(모든 앵커가 같은 순간)으로 직접 계산한 측정값과 같다."""
        rng = random.Random(1)
        z = self.layout.target(self.walk.target_id).z
        expected = []
        for pose in poses(self.layout, self.walk):
            for a in self.layout.anchors:
                d = true_distance(a, pose.x, pose.y, z)
                m = measure(d, self.los.boards[a.board], obstacles_at(self.layout, pose, a), self.nlos, rng)
                expected.append("" if m is None else f"{m:.2f}")
        self.assertEqual([r["distance_m"] for r in self.run_sim().ranges], expected)

    def test_ideal_clock_and_arrival(self):
        for t, r in self.join(self.run_sim()):
            self.assertEqual(r["measured_monotonic_ms"], t["t_ms"])
            self.assertEqual(r["received_at_ms"], t["t_ms"])


class DefaultTimingTest(_Base):
    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        cls.result = simulate(cls.layout, cls.walk, cls.los, cls.nlos, 1, timing=cls.timing)

    def test_each_anchor_measures_at_its_phase(self):
        for a in self.layout.anchors:
            phase = self.timing.anchors[a.id].phase_ms
            times = [t["t_ms"] for t in self.result.truth if t["anchor_id"] == a.id]
            self.assertEqual(times, list(range(phase, round(self.walk.duration_ms()) + 1, 200))[: len(times)])

    def test_truth_position_is_at_measurement_instant(self):
        t = next(t for t in self.result.truth if t["anchor_id"] == "C" and t["t_ms"] == 12133)
        p = pose_at(self.layout, self.walk, 12133)
        self.assertEqual((t["x_m"], t["y_m"]), (f"{p.x:.3f}", f"{p.y:.3f}"))

    def test_local_clock(self):
        for t, r in self.join(self.result):
            if r is not None:
                self.assertEqual(r["measured_monotonic_ms"], local_clock_ms(t["t_ms"], self.timing.anchors[t["anchor_id"]]))

    def test_arrival_after_measurement_and_sorted(self):
        for t, r in self.join(self.result):
            if r is not None:
                self.assertGreaterEqual(r["received_at_ms"], t["t_ms"])
        arrivals = [r["received_at_ms"] for r in self.result.ranges]
        self.assertEqual(arrivals, sorted(arrivals))

    def test_mean_latency(self):
        lat = [r["received_at_ms"] - t["t_ms"] for t, r in self.join(self.result) if r is not None and t["anchor_id"] == "C"]
        self.assertAlmostEqual(statistics.fmean(lat), 15, delta=2)

    def test_boot_id_per_anchor(self):
        self.assertEqual(
            {r["anchor_id"]: r["boot_id"] for r in self.result.ranges},
            {a: f"sim-room-to-exit-seed1-{a}" for a in ("A", "B", "C")},
        )


class DropTest(_Base):
    def test_drop_rate_and_sequence_gaps(self):
        result = self.run_sim(self.with_anchors(drop_rate=0.2))
        joined = self.join(result)
        dropped = [t for t, r in joined if t["delivery"] == DROPPED]
        self.assertAlmostEqual(len(dropped) / len(joined), 0.2, delta=0.05)
        for t, r in joined:
            self.assertEqual(r is None, t["delivery"] != DELIVERED)
        seqs = sorted(r["sequence"] for r in result.ranges if r["anchor_id"] == "A")
        self.assertLess(len(seqs), seqs[-1] + 1)  # 순번에 구멍

    def test_drops_do_not_change_other_measurements(self):
        """타이밍 난수와 오차 난수가 분리되어 있다."""
        base = {(r["anchor_id"], r["sequence"]): r["distance_m"] for r in self.run_sim(self.timing).ranges}
        lossy = self.run_sim(self.with_anchors(drop_rate=0.3))
        for r in lossy.ranges:
            self.assertEqual(r["distance_m"], base[(r["anchor_id"], r["sequence"])])


class OutageTest(_Base):
    def test_outage_window(self):
        outage = Outage("A", 10000, 20000)
        result = self.run_sim(self.timing, [outage])
        a_rows = [(t, r) for t, r in self.join(result) if t["anchor_id"] == "A"]
        in_window = [(t, r) for t, r in a_rows if outage.covers(t["t_ms"])]
        self.assertEqual(len(in_window), 50)
        self.assertTrue(all(r is None and t["delivery"] == OUTAGE for t, r in in_window))
        after = [r for t, r in a_rows if t["t_ms"] >= 20000 and r is not None]
        self.assertTrue(after)  # 단절 뒤 다시 온다
        self.assertEqual(result.meta["anchors"]["A"]["outage"], 50)
        self.assertEqual(result.meta["anchors"]["B"]["outage"], 0)
        self.assertEqual(result.meta["outages"], ["A:10000-20000"])

    def test_outputs_deterministic(self):
        def files():
            with tempfile.TemporaryDirectory() as d:
                write_outputs(self.run_sim(self.timing, [Outage("B", 5000, 8000)]), self.layout, d)
                return {p.name: p.read_bytes() for p in Path(d).iterdir()}

        self.assertEqual(files(), files())


class CheckTimingTest(_Base):
    def problems(self, timing, outages=()) -> list[str]:
        try:
            check_timing(timing, self.layout, 200, outages)
        except TimingError as e:
            return e.problems
        return []

    def test_sample_files_valid(self):
        for name in ("default", "ideal"):
            self.assertEqual(self.problems(load_timing(ROOT / "timing" / f"{name}.json")), [])

    def test_missing_and_unknown_anchor(self):
        anchors = dict(self.timing.anchors)
        anchors["D"] = anchors.pop("C")
        problems = self.problems(Timing("t", anchors))
        self.assertIn("앵커 C의 타이밍이 없음", problems)
        self.assertIn("레이아웃에 없는 앵커: D", problems)

    def test_bad_values(self):
        problems = self.problems(self.with_anchors(phase_ms=200, drop_rate=1.0, latency_jitter_ms=-1))
        self.assertTrue(any("phase_ms" in p for p in problems))
        self.assertTrue(any("drop_rate" in p for p in problems))
        self.assertTrue(any("latency" in p for p in problems))

    def test_bad_outage(self):
        problems = self.problems(self.timing, [Outage("Z", 0, 10), Outage("A", 50, 10)])
        self.assertTrue(any("Z" in p and "없는 앵커" in p for p in problems))
        self.assertTrue(any("시작 < 끝" in p for p in problems))

    def test_parse_outage(self):
        self.assertEqual(parse_outage("A:10000-20000"), Outage("A", 10000, 20000))
        with self.assertRaises(TimingError):
            parse_outage("A10000-20000")

    def test_local_clock_formula(self):
        self.assertEqual(local_clock_ms(1_000_000, AnchorTiming(boot_offset_ms=500, drift_ppm=20)), 500 + 1_000_020)


if __name__ == "__main__":
    unittest.main()
