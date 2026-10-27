import csv
import json
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

from uwb_sim.model import load_layout
from uwb_sim.noise import load_los_noise, load_nlos_noise
from uwb_sim.path import load_path
from uwb_sim.plot import render_los_svg, render_run_svg
from uwb_sim.simulate import RANGE_FIELDS, RAW_FAIL, TRUTH_FIELDS, simulate, write_outputs

ROOT = Path(__file__).resolve().parents[1]


class _RoomToExit(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.layout = load_layout(ROOT / "layouts" / "sim-layout-01.json")
        cls.walk = load_path(ROOT / "paths" / "room-to-exit.json", cls.layout)
        cls.los = load_los_noise(ROOT / "noise" / "los-default.json")
        cls.nlos = load_nlos_noise(ROOT / "noise" / "nlos-default.json")
        cls.result = simulate(cls.layout, cls.walk, cls.los, cls.nlos, seed=1)

    def run_sim(self, seed: int):
        return simulate(self.layout, self.walk, self.los, self.nlos, seed=seed)


class SimulateTest(_RoomToExit):
    def test_one_row_per_pose_and_anchor(self):
        n = len(self.result.poses) * len(self.layout.anchors)
        self.assertEqual(len(self.result.ranges), n)
        self.assertEqual(len(self.result.truth), n)
        self.assertEqual(self.result.meta["rows"], n)

    def test_fields(self):
        self.assertEqual(list(self.result.ranges[0]), RANGE_FIELDS)
        self.assertEqual(list(self.result.truth[0]), TRUTH_FIELDS)

    def test_ranges_and_truth_line_up(self):
        for r, t in zip(self.result.ranges, self.result.truth):
            self.assertEqual((r["anchor_id"], r["sequence"], r["measured_monotonic_ms"]), (t["anchor_id"], t["sequence"], t["t_ms"]))

    def test_sequence_counts_per_anchor_including_failures(self):
        for a in self.layout.anchors:
            seqs = [r["sequence"] for r in self.result.ranges if r["anchor_id"] == a.id]
            self.assertEqual(seqs, list(range(len(self.result.poses))))

    def test_fail_rows(self):
        fails = [r for r in self.result.ranges if r["status"] == "fail"]
        self.assertTrue(fails)
        for r in fails:
            self.assertEqual((r["distance_m"], r["raw_distance_cm"]), ("", RAW_FAIL))

    def test_ok_rows_raw_is_centimeters(self):
        for r in self.result.ranges:
            if r["status"] == "ok":
                self.assertEqual(r["raw_distance_cm"], round(float(r["distance_m"]) * 100))

    def test_truth_marks_obstacles(self):
        first = {t["anchor_id"]: t["obstacles"] for t in self.result.truth[:3]}
        self.assertEqual(first, {"A": "drywall", "B": "drywall", "C": "drywall"})  # 침대(P02)에서 시작

    def test_meta(self):
        m = self.result.meta
        self.assertEqual((m["run_id"], m["seed"], m["layout"]), ("sim-room-to-exit-seed1", 1, "sim-layout-01"))
        self.assertEqual(m["timing"], "timing-ideal")
        self.assertEqual(set(m["anchors"]), {"A", "B", "C"})
        self.assertEqual(m["anchors"]["A"]["obstructed_rate"], 1.0)  # 방에선 벽, 복도에선 등 뒤

    def test_seed_changes_measurements_only(self):
        other = self.run_sim(2)
        self.assertEqual(other.truth, self.result.truth)
        self.assertNotEqual(other.ranges, self.result.ranges)


class WriteOutputsTest(_RoomToExit):
    def write(self, result) -> dict[str, bytes]:
        with tempfile.TemporaryDirectory() as d:
            write_outputs(result, self.layout, d)
            return {p.name: p.read_bytes() for p in Path(d).iterdir()}

    def test_files(self):
        files = self.write(self.result)
        self.assertEqual(set(files), {"ranges.csv", "truth.csv", "meta.json", "plot.svg"})
        rows = list(csv.DictReader(files["ranges.csv"].decode("utf-8").splitlines()))
        self.assertEqual(len(rows), self.result.meta["rows"])
        self.assertEqual(json.loads(files["meta.json"]), self.result.meta)

    def test_same_seed_same_bytes(self):
        self.assertEqual(self.write(self.run_sim(1)), self.write(self.result))


class PlotTest(_RoomToExit):
    def test_run_svg_is_valid_xml(self):
        root = ET.fromstring(render_run_svg(self.layout, self.result))
        self.assertTrue(root.tag.endswith("svg"))

    def test_los_svg_matches_analysis(self):
        root = ET.fromstring(render_los_svg(self.layout))
        ns = "{http://www.w3.org/2000/svg}"
        dashed = [e for e in root.iter(f"{ns}line") if e.get("stroke-dasharray") and e.get("stroke-width") == "1.6"]
        hits = [e for e in root.iter(f"{ns}circle") if e.get("r") == "3.5"]
        self.assertEqual(len(dashed), 11 + 1)  # 가린 쌍 11개 + 범례 1개
        self.assertEqual(len(hits), 11)


if __name__ == "__main__":
    unittest.main()
