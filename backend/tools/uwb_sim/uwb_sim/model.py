"""UWB 시뮬레이션 공간·앵커·대상·측정 지점 모델.

단위는 m (개발 계획서 6.1). 좌표는 병동 도면 공통 좌표(7.1)를 따른다.
"""

from __future__ import annotations

import json
import math
from dataclasses import dataclass
from itertools import combinations
from pathlib import Path

BOARDS = ("c33_shield", "stella")
TARGET_KINDS = ("patient_tag", "nurse_phone")
PREAMBLES = (9, 10, 11, 12)
# 앵커 삼각형이 이보다 작으면 일직선에 가깝다고 본다(가정값)
MIN_ANCHOR_TRIANGLE_M2 = 1.0

Point2 = tuple[float, float]


class LayoutError(ValueError):
    def __init__(self, problems: list[str]):
        super().__init__("\n".join(problems))
        self.problems = problems


@dataclass(frozen=True)
class Zone:
    id: str
    polygon: tuple[Point2, ...]


@dataclass(frozen=True)
class Wall:
    id: str
    a: Point2
    b: Point2
    kind: str


@dataclass(frozen=True)
class Space:
    unit: str
    bounds: tuple[float, float, float, float]  # x_min, y_min, x_max, y_max
    zones: tuple[Zone, ...]
    walls: tuple[Wall, ...]


@dataclass(frozen=True)
class Anchor:
    id: str
    board: str
    x: float
    y: float
    z: float
    uwb_addr: str
    session_id: str
    preamble: int


@dataclass(frozen=True)
class Target:
    target_id: str
    target_kind: str
    uwb_addr: str | None  # 폰은 세션마다 바뀌므로 null
    z: float
    interval_ms: int


@dataclass(frozen=True)
class MeasurePoint:
    id: str
    x: float
    y: float
    zone_id: str


@dataclass(frozen=True)
class Layout:
    config_version: str
    space: Space
    anchors: tuple[Anchor, ...]
    targets: tuple[Target, ...]
    points: tuple[MeasurePoint, ...]

    def anchor(self, anchor_id: str) -> Anchor:
        return next(a for a in self.anchors if a.id == anchor_id)

    def target(self, target_id: str) -> Target:
        return next(t for t in self.targets if t.target_id == target_id)


def true_distance(anchor: Anchor, x: float, y: float, z: float) -> float:
    """앵커와 대상 사이 3차원 직선거리. UWB가 실제로 재는 값(7.1)."""
    return math.dist((anchor.x, anchor.y, anchor.z), (x, y, z))


def zone_at(space: Space, x: float, y: float) -> str | None:
    for zone in space.zones:
        if _inside_polygon(zone.polygon, x, y):
            return zone.id
    return None


def load_layout(path: str | Path) -> Layout:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    layout = parse_layout(data)
    validate(layout)
    return layout


def parse_layout(data: dict) -> Layout:
    s = data["space"]
    space = Space(
        unit=s["unit"],
        bounds=tuple(s["bounds"]),
        zones=tuple(Zone(z["id"], tuple(tuple(p) for p in z["polygon"])) for z in s["zones"]),
        walls=tuple(Wall(w["id"], tuple(w["a"]), tuple(w["b"]), w["kind"]) for w in s["walls"]),
    )
    return Layout(
        config_version=data["config_version"],
        space=space,
        anchors=tuple(Anchor(**a) for a in data["anchors"]),
        targets=tuple(Target(**t) for t in data["targets"]),
        points=tuple(MeasurePoint(**p) for p in data["points"]),
    )


