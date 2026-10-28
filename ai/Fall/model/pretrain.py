"""공개 데이터 전체로 후보 모델을 학습해 저장. 2단계(우리 데이터에 그대로 적용)와 조건 C(파인튜닝)의 출발점.

    uv run python -m model.pretrain --cv-run runs/<조건 A 실행>
    uv run python -m model.pretrain --cv-run runs/<조건 A 실행> --models rf,cnn --seeds 1

- 학습 데이터: 무시 창을 뺀 전체 창(피험자 구분 없음)
- 신경망 에폭: 조건 A 교차검증의 fold·시드별 최적 에폭 중앙값. 전체로 학습하면 조기 종료용 검증이 없기 때문
- 참고 임계값: 조건 A OOF 에서 recall 95% 로 정한 값. 우리 데이터에서는 다시 정해야 함(교차 위치 실험 결과)

출력: runs/<날짜-시각>_pretrain_<위치>/
    manifest.json        데이터·특징 설정, 에폭, 참고 임계값, 라이브러리 버전, 파일 해시
    rule.joblib, rf.joblib, minirocket.joblib, cnn_s0.pt, …, tcn_s2.pt
"""

from __future__ import annotations

import argparse
import hashlib
import json
import platform
import time
from datetime import datetime
from importlib.metadata import version
from pathlib import Path

import joblib
import numpy as np
import pandas as pd

from .__main__ import RUNS, git_commit
from .data import load
from .evaluate import build_index, threshold_for_recall, trigger
from .features import FEATURE_NAMES, FREEFALL_G, GRAV_N
from .models import SEEDED, make
from .report import RECALL_OP, candidates


def cv_epochs(cv_run: Path) -> dict[str, int]:
    """조건 A 학습 로그에서 모델별 최적 에폭(1부터 셈)의 중앙값."""
    log = pd.read_csv(cv_run / "train_log.csv")
    best = log.loc[log.groupby(["model", "fold"]).val_loss.idxmin()]
    arch = best.model.str.rsplit("_s", n=1).str[0]
    return {a: int(round(float(np.median(g.epoch + 1)))) for a, g in best.groupby(arch)}


def reference_thresholds(cv_run: Path, W) -> dict[str, float]:
    """조건 A OOF 점수의 recall 95% 임계값. 시드가 있는 모델은 시드 평균 점수 기준."""
    ix = build_index(W)
    out = {}
    for name, arrs in candidates(pd.read_parquet(cv_run / "scores.parquet")).items():
        a = np.mean(arrs, 0)
        out[name] = 0.5 if np.isin(np.unique(a), [0.0, 1.0]).all() else threshold_for_recall(trigger(a, ix), ix, RECALL_OP)
    return out


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--cv-run", type=Path, required=True, help="에폭·참고 임계값을 가져올 조건 A 실행")
    ap.add_argument("--models", default="rule,rf,minirocket,cnn,tcn")
    ap.add_argument("--seeds", type=int, default=3)
    args = ap.parse_args()

    cv_cfg = json.loads((args.cv_run / "config.json").read_text())
    group = cv_cfg["group"]
    assert cv_cfg.get("train_group", group) == group, "교차 위치 실행이 아닌 같은 위치 실행을 지정"
    W = load(group)
    assert (pd.read_parquet(args.cv_run / "windows.parquet").rec_id.to_numpy() == W.rec).all(), \
        "전처리 출력이 조건 A 실행 당시와 다름"
    epochs = cv_epochs(args.cv_run)
    ref_thr = reference_thresholds(args.cv_run, W)

    out = RUNS / f"{datetime.now():%Y%m%d-%H%M}_pretrain_{group}"
    out.mkdir(parents=True)
    tr = W.y >= 0
    files = {}
    print(f"[저장 폴더] {out}\n학습 창 {int(tr.sum())}개 (양성 {int((W.y == 1).sum())}), 신경망 에폭 {epochs}", flush=True)
    for name in args.models.split(","):
        for seed in (range(args.seeds) if name in SEEDED else [0]):
            key, t0 = (f"{name}_s{seed}" if name in SEEDED else name), time.time()
            if name in SEEDED:
                m = make(name, seed)
                m.fixed_epochs = epochs[name]
                m.fit(W.X[tr], W.y[tr], W.subject[tr])
                path = out / f"{key}.pt"
                m.save(path)
            else:
                m = make(name, seed).fit(W.X[tr], W.y[tr], W.subject[tr])
                path = out / f"{key}.joblib"
                joblib.dump(m, path)
            files[key] = {"file": path.name, "sha256": sha256(path), "bytes": path.stat().st_size,
                          "elapsed_s": round(time.time() - t0, 1)}
            print(f"{key}: 저장 {path.name} ({path.stat().st_size / 1e6:.2f}MB, {time.time() - t0:.0f}s)", flush=True)

    manifest = {
        "created": datetime.now().isoformat(timespec="seconds"),
        "git": git_commit(),
        "group": group,
        "cv_run": args.cv_run.name,
        "train": {"windows": int(tr.sum()), "positive": int((W.y == 1).sum()), "recordings": len(W.recs),
                  "subjects": int(W.recs.subject.nunique()), "datasets": sorted(np.unique(W.dataset).tolist())},
        "data": W.meta,
        "features": {"names": FEATURE_NAMES, "gravity_samples": GRAV_N, "freefall_g": FREEFALL_G,
                     "channels": ["mag", "vertical", "horizontal"]},
        "nn_epochs": epochs,
        "reference_threshold_recall95": ref_thr,
        "reference_threshold_note": "공개 데이터 OOF 기준. 환자복 데이터에서는 다시 정해야 함",
        "versions": {p: version(p) for p in ("numpy", "scikit-learn", "aeon", "torch")} | {"python": platform.python_version()},
        "models": files,
    }
    (out / "manifest.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False, default=float))
    print(f"[완료] {out / 'manifest.json'}")


def load_pretrained(path: Path, device: str = "cuda") -> tuple[dict, dict]:
    """저장 폴더 → (manifest, {모델 키: 모델}). 파일 해시를 확인한다."""
    from .models.nn import NNModel
    manifest = json.loads((path / "manifest.json").read_text())
    models = {}
    for key, info in manifest["models"].items():
        f = path / info["file"]
        assert sha256(f) == info["sha256"], f"파일이 바뀜: {f.name}"
        models[key] = NNModel.load(f, device) if f.suffix == ".pt" else joblib.load(f)
    return manifest, models


if __name__ == "__main__":
    main()
