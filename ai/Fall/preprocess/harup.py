"""HAR-UP CompleteDataSet.csv → Recording.

열 구성은 data/CompleteDataSet/README.md 참고. 목(neck)이 주 입력, 벨트(belt)는 보조다.
"""

from __future__ import annotations

from collections.abc import Iterator
from pathlib import Path

import numpy as np
import pandas as pd

from .common import Recording, drop_held, magnitude, sort_unique

ACC_COL = {"neck": 22, "belt": 15}     # 가속도 x 열 번호 (y, z 는 +1, +2)
SUBJECT, ACTIVITY, TRIAL, TAG = 43, 44, 45, 46
IMPACT_SEARCH_S = 0.5                  # 낙상 Tag 구간 앞뒤로 충격을 찾는 여유


def load(path: Path, positions: tuple[str, ...] = ("neck", "belt")) -> Iterator[Recording]:
    df = pd.read_csv(path, skiprows=2, header=None)
    ts = pd.to_datetime(df[0])
    # pandas 버전마다 datetime 정수 단위가 달라 total_seconds 로 바꾼다
    df["t"] = (ts - ts.min()).dt.total_seconds()

    for (s, a, tr), x in df.groupby([SUBJECT, ACTIVITY, TRIAL]):
        s, a, tr = int(s), int(a), int(tr)
        x = x.sort_values("t", kind="stable")
        t_all = x["t"].to_numpy()
        tags = x[TAG].to_numpy().astype(int)
        kind = "FALL" if a <= 5 else "ADL"

        for pos in positions:
            c = ACC_COL[pos]
            t, xyz = sort_unique(t_all, x[[c, c + 1, c + 2]].to_numpy(float))
            n_raw = len(t)
            t, xyz = drop_held(t, xyz)
            t0 = t[0]
            meta = dict(
                rec_id=f"harup_s{s:02d}_a{a:02d}_t{tr}_{pos}",
                dataset="harup", subject=f"harup_{s:02d}", position=pos,
                activity=str(a), kind=kind, trial=tr, source="CompleteDataSet.csv",
                raw_samples=n_raw, held_dropped=n_raw - len(t),
            )
            rec = Recording(meta, t - t0, xyz)

            if kind == "FALL":
                ft = t_all[tags == a] - t0
                meta["fall_start_s"], meta["fall_end_s"] = ft.min(), ft.max()
                sel = (rec.t >= ft.min() - IMPACT_SEARCH_S) & (rec.t <= ft.max() + IMPACT_SEARCH_S)
                mag = magnitude(xyz)
                i = np.flatnonzero(sel)[mag[sel].argmax()]
                meta["impact_s"], meta["impact_g"] = rec.t[i], mag[i]
                meta["impact_method"] = "max_in_fall_tag"
            # Tag=20 은 activity 2(무릎으로 넘어짐) 뒤 누워 있기(11) 자리에만 나온다.
            # 무릎 꿇은 채 멈춘 상태로 보고 낙상 후 상태로 다룬다(논문에 정의 없음)
            if (tags == 20).any():
                rec.notes.append("tag20_after_fall")
            yield rec
