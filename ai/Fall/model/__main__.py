"""피험자 단위 교차검증으로 후보 모델의 창별 OOF 점수를 만들고 리포트까지 실행.

    uv run python -m model --models rule,rf,minirocket,cnn,tcn --seeds 3 --name condA
    uv run python -m model --resume runs/<실행 폴더> --models tcn      # 이어서 실행 (이미 있는 점수는 건너뜀)

출력: runs/<날짜-시각>_<이름>/
    config.json   설정, git 커밋, 모델별 소요 시간
    windows.parquet  창 정보(rec_id, t_end, y, subject, dataset, fold)
    scores.parquet   모델(·시드)별 OOF 점수. 지표·앙상블은 여기서 다시 계산(재학습 불필요)
    train_log.csv    신경망 에폭별 손실
"""

from __future__ import annotations

import argparse
import json
import subprocess
import time
from datetime import datetime
from pathlib import Path

import numpy as np
import pandas as pd

from . import report
from .data import load
from .models import SEEDED, make
from .splits import subject_folds

RUNS = Path(__file__).resolve().parent.parent / "runs"


def git_commit() -> str:
    try:
        rev = subprocess.run(["git", "rev-parse", "--short", "HEAD"], capture_output=True, text=True).stdout.strip()
        dirty = subprocess.run(["git", "status", "--porcelain", "--", "."], capture_output=True, text=True).stdout
        return rev + ("-dirty" if dirty.strip() else "")
    except OSError:
        return "unknown"


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--group", default="chest", help="chest(주 입력) 또는 waist")
    ap.add_argument("--models", default="rule,rf,minirocket,cnn,tcn")
    ap.add_argument("--seeds", type=int, default=3, help="신경망 시드 개수")
    ap.add_argument("--folds", type=int, default=10)
    ap.add_argument("--name", default="run")
    ap.add_argument("--resume", type=Path)
    args = ap.parse_args()

    W = load(args.group)
    fold = subject_folds(W.subject, args.folds)
    if args.resume:
        run = args.resume
        cfg = json.loads((run / "config.json").read_text())
        assert cfg["group"] == args.group and cfg["folds"] == args.folds, "기존 실행과 설정이 다름"
        assert (pd.read_parquet(run / "windows.parquet").fold.to_numpy() == fold).all(), "fold 배정이 다름"
        scores = pd.read_parquet(run / "scores.parquet")
        log = pd.read_csv(run / "train_log.csv") if (run / "train_log.csv").exists() else pd.DataFrame()
    else:
        run = RUNS / f"{datetime.now():%Y%m%d-%H%M}_{args.name}"
        run.mkdir(parents=True)
        cfg = {"group": args.group, "folds": args.folds, "git": git_commit(), "data": W.meta, "elapsed_s": {}}
        pd.DataFrame({"rec_id": W.rec, "t_end": W.t_end, "y": W.y, "subject": W.subject,
                      "dataset": W.dataset, "fold": fold}).to_parquet(run / "windows.parquet")
        scores, log = pd.DataFrame(index=range(len(W))), pd.DataFrame()
    print(f"[실행 폴더] {run}")

    for name in args.models.split(","):
        for seed in (range(args.seeds) if name in SEEDED else [0]):
            key = f"{name}_s{seed}" if name in SEEDED else name
            if key in scores:
                print(f"{key}: 이미 있음, 건너뜀")
                continue
            t0 = time.time()
            P = np.full(len(W), np.nan, np.float32)
            for k in range(args.folds):
                tr, te = (fold != k) & (W.y >= 0), fold == k
                m = make(name, seed).fit(W.X[tr], W.y[tr], W.subject[tr])
                P[te] = m.predict(W.X[te])
                if hasattr(m, "history"):
                    h = pd.DataFrame(m.history, columns=["epoch", "train_loss", "val_loss"]).assign(model=key, fold=k)
                    log = pd.concat([log, h], ignore_index=True)
                    print(f"  {key} fold {k}: 에폭 {len(m.history)}, 최적 {m.best_epoch}, "
                          f"검증 손실 {min(x[2] for x in m.history):.4f} ({time.time() - t0:.0f}s)")
            scores[key] = P
            cfg["elapsed_s"][key] = round(time.time() - t0, 1)
            scores.to_parquet(run / "scores.parquet")
            if len(log):
                log.to_csv(run / "train_log.csv", index=False)
            (run / "config.json").write_text(json.dumps(cfg, indent=2, ensure_ascii=False))
            print(f"{key}: 완료 {cfg['elapsed_s'][key]:.0f}s")

    report.run(run)


if __name__ == "__main__":
    main()
