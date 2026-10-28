"""전처리 출력(windows_*.npz, recordings.csv) 읽기."""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

import numpy as np
import pandas as pd

PROCESSED = Path(__file__).resolve().parent.parent / "data" / "processed"

HARUP_ACTIVITY = {
    "1": "fall_forward_hands", "2": "fall_forward_knees", "3": "fall_backward", "4": "fall_sideward",
    "5": "fall_sitting_chair", "6": "walking", "7": "standing", "8": "sitting", "9": "picking_up",
    "10": "jumping", "11": "laying",
}
# 요양병원 환자에게 없는 동작. 오경보는 이 동작을 뺀 값도 함께 보고
NOT_IN_WARD = {"jumping", "Hopping", "Jogging"}
# 감지 대상 기준 낙상 종류 (ai/Fall/README.md 감지 대상). 공개 데이터에는 옮겨 앉기·주저앉음 없음
FALL_TYPE = {
    "fall_forward_hands": "standing", "fall_forward_knees": "standing", "fall_backward": "standing",
    "fall_sideward": "standing", "fall_sitting_chair": "sitting_down",
    "forwardFall": "standing", "backwardFall": "standing", "lateralFall": "standing",
}


@dataclass
class Windows:
    X: np.ndarray        # [N, 40, 3] 원시 3축 (g)
    y: np.ndarray        # [N] 1 양성, 0 음성, -1 무시
    t_end: np.ndarray    # [N] 창 마지막 샘플 시각 (기록 기준 초)
    rec: np.ndarray      # [N] rec_id
    subject: np.ndarray  # [N]
    dataset: np.ndarray  # [N]
    recs: pd.DataFrame   # rec_id 인덱스: dataset, subject, kind, activity, fall_type, impact_s, hours
    meta: dict

    def __len__(self) -> int:
        return len(self.y)


def load(group: str = "chest", root: Path = PROCESSED) -> Windows:
    d = np.load(root / f"windows_{group}.npz")
    recs = pd.read_csv(root / "recordings.csv", dtype={"activity": str})
    recs = recs[recs.excluded.isna()].set_index("rec_id")
    act = recs.activity.where(recs.dataset != "harup", recs.activity.map(HARUP_ACTIVITY))
    recs = recs.assign(
        activity=act,
        fall_type=act.map(FALL_TYPE).where(recs.kind == "FALL"),
        hours=recs.duration_s * (1 - recs.invalid_frac.fillna(0)) / 3600,
    )
    used = np.unique(d["rec_id"])
    recs = recs.loc[used, ["dataset", "subject", "kind", "activity", "fall_type", "impact_s", "hours"]]
    meta = {k: d[k].item() for k in ("fs", "win_s", "hop_s", "pre_s", "ignore_before_s", "ignore_after_s")}
    return Windows(d["X"], d["y"], d["t_end"], d["rec_id"], d["subject"], d["dataset"], recs, meta)
