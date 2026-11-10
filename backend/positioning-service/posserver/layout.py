"""공통 도면(lab-layout.json)에서 위치 계산에 필요한 것만 읽는다.

- 지도 좌표(m, y 위로)의 벽·구역
- 앵커 실측 좌표(앵커 좌표계: A 원점, A→B 가 +x)와 지도 좌표 변환(mapTransform)
- 앵커 별칭(signalAnchors.aliases, 예: 게이트웨이 c33-02 → A)
- 방 경계: 앵커들이 든 구역을 앵커 좌표계로 바꾼 사각형(PositionFilter 의 room)
"""
from __future__ import annotations

import json
import math
from dataclasses import dataclass, field
from pathlib import Path

Point = tuple[float, float]


def cross(p: Point, q: Point, a: Point, b: Point) -> bool:
    """선분 pq 와 ab 가 만나는가(끝점 닿음 포함)"""

    def orient(o, u, v):
        return (u[0] - o[0]) * (v[1] - o[1]) - (u[1] - o[1]) * (v[0] - o[0])

    d1, d2 = orient(a, b, p), orient(a, b, q)
    d3, d4 = orient(p, q, a), orient(p, q, b)
    if ((d1 > 0) != (d2 > 0)) and ((d3 > 0) != (d4 > 0)) and d1 and d2 and d3 and d4:
        return True
    eps = 1e-9

    def on(o, u, v):  # v 가 선분 ou 위
        return (min(o[0], u[0]) - eps <= v[0] <= max(o[0], u[0]) + eps
                and min(o[1], u[1]) - eps <= v[1] <= max(o[1], u[1]) + eps)

    return ((abs(d1) < eps and on(a, b, p)) or (abs(d2) < eps and on(a, b, q))
            or (abs(d3) < eps and on(p, q, a)) or (abs(d4) < eps and on(p, q, b)))


def _seg_dist(pt: Point, a: Point, b: Point) -> float:
    """점과 선분 ab 사이 거리"""
    ex, ey = b[0] - a[0], b[1] - a[1]
    L = ex * ex + ey * ey
    u = 0.0 if L == 0 else max(0.0, min(1.0, ((pt[0] - a[0]) * ex + (pt[1] - a[1]) * ey) / L))
    return math.dist(pt, (a[0] + ex * u, a[1] + ey * u))


def inside(pt: Point, poly: list[Point]) -> bool:
    ins = False
    for i in range(len(poly)):
        (xi, yi), (xj, yj) = poly[i], poly[i - 1]
        if (yi > pt[1]) != (yj > pt[1]) and pt[0] < (xj - xi) * (pt[1] - yi) / (yj - yi) + xi:
            ins = not ins
    return ins


@dataclass
class Layout:
    config_version: str
    anchors: dict[str, Point]  # 앵커 좌표계
    aliases: dict[str, str]  # uwb anchor_id → 앵커 이름
    walls: list[tuple[Point, Point]] = field(default_factory=list)  # 지도 좌표
    zones: list[tuple[str, list[Point]]] = field(default_factory=list)  # 지도 좌표
    tx: float = 0.0
    ty: float = 0.0
    rot_deg: float = 0.0
    room: tuple[float, float, float, float] = (0.0, 0.0, 0.0, 0.0)  # 앵커 좌표계
    openings: list[tuple[Point, Point]] = field(default_factory=list)  # 문(벽의 트인 구간), 지도 좌표
    # 벽을 지나는 점이 문에서 이만큼 안이면 문으로 지난 것으로 본다. 11/10: 305호 문 옆 앵커 A 가까이에서 위치가 문틀 바깥쪽
    # 벽 앞(14.35, 7.96)에 잡힌 뒤 복도로 가는 위치가 모두 벽에 걸려, 넘어진 뒤 복도로 나가도 마커가 방에 남았다
    # 0.5 m 였을 때 관계자 외 출입 금지 문(폭 2.3 m) 옆 벽을 넘은 값까지 문 통과로 받아 그 방으로 샌 적이 있어(11/10 15:04)
    # 13:51 사례(문틀에서 0.25 m)를 받을 만큼만 남긴다
    door_tol_m: float = 0.3

    def to_map(self, x: float, y: float) -> Point:
        c, s = math.cos(math.radians(self.rot_deg)), math.sin(math.radians(self.rot_deg))
        return (round(self.tx + c * x - s * y, 3), round(self.ty + s * x + c * y, 3))

    def from_map(self, X: float, Y: float) -> Point:
        c, s = math.cos(math.radians(self.rot_deg)), math.sin(math.radians(self.rot_deg))
        return (c * (X - self.tx) + s * (Y - self.ty), -s * (X - self.tx) + c * (Y - self.ty))

    def zone_of(self, pt: Point) -> str | None:
        for zid, poly in self.zones:
            if inside(pt, poly):
                return zid
        return None

    def first_hit(self, p: Point, q: Point) -> float | None:
        """선분 pq 가 처음 닿는 벽까지의 비율 t(0~1). 안 닿으면 None"""
        best = None
        for a, b in self.walls:
            if not cross(p, q, a, b):
                continue
            dx, dy = q[0] - p[0], q[1] - p[1]
            ex, ey = b[0] - a[0], b[1] - a[1]
            den = dx * ey - dy * ex
            t = 0.0 if abs(den) < 1e-12 else ((a[0] - p[0]) * ey - (a[1] - p[1]) * ex) / den
            hit = (p[0] + dx * t, p[1] + dy * t)
            if any(_seg_dist(hit, oa, ob) <= self.door_tol_m for oa, ob in self.openings):
                continue  # 문틀 바로 옆: 문으로 지난 것으로 본다
            best = t if best is None else min(best, t)
        return best

    def anchor_name(self, anchor_id: str) -> str | None:
        if anchor_id in self.anchors:
            return anchor_id
        return self.aliases.get(anchor_id)


def load(path: str | Path, room: tuple[float, float, float, float] | None = None) -> Layout:
    raw = json.loads(Path(path).read_text(encoding="utf-8"))
    t = raw["mapTransform"]
    lay = Layout(
        config_version=raw.get("configVersion", ""),
        anchors={k: (float(v[0]), float(v[1])) for k, v in raw["anchorsMeasured"].items()},
        aliases={a: s["id"] for s in raw.get("signalAnchors", []) for a in s.get("aliases", [])},
        walls=[(tuple(w["a"]), tuple(w["b"])) for w in raw.get("plan", {}).get("walls", [])],
        openings=[(tuple(o["a"]), tuple(o["b"])) for o in raw.get("plan", {}).get("openings", [])],
        zones=[(z["id"], [tuple(c) for c in z["polygon"]]) for z in raw["zones"]],
        tx=float(t["tx"]), ty=float(t["ty"]), rot_deg=float(t["rotDeg"]),
    )
    lay.room = room or _anchor_room(lay)
    return lay


def _anchor_room(lay: Layout) -> tuple[float, float, float, float]:
    """앵커 셋의 무게중심이 든 구역을 앵커 좌표계 사각형으로. 이 밖이면 PositionFilter 가 degraded 로 낸다"""
    pts = [lay.to_map(*a) for a in lay.anchors.values()]
    mid = (sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts))
    zid = lay.zone_of(mid)
    poly = dict(lay.zones)[zid] if zid else pts
    corners = [lay.from_map(*p) for p in poly]
    xs, ys = [c[0] for c in corners], [c[1] for c in corners]
    return (round(min(xs), 3), round(min(ys), 3), round(max(xs), 3), round(max(ys), 3))
