import unittest
from pathlib import Path

from uwb_sim.model import load_layout
from uwb_sim.path import PathError, Pose, load_path, obstacles_at, parse_path, pose_at, poses, validate

ROOT = Path(__file__).resolve().parents[1]
LAYOUT_PATH = ROOT / "layouts" / "sim-layout-01.json"


def path_data(*waypoints, speed=0.6, **overrides) -> dict:
    data = {
        "path_id": "test",
        "layout": "sim-layout-01",
        "target_id": "patient-tag-01",
        "speed_mps": speed,
        "waypoints": list(waypoints),
    }
    data.update(overrides)
    return data


class PathTestCase(unittest.TestCase):
    def setUp(self):
        self.layout = load_layout(LAYOUT_PATH)

    def walk(self, data: dict):
        w = parse_path(data, self.layout)
        validate(w, self.layout)
        return w

    def problems(self, data: dict) -> list[str]:
        try:
            self.walk(data)
        except PathError as e:
            return e.problems
        return []


class PosesTest(PathTestCase):
    def setUp(self):
        super().setUp()
        # 복도에서 1초 대기 → 동쪽으로 3 m(0.6 m/s, 5초) → 끝
        self.w = self.walk(path_data({"x": 1.0, "y": 1.2, "dwell_s": 1}, {"x": 4.0, "y": 1.2}))
        self.ps = {p.t_ms: p for p in poses(self.layout, self.w)}

    def test_duration_and_sample_count(self):
        self.assertAlmostEqual(self.w.duration_ms(), 6000)
        self.assertEqual(sorted(self.ps), list(range(0, 6001, 200)))

    def test_dwell_holds_position(self):
        for t in (0, 400, 800):
            self.assertEqual((self.ps[t].x, self.ps[t].y), (1.0, 1.2))
            self.assertFalse(self.ps[t].moving)

    def test_constant_speed_interpolation(self):
        p = self.ps[3400]  # 대기 1초 뒤 2.4초 이동 = 1.44 m
        self.assertAlmostEqual(p.x, 1.0 + 0.6 * 2.4)
        self.assertTrue(p.moving)

    def test_pose_at_between_samples(self):
        p = pose_at(self.layout, self.w, 3467)  # 대기 1초 뒤 2.467초 이동
        self.assertAlmostEqual(p.x, 1.0 + 0.6 * 2.467)
        self.assertEqual(pose_at(self.layout, self.w, 3400), self.ps[3400])

    def test_ends_at_last_waypoint(self):
        p = self.ps[6000]
        self.assertAlmostEqual(p.x, 4.0)
        self.assertFalse(p.moving)

    def test_heading_east_is_zero(self):
        self.assertAlmostEqual(self.ps[2000].heading_deg, 0.0)

    def test_first_dwell_uses_first_move_heading(self):
        self.assertAlmostEqual(self.ps[0].heading_deg, 0.0)

    def test_zone_is_filled(self):
        self.assertEqual(self.ps[2000].zone_id, "corridor")


class HeadingTest(PathTestCase):
    def test_north_and_kept_while_dwelling(self):
        w = self.walk(path_data({"x": 1.0, "y": 3.0}, {"x": 1.0, "y": 5.0, "dwell_s": 2}))
        ps = list(poses(self.layout, w))
        for p in ps:
            self.assertAlmostEqual(p.heading_deg, 90.0)
        self.assertFalse(ps[-1].moving)

    def test_per_segment_speed(self):
        w = self.walk(path_data({"x": 1.0, "y": 1.2}, {"x": 3.0, "y": 1.2, "speed_mps": 1.0}))
        self.assertAlmostEqual(w.duration_ms(), 2000)

    def test_zero_length_segment_is_skipped(self):
        w = self.walk(path_data({"x": 1.0, "y": 1.2}, {"x": 1.0, "y": 1.2, "dwell_s": 1}, {"x": 2.2, "y": 1.2}))
        self.assertAlmostEqual(w.duration_ms(), 3000)

    def test_deterministic(self):
        w = load_path(ROOT / "paths" / "room-to-exit.json", self.layout)
        self.assertEqual(list(poses(self.layout, w)), list(poses(self.layout, w)))


