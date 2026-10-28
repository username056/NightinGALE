"""실행 폴더의 OOF 점수 → 사건 단위 지표 리포트.

    uv run python -m model.report runs/<실행 폴더>

출력: report.md, metrics.json, curves.csv
- 주 지표: recall 95% 운영점의 FA/h (같은 recall 에서 오경보 비교)
- 보조: 임계값 0.85 고정, 규칙 기준선과 같은 오경보 수준의 recall, 데이터셋·낙상 종류·활동별, 지연
- 신뢰구간: 피험자 단위 부트스트랩. 모든 후보에 같은 표본을 써서 짝지은 차이를 계산
- 시드가 여러 개인 후보: 시드 평균(괄호 안 최소–최대). 신뢰구간은 시드 평균 지표의 구간
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

import numpy as np
import pandas as pd
from sklearn.metrics import average_precision_score

from .data import load
from .evaluate import (boot_stats, boot_weights, build_index, ci, curve, per_record, subject_totals,
                       summarize, threshold_for_recall, trigger)

RECALL_OP = 0.95
FIXED_THR = 0.85
THRESHOLDS = np.unique(np.r_[np.linspace(0.01, 0.99, 99), 0.995, 0.999])
REFERENCE = "rf"


def candidates(scores: pd.DataFrame) -> dict[str, list[np.ndarray]]:
    """단일 모델(시드별) + 앙상블(시드 평균, RF+신경망 평균)."""
    groups: dict[str, list[np.ndarray]] = {}
    for c in scores.columns:
        m = re.fullmatch(r"(.+)_s\d+", c)
        groups.setdefault(m.group(1) if m else c, []).append(scores[c].to_numpy())
    cands = dict(groups)
    for nn in ("cnn", "tcn"):
        if len(groups.get(nn, [])) > 1:
            cands[f"{nn}_seedavg"] = [np.mean(groups[nn], 0)]
        if nn in groups and "rf" in groups:
            cands[f"rf+{nn}"] = [(groups["rf"][0] + s) / 2 for s in groups[nn]]
    return cands


def _binary(a: np.ndarray) -> bool:
    return np.isin(np.unique(a), [0.0, 1.0]).all()


def _eval_one(a, ix, w, W, rule_fa):
    tr = trigger(a, ix)
    thr95 = 0.5 if _binary(a) else threshold_for_recall(tr, ix, RECALL_OP)
    r95 = per_record(tr, thr95, ix)
    out = {"thr95": thr95, "op95": summarize(r95, ix), "fixed": summarize(per_record(tr, FIXED_THR, ix), ix)}
    out["boot95"] = boot_stats(subject_totals(r95, ix), w)
    cur = curve(tr, ix, THRESHOLDS) if not _binary(a) else None
    out["curve"] = cur
    if rule_fa is not None and cur is not None:
        ok = cur[cur.fa_per_h <= rule_fa]
        thr = ok.loc[ok.recall.idxmax(), "threshold"] if len(ok) else np.inf
        r = per_record(tr, thr, ix)
        out["at_rule"] = {"threshold": float(thr), **summarize(r, ix)}
        out["boot_rule"] = boot_stats(subject_totals(r, ix), w)
    m = W.y >= 0
    out["auprc"] = float(average_precision_score(W.y[m], a[m])) if not _binary(a) else np.nan
    out["by_dataset"] = {}
    for ds in np.unique(W.dataset):
        ixd = build_index(W, W.dataset == ds)
        out["by_dataset"][ds] = summarize(per_record(trigger(a, ixd), thr95, ixd), ixd)
    return out


def _fmt(vals, f="{:.2f}"):
    vals = [v for v in vals if v is not None and np.isfinite(v)]
    if not vals:
        return "-"
    if len(vals) == 1:
        return f.format(vals[0])
    return f"{f.format(np.mean(vals))} ({f.format(min(vals))}–{f.format(max(vals))})"


def _ci_txt(lo_hi, f="{:.2f}"):
    return f"[{f.format(lo_hi[0])}, {f.format(lo_hi[1])}]"


def run(run_dir: Path) -> dict:
    run_dir = Path(run_dir)
    cfg = json.loads((run_dir / "config.json").read_text())
    W = load(cfg["group"])
    win = pd.read_parquet(run_dir / "windows.parquet")
    assert (win.rec_id.to_numpy() == W.rec).all(), "전처리 출력이 실행 당시와 다름"
    scores = pd.read_parquet(run_dir / "scores.parquet")
    ix = build_index(W)
    w = boot_weights(len(ix.subjects))
    cands = candidates(scores)

    res: dict[str, list[dict]] = {}
    rule_fa = None
    if "rule" in cands:
        res["rule"] = [_eval_one(cands["rule"][0], ix, w, W, None)]
        rule_fa = res["rule"][0]["op95"]["fa_per_h"]
    for name, arrs in cands.items():
        if name != "rule":
            res[name] = [_eval_one(a, ix, w, W, rule_fa) for a in arrs]

    def seedmean_boot(name, key):
        return np.mean([r[key][1] for r in res[name]], 0), np.mean([r[key][0] for r in res[name]], 0)

    L = [f"# 실행 리포트: {run_dir.name}", "",
         f"- 입력: {cfg['group']}, 피험자 단위 {cfg['folds']}-fold, git {cfg['git']}",
         f"- 낙상 기록 {int(ix.is_fall.sum())}개, 일상 기록 {int((~ix.is_fall).sum())}개 "
         f"({ix.recs.hours[~ix.is_fall].sum():.2f}시간), 피험자 {len(ix.subjects)}명",
         f"- 경보: 연속 2창, 같은 기록 {5}초 안 재경보는 하나로 묶음. 감지 구간: 충격 ~ 충격+3.5초",
         "- 시드가 여러 개인 후보: 시드 평균 (최소–최대). 신뢰구간: 피험자 부트스트랩 95%", ""]

    # 1. 주 지표
    L += [f"## 1. 같은 recall({RECALL_OP:.0%})에서 오경보", "",
          "| 후보 | 임계값 | recall | FA/h [95% CI] | FA/h 병동 동작만 | 경보 울린 일상 기록 | 지연 중앙/최대(s) | 낙상 기록 구간 밖 경보 | ΔFA/h vs RF [95% CI] |",
          "|---|---|---|---|---|---|---|---|---|"]
    ref_fa = seedmean_boot(REFERENCE, "boot95")[0] if REFERENCE in res else None
    for name, rs in res.items():
        o = [r["op95"] for r in rs]
        fa_b = seedmean_boot(name, "boot95")[0]
        d = "-"   # 규칙 기준선은 recall 이 달라 비교하지 않음
        if ref_fa is not None and name not in (REFERENCE, "rule"):
            d = f"{np.nanmean(fa_b - ref_fa):+.2f} {_ci_txt(ci(fa_b - ref_fa))}"
        L.append(f"| {name} | {_fmt([r['thr95'] for r in rs], '{:.3f}')} | {_fmt([x['recall'] for x in o], '{:.3f}')} | "
                 f"{_fmt([x['fa_per_h'] for x in o])} {_ci_txt(ci(fa_b))} | {_fmt([x['fa_per_h_ward'] for x in o])} | "
                 f"{_fmt([x['fa_recs'] for x in o], '{:.0f}')}/{o[0]['n_adl']} | "
                 f"{_fmt([x['latency_med_s'] for x in o], '{:.1f}')} / {_fmt([x['latency_max_s'] for x in o], '{:.1f}')} | "
                 f"{_fmt([x['fall_out_of_zone_alarms'] for x in o], '{:.0f}')} | {d} |")
    L += ["", "- 규칙 기준선은 점수가 0/1 이라 recall 을 맞출 수 없어 자기 운영점 그대로 표시", ""]

    # 2. 임계값 고정
    L += [f"## 2. 임계값 {FIXED_THR} 고정", "", "| 후보 | recall | 감지/낙상 | FA/h | 경보 울린 일상 기록 |", "|---|---|---|---|---|"]
    for name, rs in res.items():
        o = [r["fixed"] for r in rs]
        L.append(f"| {name} | {_fmt([x['recall'] for x in o], '{:.3f}')} | {_fmt([x['n_detected'] for x in o], '{:.0f}')}/{o[0]['n_fall']} | "
                 f"{_fmt([x['fa_per_h'] for x in o])} | {_fmt([x['fa_recs'] for x in o], '{:.0f}')}/{o[0]['n_adl']} |")
    L.append("")

    # 3. 규칙 기준선 대비 (Q1)
    if rule_fa is not None:
        rr = res["rule"][0]["op95"]
        rule_rec_b = res["rule"][0]["boot95"][0]
        L += [f"## 3. 규칙 기준선과 같은 오경보 수준(FA/h ≤ {rule_fa:.2f})에서 recall", "",
              f"- 규칙 기준선: recall {rr['recall']:.3f} ({rr['n_detected']}/{rr['n_fall']}), FA/h {rule_fa:.2f}", "",
              "| 후보 | recall | Δrecall vs 규칙 [95% CI] |", "|---|---|---|"]
        for name, rs in res.items():
            if name == "rule" or "at_rule" not in rs[0]:
                continue
            rb = np.mean([r["boot_rule"][0] for r in rs], 0)
            L.append(f"| {name} | {_fmt([r['at_rule']['recall'] for r in rs], '{:.3f}')} | "
                     f"{np.nanmean(rb - rule_rec_b):+.3f} {_ci_txt(ci(rb - rule_rec_b), '{:+.3f}')} |")
        L.append("")

    # 4. 데이터셋별
    L += ["## 4. 데이터셋별 (1번 표의 임계값)", "", "| 후보 | " + " | ".join(
        f"{ds} recall | {ds} FA/h" for ds in np.unique(W.dataset)) + " |", "|---" * (1 + 2 * len(np.unique(W.dataset))) + "|"]
    for name, rs in res.items():
        cells = []
        for ds in np.unique(W.dataset):
            o = [r["by_dataset"][ds] for r in rs]
            cells += [_fmt([x["recall"] for x in o], "{:.3f}"), _fmt([x["fa_per_h"] for x in o])]
        L.append(f"| {name} | " + " | ".join(cells) + " |")
    L.append("")

    # 5. 낙상 종류별 (첫 시드)
    types = sorted({t for rs in res.values() for t in rs[0]["op95"]["recall_by_type"]})
    L += ["## 5. 낙상 종류별 감지 (1번 표의 임계값, 첫 시드)", "", "| 후보 | " + " | ".join(types) + " |",
          "|---" * (1 + len(types)) + "|"]
    for name, rs in res.items():
        L.append(f"| {name} | " + " | ".join(rs[0]["op95"]["recall_by_type"].get(t, "-") for t in types) + " |")
    L += ["", "- standing: 서 있다 넘어짐(HAR-UP 1~4, UMAFall 3종), sitting_down: 앉다가 넘어짐(HAR-UP 5)", ""]

    # 6. 활동별 오경보
    L += ["## 6. 활동별 오경보 (1번 표의 임계값, 첫 시드, 경보 수 / 경보 울린 기록 / 기록)", ""]
    acts = sorted({a for rs in res.values() for a in rs[0]["op95"]["fa_by_activity"]})
    L += ["| 활동 | " + " | ".join(res) + " |", "|---" * (1 + len(res)) + "|"]
    n_rec = ix.recs[~ix.is_fall].activity.value_counts()
    for a in acts:
        cells = []
        for rs in res.values():
            v = rs[0]["op95"]["fa_by_activity"].get(a)
            cells.append(f"{v['alarms']}/{v['records_with_alarm']}" if v else "0")
        L.append(f"| {a} ({n_rec.get(a, 0)}) | " + " | ".join(cells) + " |")
    L.append("")

    # 7. 진단
    L += ["## 7. 진단: 창 단위 AUPRC (학습이 되는지 확인용, 선택에 쓰지 않음)", "", "| 후보 | AUPRC |", "|---|---|"]
    for name, rs in res.items():
        L.append(f"| {name} | {_fmt([r['auprc'] for r in rs], '{:.3f}')} |")
    (run_dir / "report.md").write_text("\n".join(L) + "\n")

    curves = [r["curve"].assign(model=name, seed=i) for name, rs in res.items()
              for i, r in enumerate(rs) if r["curve"] is not None]
    if curves:
        pd.concat(curves).to_csv(run_dir / "curves.csv", index=False)
    metrics = {name: [{k: v for k, v in r.items() if k not in ("curve", "boot95", "boot_rule")} for r in rs]
               for name, rs in res.items()}
    (run_dir / "metrics.json").write_text(json.dumps(metrics, indent=1, ensure_ascii=False, default=float))
    print("\n".join(L))
    return metrics


if __name__ == "__main__":
    run(Path(sys.argv[1]))
