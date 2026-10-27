"""공개 데이터 → data/processed/ 의 recordings.csv, signals.parquet, windows_{group}.npz

    cd ai/Fall
    uv run python -m preprocess
"""

from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
import pandas as pd

from . import harup, umafall
from .common import FS, Recording, resample
from .windows import IGNORE, POSITIVE, WindowSpec, make_windows

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "data"

# 환자복 가슴 부착에 가까운 위치끼리 묶는다. chest 가 주 입력, waist 는 보조 실험용
GROUPS = {
    "chest": {("harup", "neck"), ("umafall", "chest")},
    "waist": {("harup", "belt"), ("umafall", "waist")},
}


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--harup", type=Path, default=DATA / "CompleteDataSet" / "CompleteDataSet.csv")
    ap.add_argument("--umafall", type=Path, default=DATA / "UMAFall_Dataset_corrected_version")
    ap.add_argument("--out", type=Path, default=DATA / "processed")
    args = ap.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    spec = WindowSpec()

    recs: list[Recording] = []
    print("HAR-UP 읽는 중 ...")
    recs += list(harup.load(args.harup))
    print("UMAFall 읽는 중 ...")
    recs += list(umafall.load(args.umafall))

    rows, signals = [], []
    windows = {g: [] for g in GROUPS}
    for rec in recs:
        row = dict(rec.meta, excluded=rec.excluded, notes=";".join(rec.notes))
        if not rec.excluded:
            grid, xyz, valid = resample(rec.t, rec.xyz)
            row.update(samples_20hz=len(grid), duration_s=grid[-1], invalid_frac=1 - valid.mean())
            signals.append(pd.DataFrame(dict(rec_id=rec.meta["rec_id"], t=grid.astype(np.float32),
                                             ax=xyz[:, 0], ay=xyz[:, 1], az=xyz[:, 2], valid=valid)))
            X, y, te = make_windows(grid, xyz, valid, rec.meta.get("impact_s"), spec)
            row.update(windows=len(y), windows_pos=int((y == POSITIVE).sum()), windows_ignore=int((y == IGNORE).sum()))
            if rec.meta["kind"] == "FALL" and not (y == POSITIVE).any():
                row["notes"] = ";".join(rec.notes + ["no_positive_window"])
            key = (rec.meta["dataset"], rec.meta["position"])
            for g, members in GROUPS.items():
                if key in members and len(y):
                    windows[g].append((X, y, te, rec.meta))
        rows.append(row)

    table = pd.DataFrame(rows)
    table.to_csv(args.out / "recordings.csv", index=False)
    pd.concat(signals, ignore_index=True).to_parquet(args.out / "signals.parquet", index=False)

    for g, items in windows.items():
        np.savez_compressed(
            args.out / f"windows_{g}.npz",
            X=np.concatenate([i[0] for i in items]),
            y=np.concatenate([i[1] for i in items]),
            t_end=np.concatenate([i[2] for i in items]),
            rec_id=np.concatenate([np.repeat(i[3]["rec_id"], len(i[1])) for i in items]),
            subject=np.concatenate([np.repeat(i[3]["subject"], len(i[1])) for i in items]),
            dataset=np.concatenate([np.repeat(i[3]["dataset"], len(i[1])) for i in items]),
            kind=np.concatenate([np.repeat(i[3]["kind"], len(i[1])) for i in items]),
            fs=FS, win_s=spec.win_s, hop_s=spec.hop_s, pre_s=spec.pre_s,
            ignore_before_s=spec.ignore_before_s, ignore_after_s=spec.ignore_after_s,
        )
    summarize(table, args.out)


def summarize(table: pd.DataFrame, out: Path) -> None:
    pd.set_option("display.width", 200)
    print(f"\n출력: {out}")
    used = table[table.excluded == ""]
    print("\n[기록 수] 사용 / 제외")
    s = table.assign(used=table.excluded == "").groupby(["dataset", "position", "kind"]).used
    print(pd.DataFrame({"사용": s.sum(), "제외": s.count() - s.sum()}).to_string())
    ex = table[table.excluded != ""]
    if len(ex):
        print("\n[제외 사유]")
        print(ex.groupby(["dataset", "position", "excluded"]).size().to_string())
    print("\n[창 수] 전체 / 양성 / IGNORE")
    w = used.groupby(["dataset", "position"])[["windows", "windows_pos", "windows_ignore"]].sum()
    print(w.to_string())
    nopos = used[used.notes.str.contains("no_positive_window", na=False)]
    if len(nopos):
        print(f"\n[양성 창이 없는 낙상 기록] {len(nopos)}개:", ", ".join(nopos.rec_id.head(10)))


if __name__ == "__main__":
    main()