class ValidateTest(PathTestCase):
    def test_sample_paths_are_valid(self):
        for name in ("room-to-exit", "point-tour"):
            with self.subTest(path=name):
                w = load_path(ROOT / "paths" / f"{name}.json", self.layout)
                self.assertGreater(w.duration_ms(), 0)

    def test_segment_through_wall_rejected(self):
        problems = self.problems(path_data({"point": "P01"}, {"point": "P05"}))
        self.assertIn("구간 0→1이 벽을 지남: room101-front-left", problems)

    def test_unknown_point_rejected(self):
        with self.assertRaises(PathError) as cm:
            parse_path(path_data({"point": "P01"}, {"point": "P99"}), self.layout)
        self.assertIn("경유점 1: 없는 측정 지점 P99", cm.exception.problems)

    def test_point_and_xy_together_rejected(self):
        with self.assertRaises(PathError):
            parse_path(path_data({"point": "P05", "x": 1.0, "y": 1.0}, {"point": "P06"}), self.layout)

    def test_outside_zones_rejected(self):
        problems = self.problems(path_data({"point": "P05"}, {"x": 8.0, "y": 6.0}))
        self.assertTrue(any("어느 구역에도 없음" in p for p in problems))

    def test_bad_speed_and_dwell_rejected(self):
        problems = self.problems(path_data({"point": "P05", "dwell_s": -1}, {"point": "P06"}, speed=0))
        self.assertTrue(any("dwell_s" in p for p in problems))
        self.assertTrue(any("speed_mps" in p for p in problems))

    def test_one_waypoint_rejected(self):
        self.assertIn("경유점은 2개 이상 필요", self.problems(path_data({"point": "P05"})))

    def test_layout_and_target_must_match(self):
        problems = self.problems(path_data({"point": "P05"}, {"point": "P06"}, layout="other", target_id="nobody"))
        self.assertTrue(any("layout" in p for p in problems))
        self.assertIn("없는 target_id: nobody", problems)


class ObstaclesAtTest(PathTestCase):
    def pose(self, point_id: str, heading: float) -> Pose:
        p = next(p for p in self.layout.points if p.id == point_id)
        return Pose(0, p.x, p.y, heading, p.zone_id, False)

    def obstacles(self, pose: Pose) -> dict[str, list[str]]:
        return {a.id: obstacles_at(self.layout, pose, a) for a in self.layout.anchors}

    def test_corridor_walking_east(self):
        # P08(8.5, 0.8)에서 동쪽: B는 앞, A·C는 등 뒤
        self.assertEqual(self.obstacles(self.pose("P08", 0.0)), {"A": ["body"], "B": [], "C": ["body"]})

    def test_corridor_walking_west(self):
        self.assertEqual(self.obstacles(self.pose("P08", 180.0)), {"A": [], "B": ["body"], "C": []})

    def test_room_walls_and_body_combine(self):
        # P02(2, 5)에서 서쪽을 보면 오른쪽 아래의 A·B·C 모두 등 뒤, 게다가 벽
        expected = {"A": ["drywall", "body"], "B": ["drywall", "body"], "C": ["drywall", "body"]}
        self.assertEqual(self.obstacles(self.pose("P02", 180.0)), expected)

    def test_front_half_angle(self):
        pose = self.pose("P07", 0.0)  # C는 정확히 오른쪽 90°
        self.assertEqual(obstacles_at(self.layout, pose, self.layout.anchor("C")), [])
        self.assertEqual(obstacles_at(self.layout, pose, self.layout.anchor("C"), front_half_angle_deg=60), ["body"])


if __name__ == "__main__":
    unittest.main()
