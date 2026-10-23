import copy
import json
import math
import unittest
from pathlib import Path

from uwb_sim.model import LayoutError, load_layout, parse_layout, true_distance, validate, zone_at

LAYOUT_PATH = Path(__file__).resolve().parents[1] / "layouts" / "sim-layout-01.json"


def problems_of(data: dict) -> list[str]:
    try:
        validate(parse_layout(data))
    except LayoutError as e:
        return e.problems
    return []


class SampleLayoutTest(unittest.TestCase):
    def test_sample_layout_is_valid(self):
        layout = load_layout(LAYOUT_PATH)
        self.assertEqual(layout.config_version, "sim-layout-01")
        self.assertEqual([a.id for a in layout.anchors], ["A", "B", "C"])
        self.assertEqual(len(layout.points), 10)


class TrueDistanceTest(unittest.TestCase):
    def setUp(self):
        self.layout = load_layout(LAYOUT_PATH)

    def test_includes_height_difference(self):
        a = self.layout.anchor("A")
        # 수평 3 m, 높이 차 0.5 m
        self.assertAlmostEqual(true_distance(a, a.x + 3.0, a.y, a.z - 0.5), math.sqrt(9 + 0.25))

    def test_directly_below_anchor_is_height_difference(self):
        a = self.layout.anchor("C")
        self.assertAlmostEqual(true_distance(a, a.x, a.y, 1.0), 0.5)


class ZoneAtTest(unittest.TestCase):
    def setUp(self):
        self.space = load_layout(LAYOUT_PATH).space

    def test_zones(self):
        self.assertEqual(zone_at(self.space, 2.0, 5.0), "room-101")
        self.assertEqual(zone_at(self.space, 6.0, 1.0), "corridor")
        self.assertEqual(zone_at(self.space, 11.5, 1.0), "exit-door")
        self.assertIsNone(zone_at(self.space, 8.0, 6.0))


class ValidateTest(unittest.TestCase):
    def setUp(self):
        self.data = json.loads(LAYOUT_PATH.read_text(encoding="utf-8"))

    def test_collinear_anchors_rejected(self):
        data = copy.deepcopy(self.data)
        for a, x in zip(data["anchors"], (1.0, 5.0, 9.0)):
            a["x"], a["y"] = x, 1.2
        self.assertTrue(any("일직선" in p for p in problems_of(data)))

    def test_fewer_than_three_anchors_rejected(self):
        data = copy.deepcopy(self.data)
        data["anchors"] = data["anchors"][:2]
        self.assertTrue(any("3개 이상" in p for p in problems_of(data)))

    def test_duplicate_ids_rejected(self):
        data = copy.deepcopy(self.data)
        data["points"][1]["id"] = data["points"][0]["id"]
        self.assertIn("point id 중복: P01", problems_of(data))

    def test_duplicate_preamble_rejected(self):
        data = copy.deepcopy(self.data)
        data["anchors"][1]["preamble"] = data["anchors"][0]["preamble"]
        self.assertTrue(any("preamble 9" in p for p in problems_of(data)))

    def test_point_outside_its_zone_rejected(self):
        data = copy.deepcopy(self.data)
        data["points"][0]["zone_id"] = "corridor"
        self.assertTrue(any(p.startswith("point P01:") for p in problems_of(data)))

    def test_anchor_outside_space_rejected(self):
        data = copy.deepcopy(self.data)
        data["anchors"][0]["x"] = 20.0
        self.assertTrue(any(p.startswith("anchor A: 공간 밖") for p in problems_of(data)))

    def test_unknown_target_kind_rejected(self):
        data = copy.deepcopy(self.data)
        data["targets"][0]["target_kind"] = "visitor"
        self.assertTrue(any("target_kind" in p for p in problems_of(data)))

    def test_patient_tag_needs_uwb_addr(self):
        data = copy.deepcopy(self.data)
        data["targets"][0]["uwb_addr"] = None
        self.assertTrue(any("uwb_addr 필요" in p for p in problems_of(data)))

    def test_unit_must_be_meter(self):
        data = copy.deepcopy(self.data)
        data["space"]["unit"] = "cm"
        self.assertTrue(any("space.unit" in p for p in problems_of(data)))


if __name__ == "__main__":
    unittest.main()
