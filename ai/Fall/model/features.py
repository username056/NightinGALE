"""2초 창(원시 3축) → 방향에 영향받지 않는 입력.

- 갈래 A: 특징 19개 (규칙 기준선, RF)
- 갈래 B: 3채널 시계열 [|a|, 수직 성분, 수평 성분] (MiniRocket, 1D CNN, TCN)
중력 방향은 창의 가장 오래된 0.5초 평균. 창 전체를 같은 회전으로 돌려도 값이 바뀌지 않는다.
"""

from __future__ import annotations

import numpy as np

from preprocess.common import FS

GRAV_N = 10          # 중력 방향 추정 샘플 수 (0.5초)
FREEFALL_G = 0.6
EPS = 1e-6

FEATURE_NAMES = [
    "mag_max", "mag_min", "mag_mean", "mag_std", "mag_rms", "mag_rng",
    "jerk_max", "jerk_rms",
    "v_max", "v_min", "v_std", "h_max", "h_std",
    "tilt", "freefall_s", "late_std", "early_std", "sma", "peak_pos",
]


def _decompose(X: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """반환: |a| [N, T], 수직 v [N, T], 수평 h [N, T], 중력 평균 g [N, 3]."""
    mag = np.linalg.norm(X, axis=2)
    g = X[:, :GRAV_N].mean(1)
    gn = g / (np.linalg.norm(g, axis=1, keepdims=True) + EPS)
    v = np.einsum("ntc,nc->nt", X, gn)
    h = np.linalg.norm(X - v[..., None] * gn[:, None, :], axis=2)
    return mag, v, h, g


def channels(X: np.ndarray) -> np.ndarray:
    """[N, T, 3] → [N, 3, T] float32."""
    mag, v, h, _ = _decompose(X)
    return np.stack([mag, v, h], axis=1).astype(np.float32)


def features(X: np.ndarray) -> np.ndarray:
    """[N, T, 3] → [N, 19] float32. 순서는 FEATURE_NAMES."""
    mag, v, h, g = _decompose(X)
    ge = X[:, -GRAV_N:].mean(1)
    cos = (ge * g).sum(1) / (np.linalg.norm(ge, axis=1) * np.linalg.norm(g, axis=1) + EPS)
    tilt = np.degrees(np.arccos(np.clip(cos, -1, 1)))
    jerk = np.diff(mag, axis=1) * FS
    F = [
        mag.max(1), mag.min(1), mag.mean(1), mag.std(1), np.sqrt((mag ** 2).mean(1)), mag.max(1) - mag.min(1),
        np.abs(jerk).max(1), np.sqrt((jerk ** 2).mean(1)),
        v.max(1), v.min(1), v.std(1), h.max(1), h.std(1),
        tilt, (mag < FREEFALL_G).sum(1) / FS, mag[:, -GRAV_N:].std(1), mag[:, :GRAV_N].std(1),
        np.abs(mag - 1).sum(1) / FS, mag.argmax(1) / X.shape[1],
    ]
    return np.stack(F, axis=1).astype(np.float32)
