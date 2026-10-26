import copy
import json
import random
import statistics
import unittest
from pathlib import Path

from uwb_sim.geometry import walls_between
from uwb_sim.model import Space, Wall, load_layout
from uwb_sim.noise import (
    LosParams,
    NlosNoise,
    NlosParams,
    NoiseConfigError,
    check_wall_kinds,
    load_los_noise,
    load_nlos_noise,
    measure,
    measure_los,
    validate_nlos,
)

ROOT = Path(__file__).resolve().parents[1]
LAYOUT_PATH = ROOT / "layouts" / "sim-layout-01.json"
LOS_PATH = ROOT / "noise" / "los-default.json"
NLOS_PATH = ROOT / "noise" / "nlos-default.json"
N = 20000

EXACT = LosParams(bias_m=0.0, sigma_m=0.0, fail_rate=0.0)  # LOS 오차를 끈 상태


def nlos_of(**obstacles: tuple[float, float]) -> NlosNoise:
    return NlosNoise("test", "m", {k: NlosParams(*v) for k, v in obstacles.items()})


def nlos_problems(data: dict) -> list[str]:
    noise = NlosNoise(data["config_version"], data["unit"], {k: NlosParams(**p) for k, p in data["obstacles"].items()})
    try:
        validate_nlos(noise)
    except NoiseConfigError as e:
        return e.problems
    return []


class WallsBetweenLayoutTest(unittest.TestCase):
    """docs/sim-layout-01-los.md 표를 재현한다."""

    EXPECTED = {
        ("P01", "A"): ["room101-front-left"],
        ("P01", "B"): ["room101-side"],
        ("P01", "C"): ["room101-front-left"],
        ("P02", "A"): ["room101-front-left"],
        ("P02", "B"): ["room101-side"],
        ("P02", "C"): ["room101-side"],
        ("P03", "A"): ["room101-front-left"],
        ("P03", "B"): ["room101-side"],
        ("P03", "C"): ["room101-side"],
        ("P04", "A"): ["room101-front-left"],
        ("P04", "B"): ["room101-side"],
        ("P04", "C"): [],
    }

    def setUp(self):
        self.layout = load_layout(LAYOUT_PATH)

    def walls(self, point_id: str, anchor_id: str) -> list[str]:
        p = next(p for p in self.layout.points if p.id == point_id)
        a = self.layout.anchor(anchor_id)
        return [w.id for w in walls_between(self.layout.space, (a.x, a.y), (p.x, p.y))]

    def test_room_points(self):
        for (point_id, anchor_id), expected in self.EXPECTED.items():
            with self.subTest(point=point_id, anchor=anchor_id):
                self.assertEqual(self.walls(point_id, anchor_id), expected)

    def test_corridor_points_are_los(self):
        for p in self.layout.points:
            if p.zone_id == "room-101":
                continue
            for a in self.layout.anchors:
                with self.subTest(point=p.id, anchor=a.id):
                    self.assertEqual(self.walls(p.id, a.id), [])


class WallsBetweenEdgeTest(unittest.TestCase):
    def setUp(self):
        self.space = Space("m", (0, 0, 10, 10), (), (Wall("w", (0.0, 0.0), (2.0, 0.0), "drywall"),))

    def test_crossing(self):
        self.assertEqual(len(walls_between(self.space, (1.0, 1.0), (1.0, -1.0))), 1)

    def test_touching_wall_is_not_crossing(self):
        self.assertEqual(walls_between(self.space, (1.0, 1.0), (1.0, 0.0)), [])

    def test_through_wall_end_is_not_crossing(self):
        self.assertEqual(walls_between(self.space, (1.0, 1.0), (3.0, -1.0)), [])

    def test_parallel_overlap_is_not_crossing(self):
        self.assertEqual(walls_between(self.space, (-1.0, 0.0), (3.0, 0.0)), [])

    def test_beyond_wall_end(self):
        self.assertEqual(walls_between(self.space, (3.0, 1.0), (3.0, -1.0)), [])


