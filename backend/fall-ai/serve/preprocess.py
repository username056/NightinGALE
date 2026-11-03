"""FD-02 창(50Hz 원시 샘플) → 모델 입력. 상태 없음: 창 하나만 보고 처리한다.

- 순번(seq)으로 정렬·중복 제거. 빠진 순번은 결측 비율로 보고 시각(tMs) 기준 선형 보간
- 마지막 샘플 시각을 창 끝으로 두고 원시 주기(50Hz) 균일 격자 → 4차 Butterworth 저역 통과(sosfiltfilt) → 모델 주기 격자로 선형 보간 → ±8g
- 학습 데이터는 세션 전체에 필터를 걸었고 여기서는 창 하나에만 건다. 창 가장자리 값이 조금 다를 수 있다
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np
from scipy.signal import butter, sosfiltfilt

RAW_FS = 50.0      # 태그 샘플링(백엔드 nightingale.fall.sample-rate-hz)
CLIP_G = 8.0
SAT_MARGIN_G = 0.01


class WindowTooShort(ValueError):
    """창 길이가 모델 입력보다 짧음. 백엔드 nightingale.fall.window 를 모델 창 길이 이상으로 둔다."""


@dataclass(frozen=True)
class InputSpec:
    fs: float          # 모델 입력 주기
    win_s: float       # 모델 입력 길이
    lowpass_hz: float  # 원시 → 모델 주기로 줄이기 전 저역 통과

    @property
    def n(self) -> int:
        return round(self.fs * self.win_s)


def to_input(seq: np.ndarray, t_ms: np.ndarray, xyz: np.ndarray, range_g: int,
             spec: InputSpec) -> tuple[np.ndarray, int, float, float]:
    """반환: (x [n, 3] g, 창 끝 tMs, 결측 비율, 포화 비율)."""
    seq, idx = np.unique(seq, return_index=True)
    t_ms, xyz = t_ms[idx].astype(np.float64), xyz[idx].astype(np.float64)
    span_s = (t_ms[-1] - t_ms[0]) / 1000.0
    need_s = spec.win_s - 1.0 / RAW_FS
    if len(seq) < 2 or span_s < need_s - 0.05:
        raise WindowTooShort(f"창 {span_s:.2f}s, 필요 {spec.win_s:.1f}s (50Hz {round(spec.win_s * RAW_FS)}샘플)")

    expected = int(seq[-1] - seq[0] + 1)
    missing = max(0.0, 1.0 - len(seq) / expected)
    saturated = float(np.mean(np.any(np.abs(xyz) >= range_g - SAT_MARGIN_G, axis=1)))

    t = (t_ms - t_ms[-1]) / 1000.0                     # 창 끝 = 0, 과거는 음수
    n_raw = round(spec.win_s * RAW_FS)
    g_raw = -np.arange(n_raw)[::-1] / RAW_FS
    x_raw = np.column_stack([np.interp(g_raw, t, xyz[:, i]) for i in range(3)])
    x_raw = sosfiltfilt(butter(4, spec.lowpass_hz, fs=RAW_FS, output="sos"), x_raw, axis=0)
    g = -np.arange(spec.n)[::-1] / spec.fs
    x = np.column_stack([np.interp(g, g_raw, x_raw[:, i]) for i in range(3)])
    return np.clip(x, -CLIP_G, CLIP_G).astype(np.float32), int(t_ms[-1]), missing, saturated
