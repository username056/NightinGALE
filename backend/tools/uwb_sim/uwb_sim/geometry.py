"""가시선 판정용 2차원 기하.

벽은 바닥부터 천장까지 막는 선분으로 보고 높이는 따지지 않는다.
"""

from __future__ import annotations

from .model import Point2, Space, Wall


def walls_between(space: Space, a: Point2, b: Point2) -> list[Wall]:
    """선분 a–b가 지나는 벽 목록.

    벽 끝점(문 틈 가장자리)에 닿거나 벽과 겹쳐 평행하게 지나는 경우는 지나지 않는 것으로 본다.
    """
    return [w for w in space.walls if _crosses(a, b, w.a, w.b)]


def _orient(p: Point2, q: Point2, r: Point2) -> float:
    return (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0])


def _crosses(p: Point2, q: Point2, a: Point2, b: Point2) -> bool:
    """두 선분이 서로의 내부에서 교차하는지(끝점 접촉 제외)."""
    return _orient(p, q, a) * _orient(p, q, b) < 0 and _orient(a, b, p) * _orient(a, b, q) < 0
