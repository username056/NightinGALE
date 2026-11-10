"""보낼 위치를 최근 몇 개의 중앙값으로 낸다(표시 안정화를 끈 대신 가볍게 튐만 줄인다).

11/10 보정 없이 계산 위치를 그대로 보내니 자연스러웠지만, 가만히 있을 때 0.3 m 떨어진 두 자리를 오가고
벽 근처에서 한 번씩 1 m 넘게 튀었다. x·y 를 따로 최근 n 개(기본 3개 = 1.5초)의 중앙값으로 내면 한 번 튄 값은 버려지고
지연은 약 0.5초만 는다. 크게 건너뛰거나(jump_m) 위치가 끊기면(gap_s) 새로 시작해 늦게 따라가지 않게 한다.
"""
from __future__ import annotations

import math
from dataclasses import dataclass

Point = tuple[float, float]


@dataclass
class MedianSettings:
    n: int = 3  # 0 이나 1 이면 끈다
    jump_m: float = 3.0
    gap_s: float = 2.0


class MedianFilter:
    def __init__(self, s: MedianSettings | None = None):
        self.s = s or MedianSettings()
        self.reset()

    def reset(self) -> None:
        self.buf: list[Point] = []
        self.at = None

    def update(self, p: Point, now: float) -> Point:
        s = self.s
        if s.n <= 1:
            return p
        if self.at is not None and now - self.at > s.gap_s:
            self.buf = []
        if self.buf and math.dist(p, self.buf[-1]) > s.jump_m:
            self.buf = []
        self.at = now
        self.buf = (self.buf + [p])[-s.n :]
        xs = sorted(q[0] for q in self.buf)
        ys = sorted(q[1] for q in self.buf)
        m = len(self.buf) // 2
        if len(self.buf) % 2:
            return (xs[m], ys[m])
        return ((xs[m - 1] + xs[m]) / 2, (ys[m - 1] + ys[m]) / 2)
