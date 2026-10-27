"""데이터셋 공통 전처리: 반복값 제거, 20Hz 리샘플링, ±8g 자르기, 끊김 표시."""

from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np

FS = 20.0          # 공통 샘플링 주기 (Hz)
CLIP_G = 8.0       # Stella 설정안 범위 (축별 ±g)
GAP_MAX_S = 0.4    # 원본 샘플 간격이 이보다 길면 그 사이 보간값은 무효


@dataclass
class Recording:
    """한 기록의 한 센서 위치. t 는 기록 시작(첫 샘플) 기준 초, xyz 는 g."""

    meta: dict
    t: np.ndarray
    xyz: np.ndarray
    excluded: str = ""             # 비어 있지 않으면 제외 사유
    notes: list[str] = field(default_factory=list)


def magnitude(xyz: np.ndarray) -> np.ndarray:
    return np.linalg.norm(xyz, axis=1)


def sort_unique(t: np.ndarray, xyz: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """시각 순으로 정렬하고 같은 시각은 첫 샘플만 남긴다."""
    order = np.argsort(t, kind="stable")
    t, xyz = t[order], xyz[order]
    t, idx = np.unique(t, return_index=True)
    return t, xyz[idx]


def drop_held(t: np.ndarray, xyz: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """3축 값이 직전 샘플과 완전히 같으면 버린다.

    HAR-UP 은 센서값을 카메라 프레임 시각에 맞춰 복제해서 샘플의 약 1/3 이 반복값이다.
    그대로 보간하면 계단 모양이 생기므로 값이 처음 나온 샘플만 남긴다.
    """
    keep = np.r_[True, np.any(np.diff(xyz, axis=0) != 0, axis=1)]
    return t[keep], xyz[keep]


def resample(t: np.ndarray, xyz: np.ndarray, fs: float = FS, clip: float = CLIP_G,
             gap_max: float = GAP_MAX_S) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """fs 균일 격자에 선형 보간하고 축별로 ±clip 으로 자른다.

    입력 t 는 0 에서 시작한다고 가정한다. 반환: (grid, xyz_grid, valid)
    valid 는 격자점을 둘러싼 두 원본 샘플의 간격이 gap_max 이하인지 여부다.
    원본이 20Hz 이하라 저역 통과 없이 보간한다. 더 빠른 원본(Stella 50Hz 등)은 호출 전에 걸러야 한다.
    """
    grid = np.arange(0.0, t[-1] + 1e-9, 1.0 / fs)
    out = np.column_stack([np.interp(grid, t, xyz[:, i]) for i in range(3)])
    j = np.clip(np.searchsorted(t, grid, side="right"), 1, len(t) - 1)
    valid = (t[j] - t[j - 1]) <= gap_max
    return grid, np.clip(out, -clip, clip).astype(np.float32), valid
