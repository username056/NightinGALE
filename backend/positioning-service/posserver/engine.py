"""태그 하나의 거리 → 위치. ng-relay(로컬 시험 도구)의 Positioner 를 시계를 바깥에서 받도록 옮겼다.

0.5초마다(tick): 앵커별 최근 window 초 거리의 중앙값 → 보정 (d − offset) / scale → trilat2d.solve_xy
→ 걸러내기 → position_filter.PositionFilter(점프 거부·경계·칼만). 앵커 하나라도 비면 측정 없음.

걸러내기(2026-11-09 실험 방 실측으로 정함):
  1) 일관성 q = d_A² − |p − A|². 같은 높이 앵커 3개의 해는 앵커마다 같은 값(높이 차²)이 나와야 한다.
     q ≥ q_weak 정상 / q_min ≤ q < q_weak 애매(부정확, 구역을 바꾸지 않음) / q < q_min 이면 가려진 앵커가
     있다고 보고 앵커 하나를 뺀 두 원의 교점으로 다시 푼다(가림은 거리를 늘리기만 하므로 빼낸 앵커가 더 길어야 함).
     실내 −1.3~+1.8, 복도 −2.8~+4.5, 벽 뒤로 튄 값 −3~−48.
  2) 벽: 직전 → 새 위치 선분이 도면 벽과 만나면 버린다. clamp 이하로 넘었으면 벽 앞으로 당기고,
     같은 구역에서 hold 초 이어지면 실제로 옮겨 간 것으로 보고 받는다.
걸린 측정은 마커를 그 자리에 두고 degraded. 거리가 안 오면 예측하지 않고 제자리, stale·unknown 으로만 바꾼다.
"""
from __future__ import annotations

import math
from collections import deque
from dataclasses import dataclass
from typing import Callable

from .layout import Layout, Point


@dataclass
class Settings:
    offset_m: float = 0.21  # 11/09 5개 지점 평균 +21 cm
    scale: float = 1.0
    window_s: float = 1.0  # 앵커가 0.5초 묶음으로 보내 1초가 안전
    q_min: float = -8.0
    q_weak: float = -3.0
    q_max: float = 6.0
    hold_s: float = 2.0
    resume_s: float = 0.4
    stale_s: float = 3.0
    unknown_s: float = 30.0  # 백엔드 PositionStateMonitor 와 같은 기준
    smooth: float = 0.5  # 방 밖(degraded)을 직전 위치와 섞는 비율
    smooth_weak: float = 0.3
    clamp_m: float = 0.6
    drop_tol_m: float = 0.3
    drop_jump_m: float = 1.5
    walk_mps: float = 1.2
    # 앵커 하나의 거리가 아예 없으면(문 앞에서 앵커 B 가 벽을 따라 가려 측거가 모두 실패, 11/10 15:18 에 48초 멈춤) 남은 두 앵커의
    # 두 원 교점 중 직전 위치에 가까운 쪽을 쓴다. 문으로는 구역을 바꿀 수 있고 벽은 넘지 않는다. 끄려면 False
    missing_two: bool = True


@dataclass
class Estimate:
    """앵커 좌표계 위치와 상태. 지도 좌표·구역은 Layout 으로 바꾼다"""

    x: float | None
    y: float | None
    state: str  # valid / degraded / stale / unknown
    note: str
    measured_at: float | None  # 계산에 쓴 마지막 거리 수신 시각(초)
    method: str  # trilat3 / drop1:C / hold / ...
    anchor_ids: list[str]


