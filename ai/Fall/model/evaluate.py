"""사건 단위 평가: 창 점수 → 경보 → 낙상 감지·오경보.

- 경보: 점수 ≥ 임계값인 창이 K_CONSEC 개 연속(창 간격이 정확히 hop 인 창끼리만 연속)
- 같은 기록에서 MERGE_S 안에 다시 울린 경보는 하나로 묶음 (서비스에서 같은 사건으로 갱신)
- 낙상 기록: [충격, 충격 + DETECT_AFTER_S] 안에서 경보가 나면 감지. 그 밖의 경보는 '낙상 기록 내 구간 밖 경보'
- 일상 기록: 모든 경보가 오경보. 오경보율은 유효 착용 시간 기준(FA/h)
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np
import pandas as pd

from .data import NOT_IN_WARD, Windows

K_CONSEC = 2
DETECT_AFTER_S = 3.5
MERGE_S = 5.0
N_BOOT = 2000


@dataclass
class EventIndex:
    """점수와 무관한 구조. 한 번만 만들고 여러 모델 점수에 재사용."""
    order: np.ndarray      # 창을 (기록, 시각) 순으로 정렬하는 인덱스
    rec: np.ndarray        # 정렬된 창의 기록 번호 (recs 행 번호)
    t: np.ndarray          # 정렬된 창의 끝 시각
    run_ok: np.ndarray     # 앞의 K_CONSEC-1 개 창과 끊김 없이 이어짐
    in_zone: np.ndarray    # 낙상 감지 구간 안의 창
    recs: pd.DataFrame     # 기록 표 (행 번호 = rec)
    is_fall: np.ndarray    # 기록별
    subj: np.ndarray       # 기록별 피험자 번호 (subjects 행 번호)
    subjects: np.ndarray


def build_index(W: Windows, mask: np.ndarray | None = None) -> EventIndex:
    """mask 로 일부 창(예: 한 데이터셋)만 평가할 수 있다. 기록 단위로 잘라야 한다."""
    idx = np.arange(len(W)) if mask is None else np.flatnonzero(mask)
    recs = W.recs.loc[np.unique(W.rec[idx])]
    code = pd.Index(recs.index).get_indexer(W.rec[idx])
    o = np.lexsort((W.t_end[idx], code))
    order, rec, t = idx[o], code[o], W.t_end[idx][o].astype(np.float64)

    hop = W.meta["hop_s"]
    step_ok = np.r_[False, (rec[1:] == rec[:-1]) & (np.abs(np.diff(t) - hop) < hop / 4)]
    run_ok = np.ones(len(t), bool)
    for j in range(K_CONSEC - 1):
        run_ok &= np.r_[np.zeros(j, bool), step_ok[: len(t) - j]]

    impact = recs.impact_s.to_numpy()[rec]
    in_zone = (t >= impact) & (t <= impact + DETECT_AFTER_S)   # NaN(일상 기록)은 False
    subjects, subj = np.unique(recs.subject.to_numpy(), return_inverse=True)
    return EventIndex(order, rec, t, run_ok, in_zone, recs, (recs.kind == "FALL").to_numpy(), subj, subjects)


def trigger(score: np.ndarray, ix: EventIndex) -> np.ndarray:
    """정렬된 창마다 '이 창에서 경보가 울리는 최소 임계값' = 최근 K_CONSEC 개 창 점수의 최솟값."""
    s = score[ix.order].astype(np.float64)
    trig = s.copy()
    for j in range(1, K_CONSEC):
        trig = np.minimum(trig, np.r_[np.full(j, -np.inf), s[:-j]])
    return np.where(ix.run_ok, trig, -np.inf)


def per_record(trig: np.ndarray, thr: float, ix: EventIndex) -> pd.DataFrame:
    """임계값 하나에서 기록별 결과: detected, latency_s, alarms(오경보 수)."""
    n = len(ix.recs)
    hit = np.flatnonzero(trig >= thr)
    r, t, z = ix.rec[hit], ix.t[hit], ix.in_zone[hit]
    new = np.r_[True, (r[1:] != r[:-1]) | (np.diff(t) > MERGE_S)] if len(hit) else np.zeros(0, bool)
    gid = np.cumsum(new) - 1
    g_rec = r[new]
    g_zone = np.zeros(len(g_rec), bool)
    np.logical_or.at(g_zone, gid, z)

    detected = np.zeros(n, bool)
    detected[g_rec[g_zone]] = True
    alarms = np.bincount(g_rec[~g_zone], minlength=n)   # 일상 기록: 오경보, 낙상 기록: 구간 밖 경보
    latency = np.full(n, np.nan)
    first = np.unique(r[z], return_index=True)
    latency[first[0]] = t[z][first[1]] - ix.recs.impact_s.to_numpy()[first[0]]
    return pd.DataFrame({"detected": detected, "alarms": alarms, "latency_s": latency}, index=ix.recs.index)


def zone_max(trig: np.ndarray, ix: EventIndex) -> np.ndarray:
    """낙상 기록별 감지 구간 안 trigger 최댓값. 임계값이 이 값 이하이면 감지."""
    out = np.full(len(ix.recs), -np.inf)
    np.maximum.at(out, ix.rec[ix.in_zone], trig[ix.in_zone])
    return out[ix.is_fall]


def threshold_for_recall(trig: np.ndarray, ix: EventIndex, recall: float) -> float:
    """recall 하한을 만족하는 가장 높은 임계값 (= 그중 오경보가 가장 적은 값)."""
    zm = np.sort(zone_max(trig, ix))[::-1]
    need = int(np.ceil(recall * len(zm)))
    return float(zm[need - 1]) if need > 0 else np.inf


def summarize(res: pd.DataFrame, ix: EventIndex) -> dict:
    recs = ix.recs
    fall, adl = ix.is_fall, ~ix.is_fall
    ward = adl & ~recs.activity.isin(NOT_IN_WARD).to_numpy()
    lat = res.latency_s[fall & res.detected.to_numpy()]
    hours, hours_w = recs.hours[adl].sum(), recs.hours[ward].sum()
    out = {
        "n_fall": int(fall.sum()), "n_detected": int(res.detected[fall].sum()),
        "recall": float(res.detected[fall].mean()),
        "fa": int(res.alarms[adl].sum()), "adl_hours": float(hours),
        "fa_per_h": float(res.alarms[adl].sum() / hours),
        "fa_recs": int((res.alarms[adl] > 0).sum()), "n_adl": int(adl.sum()),
        "fa_per_h_ward": float(res.alarms[ward].sum() / hours_w),
        "fa_recs_ward": int((res.alarms[ward] > 0).sum()), "n_adl_ward": int(ward.sum()),
        "latency_med_s": float(lat.median()) if len(lat) else np.nan,
        "latency_max_s": float(lat.max()) if len(lat) else np.nan,
        "fall_out_of_zone_alarms": int(res.alarms[fall].sum()),
    }
    ft = recs.fall_type[fall]
    out["recall_by_type"] = {k: f"{int(v.sum())}/{len(v)}" for k, v in res.detected[fall].groupby(ft)}
    fa_act = res.alarms[adl].groupby(recs.activity[adl]).agg(["sum", "count", lambda a: int((a > 0).sum())])
    fa_act.columns = ["alarms", "records", "records_with_alarm"]
    out["fa_by_activity"] = {k: v for k, v in fa_act.query("alarms > 0").astype(int).to_dict("index").items()}
    return out


def subject_totals(res: pd.DataFrame, ix: EventIndex) -> np.ndarray:
    """[피험자, 4]: 감지 수, 낙상 수, 오경보 수, 일상 시간. 피험자 부트스트랩의 재료."""
    S = len(ix.subjects)
    det = np.bincount(ix.subj, (res.detected.to_numpy() & ix.is_fall).astype(float), S)
    nf = np.bincount(ix.subj, ix.is_fall.astype(float), S)
    fa = np.bincount(ix.subj, np.where(ix.is_fall, 0, res.alarms.to_numpy()), S)
    hrs = np.bincount(ix.subj, np.where(ix.is_fall, 0, ix.recs.hours.to_numpy()), S)
    return np.stack([det, nf, fa, hrs], 1)


def boot_weights(n_subjects: int, n_boot: int = N_BOOT, seed: int = 0) -> np.ndarray:
    """피험자를 복원 추출한 횟수 [n_boot, S]. 같은 가중치를 모든 모델에 써서 짝지은 비교가 되게 한다."""
    rng = np.random.default_rng(seed)
    return rng.multinomial(n_subjects, np.full(n_subjects, 1 / n_subjects), size=n_boot)


def boot_stats(tot: np.ndarray, w: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """부트스트랩 표본별 (recall, FA/h)."""
    s = w @ tot
    with np.errstate(invalid="ignore", divide="ignore"):
        return s[:, 0] / s[:, 1], s[:, 2] / s[:, 3]


def ci(a: np.ndarray, level: float = 0.95) -> list[float]:
    a = a[np.isfinite(a)]
    lo, hi = np.quantile(a, [(1 - level) / 2, (1 + level) / 2])
    return [float(lo), float(hi)]


def curve(trig: np.ndarray, ix: EventIndex, thresholds: np.ndarray) -> pd.DataFrame:
    """임계값별 recall·FA/h. 운영점이 정해지기 전 후보 비교용."""
    adl = ~ix.is_fall
    ward = adl & ~ix.recs.activity.isin(NOT_IN_WARD).to_numpy()
    hours, hours_w = ix.recs.hours.to_numpy()[adl].sum(), ix.recs.hours.to_numpy()[ward].sum()
    rows = []
    for thr in thresholds:
        r = per_record(trig, thr, ix)
        det, al = r.detected.to_numpy(), r.alarms.to_numpy()
        rows.append((thr, det[ix.is_fall].mean(), al[adl].sum() / hours, al[ward].sum() / hours_w,
                     int((al[adl] > 0).sum())))
    return pd.DataFrame(rows, columns=["threshold", "recall", "fa_per_h", "fa_per_h_ward", "fa_recs"])