def validate(layout: Layout) -> None:
    problems: list[str] = []
    space = layout.space

    if space.unit != "m":
        problems.append(f"space.unit은 m이어야 함: {space.unit}")
    x_min, y_min, x_max, y_max = space.bounds
    if not (x_min < x_max and y_min < y_max):
        problems.append(f"space.bounds 범위가 잘못됨: {space.bounds}")

    def in_bounds(x: float, y: float) -> bool:
        return x_min <= x <= x_max and y_min <= y <= y_max

    for kind, ids in (
        ("zone", [z.id for z in space.zones]),
        ("wall", [w.id for w in space.walls]),
        ("anchor", [a.id for a in layout.anchors]),
        ("target", [t.target_id for t in layout.targets]),
        ("point", [p.id for p in layout.points]),
    ):
        for dup in sorted({i for i in ids if ids.count(i) > 1}):
            problems.append(f"{kind} id 중복: {dup}")

    for zone in space.zones:
        if len(zone.polygon) < 3:
            problems.append(f"zone {zone.id}: 꼭짓점이 3개 미만")

    for a in layout.anchors:
        if a.board not in BOARDS:
            problems.append(f"anchor {a.id}: board는 {BOARDS} 중 하나: {a.board}")
        if a.preamble not in PREAMBLES:
            problems.append(f"anchor {a.id}: preamble은 {PREAMBLES} 중 하나: {a.preamble}")
        if not _is_hex(a.uwb_addr, 4):
            problems.append(f"anchor {a.id}: uwb_addr는 16진수 4자리: {a.uwb_addr}")
        if not in_bounds(a.x, a.y):
            problems.append(f"anchor {a.id}: 공간 밖 ({a.x}, {a.y})")
        if a.z <= 0:
            problems.append(f"anchor {a.id}: z는 0보다 커야 함")
    preambles = [a.preamble for a in layout.anchors]
    for dup in sorted({p for p in preambles if preambles.count(p) > 1}):
        problems.append(f"preamble {dup}을 앵커 여러 개가 사용함(세션 간섭)")

    if len(layout.anchors) < 3:
        problems.append(f"앵커는 3개 이상 필요: {len(layout.anchors)}개")
    elif _max_triangle_area(layout.anchors) < MIN_ANCHOR_TRIANGLE_M2:
        problems.append(f"앵커가 거의 일직선(삼각형 넓이 < {MIN_ANCHOR_TRIANGLE_M2} m²)")

    for t in layout.targets:
        if t.target_kind not in TARGET_KINDS:
            problems.append(f"target {t.target_id}: target_kind는 {TARGET_KINDS} 중 하나: {t.target_kind}")
        if t.uwb_addr is None and t.target_kind == "patient_tag":
            problems.append(f"target {t.target_id}: patient_tag는 uwb_addr 필요")
        if t.uwb_addr is not None and not _is_hex(t.uwb_addr, 4):
            problems.append(f"target {t.target_id}: uwb_addr는 16진수 4자리: {t.uwb_addr}")
        if t.z <= 0:
            problems.append(f"target {t.target_id}: z는 0보다 커야 함")
        if t.interval_ms <= 0:
            problems.append(f"target {t.target_id}: interval_ms는 0보다 커야 함")

    zone_ids = {z.id for z in space.zones}
    for p in layout.points:
        if p.zone_id not in zone_ids:
            problems.append(f"point {p.id}: 없는 zone_id {p.zone_id}")
        elif zone_at(space, p.x, p.y) != p.zone_id:
            problems.append(f"point {p.id}: ({p.x}, {p.y})가 zone {p.zone_id} 안에 없음")
        if not in_bounds(p.x, p.y):
            problems.append(f"point {p.id}: 공간 밖 ({p.x}, {p.y})")

    if problems:
        raise LayoutError(problems)


def _is_hex(value: str, length: int) -> bool:
    return len(value) == length and all(c in "0123456789abcdefABCDEF" for c in value)


def _max_triangle_area(anchors: tuple[Anchor, ...]) -> float:
    return max(
        abs((b.x - a.x) * (c.y - a.y) - (c.x - a.x) * (b.y - a.y)) / 2
        for a, b, c in combinations(anchors, 3)
    )


def _inside_polygon(polygon: tuple[Point2, ...], x: float, y: float) -> bool:
    """경계 위의 점은 안으로 본다."""
    n = len(polygon)
    for i in range(n):
        (x1, y1), (x2, y2) = polygon[i], polygon[(i + 1) % n]
        cross = (x2 - x1) * (y - y1) - (y2 - y1) * (x - x1)
        if abs(cross) < 1e-9 and min(x1, x2) <= x <= max(x1, x2) and min(y1, y2) <= y <= max(y1, y2):
            return True
    inside = False
    for i in range(n):
        (x1, y1), (x2, y2) = polygon[i], polygon[(i + 1) % n]
        if (y1 > y) != (y2 > y) and x < x1 + (y - y1) * (x2 - x1) / (y2 - y1):
            inside = not inside
    return inside
