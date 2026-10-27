"""UMAFall CSV 폴더 → Recording.

파일 구조는 data/UMAFall_Dataset_corrected_version/README.md 참고. CHEST 가 주 입력, WAIST 는 보조다.
손목·발목 센서는 학습 입력으로 쓰지 않고, 낙상 충격 시각을 교차 확인하는 데만 쓴다.
"""

from __future__ import annotations

import io
import re
from collections.abc import Iterator
from pathlib import Path

import numpy as np
import pandas as pd

from .common import Recording, magnitude, sort_unique

BODY_SENSORS = ("CHEST", "WAIST", "WRIST", "ANKLE")   # 오른쪽 주머니 스마트폰은 쓰지 않는다
ACCEL = 0
MIN_SECONDS = 2.0          # 창 하나(2초)보다 짧으면 제외
GLITCH_REST_G = 0.4        # 시작 5샘플 중앙값이 이보다 작으면 1/4 배율 구간으로 본다
GLITCH_END_G = 0.6         # 10샘플 중앙값이 이보다 커지면 정상 배율로 돌아온 것
GLITCH_MARGIN_S = 0.5      # 배율이 바뀐 지점 뒤로 더 잘라 내는 여유
PEAK_AGREE_S = 1.0         # 다른 센서 피크와 이 안이면 같은 충격으로 본다
MIN_IMPACT_G = 1.5         # 충격 시각의 크기가 이보다 작으면 이 센서는 충격을 못 잡은 것

NAME = re.compile(r"UMAFall_Subject_(\d+)_(ADL|Fall)_(.+?)_(\d+)_(\d{4}-\d\d-\d\d_\d\d-\d\d-\d\d)\.csv")
SENSOR_LINE = re.compile(r"%\s*([0-9A-Fa-f:]{17});\s*(\d+);\s*(\w+);")
META_LINE = re.compile(r"%\s*(Age|Gender|Height\(cm\)|Weight\(Kg\)):\s*(\S+)")


def read_file(path: Path) -> tuple[dict, dict[str, tuple[np.ndarray, np.ndarray]]]:
    """헤더 정보와 부위별 가속도 (t 초, xyz g). 시각은 파일 안 모든 센서가 공유한다."""
    lines = path.read_text(encoding="latin-1").splitlines(keepends=True)
    sensor_id, info = {}, {}
    for line in lines:
        s = line.strip()
        if m := SENSOR_LINE.match(s):
            sensor_id[m.group(3)] = int(m.group(2))
        elif m := META_LINE.match(s):
            info.setdefault(m.group(1), m.group(2))
    body = "".join(ln for ln in lines if ln.strip() and not ln.lstrip().startswith("%"))
    df = pd.read_csv(io.StringIO(body), sep=";", header=None, usecols=range(7),
                     names=["ts", "n", "x", "y", "z", "type", "sid"])
    acc = {}
    for pos in BODY_SENSORS:
        if pos not in sensor_id:
            continue
        a = df[(df["type"] == ACCEL) & (df["sid"] == sensor_id[pos])]
        if len(a):
            acc[pos] = sort_unique(a["ts"].to_numpy(float) / 1000.0, a[["x", "y", "z"]].to_numpy(float))
    return info, acc


def startup_glitch_end(t: np.ndarray, mag: np.ndarray) -> float | None:
    """기록 앞부분이 1/4 배율(정지 시 약 0.25g)로 찍힌 구간의 끝 시각. 없으면 None.

    CHEST SensorTag 에서 745개 중 약 120개 기록이 이렇게 시작한다. 길이는 0.1~9.8초로 제각각이고
    항상 기록 맨 앞에서만 나타난다.
    """
    if np.median(mag[:5]) >= GLITCH_REST_G:
        return None
    for k in range(len(mag) - 10):
        if np.median(mag[k:k + 10]) > GLITCH_END_G:
            return float(t[k])
    return float(t[-1])


def clean_signal(t: np.ndarray, xyz: np.ndarray) -> tuple[np.ndarray, np.ndarray, float | None]:
    """앞부분 1/4 배율 구간을 잘라 낸다. 반환: (t, xyz, 잘라 낸 끝 시각 또는 None)"""
    end = startup_glitch_end(t, magnitude(xyz))
    if end is None:
        return t, xyz, None
    keep = t >= end + GLITCH_MARGIN_S
    return t[keep], xyz[keep], end + GLITCH_MARGIN_S


def find_impact(t: np.ndarray, mag: np.ndarray, ref_peaks: list[float]) -> tuple[float | None, str]:
    """충격 시각. 크기 최대점이 다른 센서 피크와 맞으면 그대로 쓰고, 어긋나면 다른 센서 피크 중앙값 ±1초 안의 최대점을 쓴다."""
    tp = float(t[mag.argmax()])
    if not ref_peaks or any(abs(tp - r) <= PEAK_AGREE_S for r in ref_peaks):
        return tp, "max"
    c = float(np.median(ref_peaks))
    sel = np.abs(t - c) <= PEAK_AGREE_S
    if not sel.any():
        return None, "no_samples_near_other_sensors"
    return float(t[np.flatnonzero(sel)[mag[sel].argmax()]]), "max_near_other_sensors"


def load(folder: Path, positions: tuple[str, ...] = ("CHEST", "WAIST")) -> Iterator[Recording]:
    for path in sorted(folder.glob("UMAFall_Subject_*.csv")):
        m = NAME.match(path.name)
        if not m:
            continue
        subj, kind, act, trial, stamp = int(m.group(1)), m.group(2), m.group(3), int(m.group(4)), m.group(5)
        info, acc = read_file(path)
        cleaned = {p: clean_signal(*acc[p]) for p in acc}

        # 잘라 낸 뒤 남은 신호에서 각 센서의 크기 최대점 (공유 시각 기준)
        peaks = {p: float(tt[magnitude(v).argmax()]) for p, (tt, v, _) in cleaned.items() if len(tt)}

        for pos in positions:
            meta = dict(
                rec_id=f"uma_s{subj:02d}_{act}_{trial}_{stamp}_{pos.lower()}",
                dataset="umafall", subject=f"uma_{subj:02d}", position=pos.lower(),
                activity=act, kind="FALL" if kind == "Fall" else "ADL", trial=trial, source=path.name,
                age=info.get("Age"), gender=info.get("Gender"),
            )
            if pos not in acc:
                yield Recording(meta, np.empty(0), np.empty((0, 3)), excluded="no_data")
                continue
            t, xyz, cut = cleaned[pos]
            meta["raw_samples"] = len(acc[pos][0])
            notes = []
            if cut is not None:
                meta["glitch_trim_s"] = cut - acc[pos][0][0]
                notes.append("startup_quarter_scale_trimmed")
            if len(t) < 2 or t[-1] - t[0] < MIN_SECONDS:
                yield Recording(meta, np.empty(0), np.empty((0, 3)), excluded="too_short_after_trim", notes=notes)
                continue

            excluded = ""
            if meta["kind"] == "FALL":
                refs = [v for p, v in peaks.items() if p != pos]
                if refs and cut is not None and np.median(refs) < t[0]:
                    excluded = "impact_inside_glitch"
                else:
                    mag = magnitude(xyz)
                    tp, how = find_impact(t, mag, refs)
                    if tp is None:
                        excluded = how
                    else:
                        g = float(mag[np.searchsorted(t, tp)])
                        meta.update(impact_s=tp - t[0], impact_g=g, impact_method=how)
                        if g < MIN_IMPACT_G:
                            excluded = "weak_impact"
            yield Recording(meta, t - t[0], xyz, excluded=excluded, notes=notes)
