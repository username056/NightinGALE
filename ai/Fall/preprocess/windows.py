"""20Hz 기록 → 2초 창과 라벨."""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

from .common import FS

POSITIVE, NEGATIVE, IGNORE = 1, 0, -1


@dataclass(frozen=True)
class WindowSpec:
    win_s: float = 2.0         # 창 길이
    hop_s: float = 0.2         # 추론 간격
    pre_s: float = 0.3         # 양성: 충격이 창 시작보다 이만큼 이상 뒤
    ignore_before_s: float = 1.5   # 충격 전후 이 범위에 걸치는 비양성 창은 IGNORE
    ignore_after_s: float = 3.0

    @property
    def n(self) -> int:
        return round(self.win_s * FS)

    @property
    def hop(self) -> int:
        return round(self.hop_s * FS)


def make_windows(t: np.ndarray, xyz: np.ndarray, valid: np.ndarray, impact_s: float | None,
                 spec: WindowSpec = WindowSpec()) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """반환: (X [N, n, 3], y [N], t_end [N]). 끊김(valid=False)이 들어간 창은 만들지 않는다.

    IGNORE 창도 남긴다. 학습에서는 빼고, 사건 단위 평가에서는 연속된 점수로 쓴다.
    """
    n = spec.n
    ends = np.arange(n - 1, len(xyz), spec.hop)
    if len(ends) == 0:
        return np.empty((0, n, 3), np.float32), np.empty(0, np.int8), np.empty(0, np.float32)
    bad = np.r_[0, np.cumsum(~valid)]
    ok = (bad[ends + 1] - bad[ends + 1 - n]) == 0
    ends = ends[ok]

    te, ts = t[ends], t[ends - n + 1]
    y = np.full(len(ends), NEGATIVE, np.int8)
    if impact_s is not None and np.isfinite(impact_s):
        pos = (ts + spec.pre_s <= impact_s) & (impact_s <= te)
        near = (te >= impact_s - spec.ignore_before_s) & (ts <= impact_s + spec.ignore_after_s)
        y[near] = IGNORE
        y[pos] = POSITIVE
    X = np.stack([xyz[e - n + 1:e + 1] for e in ends]) if len(ends) else np.empty((0, n, 3), np.float32)
    return X.astype(np.float32), y, te.astype(np.float32)
