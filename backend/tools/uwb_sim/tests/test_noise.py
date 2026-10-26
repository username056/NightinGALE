import copy
import json
import random
import statistics
import unittest
from pathlib import Path

from uwb_sim.model import load_layout, true_distance
from uwb_sim.noise import LosNoise, LosParams, NoiseConfigError, load_los_noise, measure_los, validate

ROOT = Path(__file__).resolve().parents[1]
NOISE_PATH = ROOT / "noise" / "los-default.json"
LAYOUT_PATH = ROOT / "layouts" / "sim-layout-01.json"
N = 20000


def problems_of(data: dict) -> list[str]:
    noise = LosNoise(
        config_version=data["config_version"],
        unit=data["unit"],
        boards={b: LosParams(**p) for b, p in data["boards"].items()},
    )
    try:
        validate(noise)
    except NoiseConfigError as e:
        return e.problems
    return []


def samples(true_d: float, params: LosParams, seed: int = 1) -> list[float | None]:
    rng = random.Random(seed)
    return [measure_los(true_d, params, rng) for _ in range(N)]


class SampleConfigTest(unittest.TestCase):
    def test_sample_config_is_valid(self):
        noise = load_los_noise(NOISE_PATH)
        self.assertEqual(noise.config_version, "los-noise-01")
        self.assertEqual(set(noise.boards), {"c33_shield", "stella"})

    def test_every_layout_anchor_has_params(self):
        noise = load_los_noise(NOISE_PATH)
        for a in load_layout(LAYOUT_PATH).anchors:
            self.assertIn(a.board, noise.boards)


class MeasureLosTest(unittest.TestCase):
    def test_mean_is_true_distance_plus_bias(self):
        values = samples(5.0, LosParams(bias_m=0.10, sigma_m=0.05, fail_rate=0.0))
        self.assertAlmostEqual(statistics.fmean(values), 5.10, delta=0.003)

    def test_stdev_is_sigma(self):
        values = samples(5.0, LosParams(bias_m=0.0, sigma_m=0.05, fail_rate=0.0))
        self.assertAlmostEqual(statistics.stdev(values), 0.05, delta=0.003)

    def test_fail_fraction_is_fail_rate(self):
        values = samples(5.0, LosParams(bias_m=0.0, sigma_m=0.05, fail_rate=0.1))
        self.assertAlmostEqual(values.count(None) / N, 0.1, delta=0.01)

    def test_no_failure_when_fail_rate_zero(self):
        values = samples(5.0, LosParams(bias_m=0.0, sigma_m=0.05, fail_rate=0.0))
        self.assertNotIn(None, values)

    def test_same_seed_same_result(self):
        params = LosParams(bias_m=0.0, sigma_m=0.05, fail_rate=0.1)
        self.assertEqual(samples(3.0, params, seed=7), samples(3.0, params, seed=7))
        self.assertNotEqual(samples(3.0, params, seed=7), samples(3.0, params, seed=8))

    def test_values_are_whole_centimeters(self):
        values = samples(3.0, LosParams(bias_m=0.0, sigma_m=0.05, fail_rate=0.0))
        for v in values[:1000]:
            self.assertAlmostEqual(v * 100, round(v * 100), places=6)

    def test_never_negative(self):
        values = samples(0.0, LosParams(bias_m=0.0, sigma_m=0.05, fail_rate=0.0))
        self.assertGreaterEqual(min(values), 0.0)
        self.assertIn(0.0, values)

    def test_zero_sigma_gives_exact_value(self):
        rng = random.Random(1)
        params = LosParams(bias_m=0.02, sigma_m=0.0, fail_rate=0.0)
        self.assertEqual(measure_los(3.123, params, rng), 3.14)

    def test_works_with_true_distance(self):
        layout = load_layout(LAYOUT_PATH)
        noise = load_los_noise(NOISE_PATH)
        a, p = layout.anchor("A"), layout.points[0]
        d = true_distance(a, p.x, p.y, layout.target("patient-tag-01").z)
        rng = random.Random(1)
        measured = [measure_los(d, noise.boards[a.board], rng) for _ in range(1000)]
        ok = [m for m in measured if m is not None]
        self.assertAlmostEqual(statistics.fmean(ok), d, delta=0.01)


class ValidateTest(unittest.TestCase):
    def setUp(self):
        self.data = json.loads(NOISE_PATH.read_text(encoding="utf-8"))

    def test_missing_board_rejected(self):
        data = copy.deepcopy(self.data)
        del data["boards"]["stella"]
        self.assertIn("board stella의 파라미터가 없음", problems_of(data))

    def test_unknown_board_rejected(self):
        data = copy.deepcopy(self.data)
        data["boards"]["esp32"] = {"bias_m": 0.0, "sigma_m": 0.05, "fail_rate": 0.01}
        self.assertIn("알 수 없는 board: esp32", problems_of(data))

    def test_negative_sigma_rejected(self):
        data = copy.deepcopy(self.data)
        data["boards"]["stella"]["sigma_m"] = -0.01
        self.assertTrue(any("sigma_m" in p for p in problems_of(data)))

    def test_fail_rate_one_rejected(self):
        data = copy.deepcopy(self.data)
        data["boards"]["stella"]["fail_rate"] = 1.0
        self.assertTrue(any("fail_rate" in p for p in problems_of(data)))

    def test_unit_must_be_meter(self):
        data = copy.deepcopy(self.data)
        data["unit"] = "cm"
        self.assertTrue(any("unit" in p for p in problems_of(data)))


if __name__ == "__main__":
    unittest.main()