class TagTracker:
    def __init__(self, layout: Layout, settings: Settings, solve_xy: Callable, filter_cls: type):
        self.lay = layout
        self.s = settings
        self.solve_xy = solve_xy
        self.Filter = filter_cls
        self.names = list(layout.anchors)
        self.filter = filter_cls(room=layout.room)
        self.buf: dict[str, deque] = {a: deque() for a in self.names}  # (받은 시각, 거리 m)
        self.held = None  # 마지막으로 낸 FilteredPosition(앵커 좌표계)
        self.hold = None  # 벽에 걸린 측정: (처음 걸린 시각, 후보 구역)
        self.last_accept = None
        self.last_meas = None
        self.q = None
        self.now = 0.0

    # ---- 입력 ----

    def add(self, anchor: str, dists_m: list[float], at: float) -> None:
        if anchor in self.buf:
            self.buf[anchor].extend((at, d) for d in dists_m)

    # ---- 걸러내기 ----

    def _drop_one(self, d: list[float]):
        """앵커 하나를 뺀 두 원의 교점 중 쓸 만한 것. ((x, y), 뺀 앵커) 또는 None"""
        if self.held is None:
            return None
        lay, s = self.lay, self.s
        last = lay.to_map(self.held.x, self.held.y)
        best = None
        for i, drop in enumerate(self.names):
            j, k = [n for n in range(3) if n != i]
            (x1, y1), (x2, y2) = lay.anchors[self.names[j]], lay.anchors[self.names[k]]
            r1, r2 = d[j], d[k]
            D = math.hypot(x2 - x1, y2 - y1)
            if D < 1e-6:
                continue
            a = (r1 * r1 - r2 * r2 + D * D) / (2 * D)
            h2 = r1 * r1 - a * a
            h = math.sqrt(h2) if h2 > 0 else 0.0  # 안 만나면 두 원 사이 가장 가까운 점
            mx, my = x1 + a * (x2 - x1) / D, y1 + a * (y2 - y1) / D
            for sgn in ((1, -1) if h > 0 else (1,)):
                px, py = mx + sgn * h * (y2 - y1) / D, my - sgn * h * (x2 - x1) / D
                ax, ay = lay.anchors[drop]
                if d[i] - math.hypot(px - ax, py - ay) < -s.drop_tol_m:
                    continue  # 빼낸 앵커가 오히려 짧다: 가림으로 설명이 안 된다
                P = lay.to_map(px, py)
                if lay.zones and lay.zone_of(P) != lay.zone_of(last):
                    continue  # 앵커 둘로 푼 위치로는 구역을 바꾸지 않는다
                if lay.walls and lay.first_hit(last, P) is not None:
                    continue
                dist = math.dist(last, P)
                waited = (self.now - self.last_accept) if self.last_accept else 0.0
                if dist > s.drop_jump_m + s.walk_mps * waited:
                    continue  # 멈춰 있던 동안 걸어간 만큼만 허용
                if best is None or dist < best[0]:
                    best = (dist, (px, py), drop)
        return None if best is None else (best[1], best[2])

    def _check(self, raw: Point, d: list[float], now: float):
        """(받음, 사유, 쓸 위치, 약함). 사유: ok / weak / clamp / drop:X / nlos / wall / hold"""
        lay, s = self.lay, self.s
        ax, ay = lay.anchors[self.names[0]]
        q = d[0] ** 2 - ((raw[0] - ax) ** 2 + (raw[1] - ay) ** 2)
        self.q = q
        why, note = None, "ok"
        weak = q < s.q_weak
        if not (s.q_min <= q <= s.q_max):
            why = "nlos"
        elif lay.walls and self.held is not None:
            last = lay.to_map(self.held.x, self.held.y)
            cand = lay.to_map(*raw)
            t = lay.first_hit(last, cand)
            if t is not None:
                seg = math.dist(last, cand)
                if (1 - t) * seg <= s.clamp_m:
                    back = max(0.0, t - 0.15 / seg) if seg else 0.0  # 벽 바로 앞(0.15 m)
                    raw = lay.from_map(last[0] + (cand[0] - last[0]) * back,
                                       last[1] + (cand[1] - last[1]) * back)
                    note = "clamp"
                else:
                    why = "wall"
        if why is None and weak and lay.zones and self.held is not None:
            last = lay.to_map(self.held.x, self.held.y)
            cand = lay.to_map(*raw)
            cur = lay.zone_of(last)
            if cur and lay.zone_of(cand) != cur:  # 애매한 측정은 지금 구역 안쪽으로 당긴다
                poly = dict(lay.zones)[cur]
                m = 0.15
                X = min(max(cand[0], min(p[0] for p in poly) + m), max(p[0] for p in poly) - m)
                Y = min(max(cand[1], min(p[1] for p in poly) + m), max(p[1] for p in poly) - m)
                raw = lay.from_map(X, Y)
                note = "clamp"
        if why is None:
            self.hold = None
            return True, ("weak" if weak and note == "ok" else note), raw, weak
        if why == "nlos":
            self.hold = None
            alt = self._drop_one(d)
            if alt is not None:
                return True, f"drop:{alt[1]}", alt[0], True
            return False, why, raw, weak
        zone = lay.zone_of(lay.to_map(*raw))
        if self.hold is None or self.hold[1] != zone:
            self.hold = (now, zone)
        if now - self.hold[0] >= s.hold_s:
            self.hold = None
            return True, "hold", raw, weak
        return False, why, raw, weak

    def _two_circles(self, keep: list[str], d: list[float]):
        """앵커 둘(keep)의 원 교점 중 쓸 만한 지도 밖 좌표계 위치. 없으면 None. 벽은 넘지 않고(문은 됨) 걸은 만큼만 움직인다"""
        if self.held is None:
            return None
        lay, s = self.lay, self.s
        last = lay.to_map(self.held.x, self.held.y)
        pts = [lay.to_map(*v) for v in lay.anchors.values()]
        home = lay.zone_of((sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts)))  # 앵커가 있는 방
        (x1, y1), (x2, y2) = lay.anchors[keep[0]], lay.anchors[keep[1]]
        r1, r2 = d
        D = math.hypot(x2 - x1, y2 - y1)
        if D < 1e-6:
            return None
        a = (r1 * r1 - r2 * r2 + D * D) / (2 * D)
        h2 = r1 * r1 - a * a
        h = math.sqrt(h2) if h2 > 0 else 0.0
        mx, my = x1 + a * (x2 - x1) / D, y1 + a * (y2 - y1) / D
        best = None
        waited = (self.now - self.last_accept) if self.last_accept else 0.0
        for sgn in ((1, -1) if h > 0 else (1,)):
            px, py = mx + sgn * h * (y2 - y1) / D, my - sgn * h * (x2 - x1) / D
            P = lay.to_map(px, py)
            if lay.walls and lay.first_hit(last, P) is not None:
                continue
            if lay.zones:
                z, z0 = lay.zone_of(P), lay.zone_of(last)
                if z is None:
                    continue  # 도면 밖(11/10 기록에서 두 원 교점이 건물 밖으로 65번 나갔다)
                if z != z0 and home not in (z, z0):
                    continue  # 앵커가 있는 방을 드나들 때만 구역을 바꾼다(복도 → 관계자 외 출입 금지로 새지 않게)
            dist = math.dist(last, P)
            if dist > s.drop_jump_m + s.walk_mps * waited:
                continue
            if best is None or dist < best[0]:
                best = (dist, (px, py))
        return None if best is None else best[1]

    # ---- 계산 ----

    def tick(self, now: float, dt: float = 0.5) -> Estimate | None:
        """0.5초마다 부른다. 아직 한 번도 위치가 없으면 None"""
        s = self.s
        self.now = now
        med, missing = {}, []
        for a, q in self.buf.items():
            while q and now - q[0][0] > s.window_s:
                q.popleft()
            if q:
                v = sorted(d for _, d in q)
                med[a] = v[len(v) // 2]
            else:
                missing.append(a)
        raw, gate, weak = None, "", False
        self.q = None
        if len(missing) == 1 and s.missing_two and self.held is not None:
            keep = [a for a in self.names if a != missing[0]]
            alt = self._two_circles(keep, [(med[a] - s.offset_m) / s.scale for a in keep])
            if alt is not None:
                raw, gate, weak = alt, "drop:" + missing[0], True
                if self.last_accept and now - self.last_accept > s.resume_s:
                    self.filter = self.Filter(room=self.lay.room)
                self.last_accept = now
        if not missing:
            d = [(med[a] - s.offset_m) / s.scale for a in self.names]
            r = self.solve_xy([self.lay.anchors[a] for a in self.names], d)
            raw = (r[0], r[1]) if r else None
            if raw:
                ok, gate, raw, weak = self._check(raw, d, now)
                if not ok and self.held is not None:
                    o = self.held
                    return self._estimate(type(o)(o.x, o.y, "degraded", gate), "hold")
                if gate == "hold" or (self.last_accept and now - self.last_accept > s.resume_s):
                    self.filter = self.Filter(room=self.lay.room)
                self.last_accept = now
        if raw is None and self.held is not None:
            o = self.held
            gap = now - (self.last_meas or now)
            if gap > s.unknown_s:
                return Estimate(None, None, "unknown", "gap", self.last_meas, "none", [])
            state = "stale" if gap > s.stale_s else o.state
            return self._estimate(type(o)(o.x, o.y, state, "gap"), "hold")
        out = self.filter.update(raw, dt=dt)
        if raw:
            self.last_meas = now
        weak = raw is not None and (gate.startswith("drop:") or (self.q is not None and self.q < s.q_weak))
        if out is not None and (out.state == "degraded" or weak) and self.held is not None:
            a, o = (s.smooth_weak if weak else s.smooth), self.held
            out = type(out)(o.x + a * (out.x - o.x), o.y + a * (out.y - o.y), "degraded",
                            gate if gate in ("weak", "clamp") else out.note)
        if out is None:
            return None
        self.held = out
        method = gate.replace("drop:", "drop1:") if gate.startswith("drop:") else "trilat3"
        return self._estimate(out, method)

    def _estimate(self, o, method: str) -> Estimate:
        used = [n for n in self.names if not method.endswith(":" + n)] if method != "hold" else []
        return Estimate(o.x, o.y, o.state, o.note, self.last_meas, method, used)
