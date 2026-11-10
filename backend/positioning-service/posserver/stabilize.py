"""화면에 보낼 위치를 안정시킨다(앱·웹 공통). 계산(engine)은 그대로 두고 내보내기 직전에 거친다.

1) 도면 안으로 당기기: 계산 위치가 어느 구역에도 없으면(건물 밖) 가장 가까운 구역 안쪽(벽에서 0.15 m)으로 당긴다.
   벽 근처에서 방 안팎을 오가며 구역·상태가 바뀌던 것을 막는다.
2) 정지 고정(데드밴드): 가만히 있으면 보여 주는 위치를 움직이지 않는다. 최근 1.5초 중앙값과 3.5초 중앙값이 모두
   보여 주는 위치에서 lock_m(0.9 m) 넘게 벗어나야 '움직임'으로 보고 1.5초 중앙값을 따라간다. 두 중앙값이 다시 모이면 고정한다.
   11/09 배포 서버 정지 기록: 계산 위치가 약 1 m 떨어진 두 자리를 오가 마커가 34초에 57번 움직였는데 3번으로 줄었다.
   걷기(복도 왕복 기록)는 원래 위치보다 평균 0.4 m 늦게 따라온다.
3) 상태 깜빡임 막기: valid ↔ degraded 는 같은 상태가 state_hold_s 이어질 때만 바꾼다. stale·unknown 은 바로 낸다.

지금은 기본으로 끈다(StabilizeSettings.enabled, STABLE_ENABLED). 끄면 계산 위치·상태를 그대로 보낸다.
"""
from __future__ import annotations

import math
from dataclasses import dataclass

from .layout import Layout, Point


@dataclass
class StabilizeSettings:
    lock_m: float = 0.9  # 고정된 위치에서 이만큼 벗어나야 움직임으로 본다
    fast_n: int = 3  # 빠른 중앙값(최근 1.5초): 움직일 때 따라가는 위치
    slow_n: int = 7  # 느린 중앙값(최근 3.5초): 움직임 확인·멈춤 판단
    settle_m: float = 0.25  # 빠른·느린 중앙값 차이가 이 안으로 settle_n 번 이어지면 멈춘 것으로 본다
    # 2(1초)였을 때 천천히 걷는 중에도 두 중앙값이 비슷해져 다시 고정됐고, 마커가 4초쯤 멈췄다 한 번에 따라갔다(11/10 복도).
    # 6(3초): 같은 기록에서 마커와 계산 위치 차이 평균 0.57 → 0.43 m, 최대 3.18 → 1.84 m. 정지 1분 이동 2 → 7번
    settle_n: int = 6
    jump_m: float = 2.5  # 이보다 크게 튀면(필터 새로 시작 등) 바로 옮긴다
    wall_margin_m: float = 0.15
    state_hold_s: float = 1.5
    # 기본은 끔(11/10): 보정 없이 0.5초마다 계산 위치를 그대로 보낸 로컬 화면이 정지 고정보다 자연스러웠다
    # (1:N 측거 뒤 정지 흔들림이 평균 0.3~0.4 m 로 줄었고, 정지 고정은 출발이 1.5~2.5초 늦었다). 켜려면 STABLE_ENABLED=1
    enabled: bool = False


def clamp_inside(lay: Layout, p: Point, margin: float) -> Point:
    """어느 구역에도 없으면 가장 가까운 구역(사각형으로 보고) 안쪽으로 당긴다"""
    if not lay.zones or lay.zone_of(p) is not None:
        return p
    best = None
    for _, poly in lay.zones:
        x0, x1 = min(q[0] for q in poly) + margin, max(q[0] for q in poly) - margin
        y0, y1 = min(q[1] for q in poly) + margin, max(q[1] for q in poly) - margin
        if x0 > x1 or y0 > y1:
            continue
        c = (min(max(p[0], x0), x1), min(max(p[1], y0), y1))
        d = math.dist(p, c)
        if best is None or d < best[0]:
            best = (d, c)
    return best[1] if best else p


def _median(points: list[Point]) -> Point:
    xs = sorted(p[0] for p in points)
    ys = sorted(p[1] for p in points)
    m = len(points) // 2
    if len(points) % 2:
        return (xs[m], ys[m])
    return ((xs[m - 1] + xs[m]) / 2, (ys[m - 1] + ys[m]) / 2)


class Stabilizer:
    """태그 하나. update 는 0.5초마다 지도 좌표 위치와 상태를 받아 보여 줄 위치·상태를 돌려준다.

    가만히 있을 때는 보여 주는 위치를 고정하고, 빠른 중앙값(1.5초)과 느린 중앙값(3.5초)이 모두 고정 위치에서 lock_m(0.9 m) 넘게
    벗어나면 움직임으로 보고 빠른 중앙값을 따라간다. 두 중앙값이 3초 동안 가까우면(settle_m, settle_n 번 연속) 멈춘다.
    평균이 아니라 중앙값이라 한쪽 앵커가 가려져 1 m 씩 튀는 값(11/09 실측: 두 자리 사이를 오감)에 덜 끌려간다
    """

    def __init__(self, lay: Layout, s: StabilizeSettings | None = None):
        self.lay = lay
        self.s = s or StabilizeSettings()
        self.reset()

    def reset(self) -> None:
        self.buf: list[Point] = []
        self.shown: Point | None = None
        self.moving = False
        self.settled = 0
        self.state: str | None = None
        self.pending: tuple[str, float] | None = None  # (바꾸려는 상태, 처음 본 시각)

    def update(self, p: Point, state: str, now: float, dt: float, weak: bool = False) -> tuple[Point, str]:
        """weak: 거리 일관성이 애매한 측정(engine 의 weak·앵커 하나 뺀 계산). 고정 중이면 버린다"""
        s = self.s
        p = clamp_inside(self.lay, p, s.wall_margin_m)
        if weak and self.shown is not None and not self.moving:
            return self.shown, self._state(state, now)  # 11/09: 출발 직전 애매한 값 3개가 반대쪽으로 1 m 끌고 감
        if self.shown is None or (self.buf and math.dist(p, _median(self.buf[-s.fast_n :])) > s.jump_m):
            self.buf = [p]
            self.shown = p
            self.moving = False
            self.settled = 0
            return self.shown, self._state(state, now)
        self.buf = (self.buf + [p])[-max(s.fast_n, s.slow_n) :]
        fast = _median(self.buf[-s.fast_n :])
        slow = _median(self.buf[-s.slow_n :])
        if not self.moving:
            if math.dist(fast, self.shown) > s.lock_m and math.dist(slow, self.shown) > s.lock_m:
                self.moving = True
                self.settled = 0
        if self.moving:
            self.shown = fast
            self.settled = self.settled + 1 if math.dist(fast, slow) < s.settle_m else 0
            if self.settled >= s.settle_n:
                self.moving = False
        return self.shown, self._state(state, now)

    def _state(self, state: str, now: float) -> str:
        if state in ("stale", "unknown") or self.state is None or self.state in ("stale", "unknown"):
            self.state, self.pending = state, None
            return state
        if state == self.state:
            self.pending = None
        elif self.pending is None or self.pending[0] != state:
            self.pending = (state, now)
        elif now - self.pending[1] >= self.s.state_hold_s:
            self.state, self.pending = state, None
        return self.state
