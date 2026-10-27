"""환자 이동 경로(simwalk): 경유점·속도·대기 시간 → 측정 주기마다의 정답 위치.

경유점 사이는 일정 속도의 직선으로 걷고, 무작위 요소는 없다(오차는 noise 모듈이 입힌다).
방향(heading_deg)은 동쪽 0°, 북쪽 90°이며, 대기 중에는 직전 이동 방향을 유지한다.
첫 대기 동안의 방향은 첫 이동 구간의 방향이다.
"""

from __future__ import annotations

import json
import math
from collections.abc import Iterator
from dataclasses import dataclass
from pathlib import Path

from .geometry import walls_between
from .model import Anchor, Layout, zone_at

# 태그를 몸 앞쪽에 찬다고 보고, 진행 방향에서 이 각도보다 더 벗어난 앵커는 몸에 가린다(가정값)
DEFAULT_FRONT_HALF_ANGLE_DEG = 90.0


class PathError(ValueError):
    def __init__(self, problems: list[str]):
        super().__init__("\n".join(problems))
        self.problems = problems


@dataclass(frozen=True)
class Waypoint:
    x: float
    y: float
    dwell_s: float  # 도착한 뒤 머무는 시간
    speed_mps: float  # 이 경유점까지 걸어오는 속도
    point_id: str | None = None


@dataclass(frozen=True)
class WalkPath:
    path_id: str
    layout_version: str
    target_id: str
    waypoints: tuple[Waypoint, ...]

    def duration_ms(self) -> float:
        return _phases(self.waypoints)[-1][1]


@dataclass(frozen=True)
class Pose:
    t_ms: int
    x: float
    y: float
    heading_deg: float
    zone_id: str | None
    moving: bool


def load_path(path: str | Path, layout: Layout) -> WalkPath:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    walk = parse_path(data, layout)
    validate(walk, layout)
    return walk


def parse_path(data: dict, layout: Layout) -> WalkPath:
    problems: list[str] = []
    points = {p.id: p for p in layout.points}
    default_speed = data["speed_mps"]
    waypoints = []
    for i, w in enumerate(data["waypoints"]):
        if ("point" in w) == ("x" in w or "y" in w):
            problems.append(f"경유점 {i}: point와 x·y 중 하나만 적어야 함")
            continue
        if "point" in w:
            if w["point"] not in points:
                problems.append(f"경유점 {i}: 없는 측정 지점 {w['point']}")
                continue
            p = points[w["point"]]
            x, y, point_id = p.x, p.y, p.id
        else:
            x, y, point_id = w["x"], w["y"], None
        waypoints.append(Waypoint(x, y, w.get("dwell_s", 0.0), w.get("speed_mps", default_speed), point_id))
    if problems:
        raise PathError(problems)
    return WalkPath(data["path_id"], data["layout"], data["target_id"], tuple(waypoints))


def validate(walk: WalkPath, layout: Layout) -> None:
    problems: list[str] = []
    if walk.layout_version != layout.config_version:
        problems.append(f"경로의 layout {walk.layout_version}이 레이아웃 {layout.config_version}과 다름")
    if walk.target_id not in {t.target_id for t in layout.targets}:
        problems.append(f"없는 target_id: {walk.target_id}")
    if len(walk.waypoints) < 2:
        problems.append("경유점은 2개 이상 필요")
    for i, w in enumerate(walk.waypoints):
        name = w.point_id or f"({w.x}, {w.y})"
        if zone_at(layout.space, w.x, w.y) is None:
            problems.append(f"경유점 {i} {name}: 어느 구역에도 없음")
        if w.dwell_s < 0:
            problems.append(f"경유점 {i} {name}: dwell_s는 0 이상: {w.dwell_s}")
        if i > 0 and w.speed_mps <= 0:
            problems.append(f"경유점 {i} {name}: speed_mps는 0보다 커야 함: {w.speed_mps}")
    for i, (a, b) in enumerate(zip(walk.waypoints, walk.waypoints[1:])):
        walls = walls_between(layout.space, (a.x, a.y), (b.x, b.y))
        if walls:
            ids = ", ".join(w.id for w in walls)
            problems.append(f"구간 {i}→{i + 1}이 벽을 지남: {ids}")
    if problems:
        raise PathError(problems)


def poses(layout: Layout, walk: WalkPath) -> Iterator[Pose]:
    """대상의 측정 주기(interval_ms)마다 정답 위치. t = 0부터 경로 끝 시각까지 포함."""
    interval = layout.target(walk.target_id).interval_ms
    phases = _phases(walk.waypoints)
    for t in range(0, math.floor(walk.duration_ms()) + 1, interval):
        yield _pose_at(layout, phases, t)


def pose_at(layout: Layout, walk: WalkPath, t_ms: int) -> Pose:
    """임의 시각(ms)의 정답 위치. 앵커마다 측정 순간이 다를 때 쓴다. 경로 끝 뒤는 마지막 위치."""
    return _pose_at(layout, _phases(walk.waypoints), t_ms)


def _pose_at(layout: Layout, phases: list[tuple], t: int) -> Pose:
    i = next((k for k, p in enumerate(phases[:-1]) if t < p[1]), len(phases) - 1)
    start, end, p0, p1, heading, moving = phases[i]
    f = (t - start) / (end - start) if moving else 0.0
    x, y = p0[0] + f * (p1[0] - p0[0]), p0[1] + f * (p1[1] - p0[1])
    return Pose(t, x, y, heading, zone_at(layout.space, x, y), moving)


def obstacles_at(
    layout: Layout, pose: Pose, anchor: Anchor, front_half_angle_deg: float = DEFAULT_FRONT_HALF_ANGLE_DEG
) -> list[str]:
    """그 순간 앵커와 대상 사이의 장애물 종류. noise.measure()의 obstacles로 그대로 넣는다."""
    kinds = [w.kind for w in walls_between(layout.space, (anchor.x, anchor.y), (pose.x, pose.y))]
    if _behind(pose, anchor, front_half_angle_deg):
        kinds.append("body")
    return kinds


def _behind(pose: Pose, anchor: Anchor, front_half_angle_deg: float) -> bool:
    dx, dy = anchor.x - pose.x, anchor.y - pose.y
    if dx == 0 and dy == 0:
        return False
    diff = abs((math.degrees(math.atan2(dy, dx)) - pose.heading_deg + 180) % 360 - 180)
    return diff > front_half_angle_deg


def _heading(a: Waypoint, b: Waypoint) -> float:
    return math.degrees(math.atan2(b.y - a.y, b.x - a.x))


def _phases(waypoints: tuple[Waypoint, ...]) -> list[tuple]:
    """(시작 ms, 끝 ms, 시작점, 끝점, 방향, 이동 중) 목록. 길이 0인 구간은 뺀다."""
    moves = [(a, b) for a, b in zip(waypoints, waypoints[1:]) if (a.x, a.y) != (b.x, b.y)]
    heading = _heading(*moves[0]) if moves else 0.0
    phases, t = [], 0.0
    for i, w in enumerate(waypoints):
        if i > 0:
            prev = waypoints[i - 1]
            dist = math.dist((prev.x, prev.y), (w.x, w.y))
            if dist > 0:
                heading = _heading(prev, w)
                dur = dist / w.speed_mps * 1000
                phases.append((t, t + dur, (prev.x, prev.y), (w.x, w.y), heading, True))
                t += dur
        dur = w.dwell_s * 1000
        phases.append((t, t + dur, (w.x, w.y), (w.x, w.y), heading, False))
        t += dur
    return phases
