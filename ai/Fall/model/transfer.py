"""교차 위치 비교: 한 위치로 학습·임계값을 정한 모델을 다른 위치 데이터로 평가.

    uv run python -m model.transfer --cross runs/<가슴→허리> --source runs/<가슴 실행> --target runs/<허리 실행>

- 같은 위치: target 실행(평가 위치로 학습). 비교 기준
- 교차, 임계값 다시 정함: 평가 위치에서 recall 95% 로 다시 맞춤 → 구분 능력이 유지되는지
- 교차, 임계값 옮김: 학습 위치 OOF 에서 recall 95% 로 정한 임계값을 그대로 적용 → 실제 배포와 같은 상황
- 세 실행의 평가 fold 가 같으므로 같은 위치 대비 차이를 평가 피험자 단위로 짝지어 계산
결과: <cross>/transfer.md
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
import pandas as pd

from .data import load
from .evaluate import (boot_stats, boot_weights, build_index, ci, per_record, subject_totals, summarize,
                       threshold_for_recall, trigger)
from .report import RECALL_OP, candidates

NAMES = ["rule", "rf", "minirocket", "cnn_seedavg", "tcn_seedavg", "rf+cnn", "rf+tcn"]


def _load_run(run: Path):
    cfg = json.loads((run / "config.json").read_text())
    W = load(cfg["group"])
    assert (pd.read_parquet(run / "windows.parquet").rec_id.to_numpy() == W.rec).all()
    return cfg, W, candidates(pd.read_parquet(run / "scores.parquet"))


def _thr(a, tr, ix):
    return 0.5 if np.isin(np.unique(a), [0.0, 1.0]).all() else threshold_for_recall(tr, ix, RECALL_OP)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--cross", type=Path, required=True)
    ap.add_argument("--source", type=Path, required=True, help="학습 위치의 같은 위치 실행(임계값 출처)")
    ap.add_argument("--target", type=Path, required=True, help="평가 위치의 같은 위치 실행(비교 기준)")
    args = ap.parse_args()

    cfg_x, W, cx = _load_run(args.cross)
    cfg_s, Ws, cs = _load_run(args.source)
    cfg_t, Wt, ct = _load_run(args.target)
    assert cfg_t["group"] == cfg_x["group"] and cfg_s["group"] == cfg_x.get("train_group", cfg_x["group"]), "실행 위치 조합이 맞지 않음"
    folds = [pd.read_parquet(r / "windows.parquet").fold.to_numpy() for r in (args.cross, args.target)]
    assert (folds[0] == folds[1]).all(), "평가 fold 가 다름"

    ix, ixs = build_index(W), build_index(Ws)
    w = boot_weights(len(ix.subjects))
    src, dst = cfg_x.get("train_group", cfg_x["group"]), cfg_x["group"]
    rows = []
    for n in NAMES:
        if n not in cx:
            continue
        a_s, a_t, a_x = (np.mean(c[n], 0) for c in (cs, ct, cx))   # 시드가 여러 개면 평균 점수
        thr_src = _thr(a_s, trigger(a_s, ixs), ixs)
        tr_t, tr_x = trigger(a_t, ix), trigger(a_x, ix)
        r_t = per_record(tr_t, _thr(a_t, tr_t, ix), ix)
        r_xr = per_record(tr_x, _thr(a_x, tr_x, ix), ix)
        r_xt = per_record(tr_x, thr_src, ix)
        (rec_t, fa_t), (_, fa_xr), (rec_xt, fa_xt) = (boot_stats(subject_totals(r, ix), w) for r in (r_t, r_xr, r_xt))
        s_t, s_xr, s_xt = (summarize(r, ix) for r in (r_t, r_xr, r_xt))
        rows.append({
            "후보": n,
            "같은 위치 FA/h": f"{s_t['fa_per_h']:.2f}",
            "교차·임계값 다시 FA/h": f"{s_xr['fa_per_h']:.2f}",
            "Δ vs 같은 위치 [95% CI]": "-" if n == "rule" else
                f"{np.nanmean(fa_xr - fa_t):+.2f} [{ci(fa_xr - fa_t)[0]:+.2f}, {ci(fa_xr - fa_t)[1]:+.2f}]",
            "옮긴 임계값": f"{thr_src:.3f}",
            "교차·임계값 옮김 recall": f"{s_xt['recall']:.3f} ({s_xt['n_detected']}/{s_xt['n_fall']})",
            "교차·임계값 옮김 FA/h": f"{s_xt['fa_per_h']:.2f}",
            "recall Δ vs 같은 위치 [95% CI]": "-" if n == "rule" else
                f"{np.nanmean(rec_xt - rec_t):+.3f} [{ci(rec_xt - rec_t)[0]:+.3f}, {ci(rec_xt - rec_t)[1]:+.3f}]",
        })
    T = pd.DataFrame(rows)
    L = [f"# 교차 위치: {src} 학습 → {dst} 평가", "",
         f"- 교차 실행 {args.cross.name}, 임계값 출처 {args.source.name}, 같은 위치 기준 {args.target.name}",
         f"- 평가: {dst} 낙상 {int(ix.is_fall.sum())}, 일상 {int((~ix.is_fall).sum())} 기록, 피험자 {len(ix.subjects)}명",
         f"- 같은 위치·교차(다시)는 recall {RECALL_OP:.0%} 에서 FA/h. 규칙 기준선은 학습이 없어 세 값이 같음",
         "- 신경망·RF+신경망은 시드 평균 점수. 신뢰구간: 평가 피험자 부트스트랩 95%, 짝지은 차이", "",
         "| " + " | ".join(T.columns) + " |", "|---" * len(T.columns) + "|",
         *("| " + " | ".join(map(str, r)) + " |" for r in T.itertuples(index=False))]
    (args.cross / "transfer.md").write_text("\n".join(L) + "\n")
    print("\n".join(L))


if __name__ == "__main__":
    main()