class MeasureTest(unittest.TestCase):
    def excess(self, obstacles, nlos, true_d=5.0, seed=1):
        rng = random.Random(seed)
        values = [measure(true_d, EXACT, obstacles, nlos, rng) for _ in range(N)]
        return [v - true_d for v in values if v is not None]

    def test_no_obstacle_equals_measure_los(self):
        los = LosParams(bias_m=0.02, sigma_m=0.05, fail_rate=0.1)
        nlos = load_nlos_noise(NLOS_PATH)
        r1, r2 = random.Random(3), random.Random(3)
        a = [measure(4.0, los, [], nlos, r1) for _ in range(1000)]
        b = [measure_los(4.0, los, r2) for _ in range(1000)]
        self.assertEqual(a, b)

    def test_mean_excess(self):
        excess = self.excess(["drywall"], nlos_of(drywall=(0.3, 0.0)))
        self.assertAlmostEqual(statistics.fmean(excess), 0.3, delta=0.01)

    def test_excess_never_negative(self):
        excess = self.excess(["drywall"], nlos_of(drywall=(0.3, 0.0)))
        self.assertGreaterEqual(min(excess), -1e-9)

    def test_two_obstacles_add(self):
        excess = self.excess(["drywall", "body"], nlos_of(drywall=(0.3, 0.0), body=(0.5, 0.0)))
        self.assertAlmostEqual(statistics.fmean(excess), 0.8, delta=0.015)

    def test_zero_mean_means_no_excess(self):
        excess = self.excess(["drywall"], nlos_of(drywall=(0.0, 0.0)))
        self.assertEqual(set(excess), {0.0})

    def test_fail_rates_combine(self):
        los = LosParams(bias_m=0.0, sigma_m=0.05, fail_rate=0.01)
        rng = random.Random(1)
        nlos = nlos_of(drywall=(0.3, 0.05))
        values = [measure(5.0, los, ["drywall"], nlos, rng) for _ in range(N)]
        self.assertAlmostEqual(values.count(None) / N, 1 - 0.95 * 0.99, delta=0.005)

    def test_same_seed_same_result(self):
        los = load_los_noise(LOS_PATH).boards["stella"]
        nlos = load_nlos_noise(NLOS_PATH)
        r1, r2 = random.Random(5), random.Random(5)
        a = [measure(3.0, los, ["drywall"], nlos, r1) for _ in range(1000)]
        b = [measure(3.0, los, ["drywall"], nlos, r2) for _ in range(1000)]
        self.assertEqual(a, b)

    def test_unknown_obstacle_raises(self):
        with self.assertRaises(KeyError):
            measure(3.0, EXACT, ["glass"], nlos_of(drywall=(0.3, 0.0)), random.Random(1))


class NlosConfigTest(unittest.TestCase):
    def setUp(self):
        self.data = json.loads(NLOS_PATH.read_text(encoding="utf-8"))

    def test_sample_config_is_valid(self):
        nlos = load_nlos_noise(NLOS_PATH)
        self.assertEqual(nlos.config_version, "nlos-noise-01")
        self.assertEqual(set(nlos.obstacles), {"drywall", "body"})

    def test_layout_wall_kinds_covered(self):
        check_wall_kinds(load_layout(LAYOUT_PATH), load_nlos_noise(NLOS_PATH))

    def test_missing_wall_kind_rejected(self):
        with self.assertRaises(NoiseConfigError) as cm:
            check_wall_kinds(load_layout(LAYOUT_PATH), nlos_of(body=(0.5, 0.1)))
        self.assertEqual(cm.exception.problems, ["벽 종류 drywall의 NLOS 파라미터가 없음"])

    def test_negative_excess_rejected(self):
        data = copy.deepcopy(self.data)
        data["obstacles"]["drywall"]["excess_mean_m"] = -0.1
        self.assertTrue(any("excess_mean_m" in p for p in nlos_problems(data)))

    def test_fail_rate_one_rejected(self):
        data = copy.deepcopy(self.data)
        data["obstacles"]["body"]["fail_rate"] = 1.0
        self.assertTrue(any("fail_rate" in p for p in nlos_problems(data)))

    def test_unit_must_be_meter(self):
        data = copy.deepcopy(self.data)
        data["unit"] = "cm"
        self.assertTrue(any("unit" in p for p in nlos_problems(data)))


if __name__ == "__main__":
    unittest.main()
