"""수집 세션을 백엔드처럼 잘라 AI 서버에 보내고, 경보를 라벨과 비교한다(로컬 확인용).

    uv run python -m serve.replay ../../ai/Fall/data/Our_DataSet/raw/P02_S01 --url http://127.0.0.1:8000

- 부팅 구간마다 0.2초(10샘플)마다 최근 창(50Hz, --window 초)을 FD-02 형식으로 보냄
- 경보: 점수 ≥ 임계값(응답값)인 창 2개 연속. 5초 안 재경보는 한 건(backend 기본값과 같음)
- 감지: 경보 시각이 충격 ~ 충격 + 3.5초 안
"""

from __future__ import annotations

import argparse
import json
import time
import urllib.request
from pathlib import Path

import pandas as pd

HOP, CONSEC, MERGE_S, DETECT_AFTER_S = 10, 2, 5.0, 3.5


def post(url: str, body: dict) -> dict:
    req = urllib.request.Request(f"{url}/v1/score", data=json.dumps(body).encode(),
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=5) as r:
        return json.loads(r.read())


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("session", type=Path)
    ap.add_argument("--url", default="http://127.0.0.1:8000")
    ap.add_argument("--window", type=float, default=5.0)
    ap.add_argument("--placement", default="chest_left")
    args = ap.parse_args()
    acc = pd.read_csv(args.session / "accel.csv", dtype={"boot_id": str})
    lab = pd.read_csv(args.session / "labels.csv", dtype={"boot_id": str})
    n = round(args.window * 50)

    trig, n_req, t0 = [], 0, time.time()   # 경보 상태인 창 (boot, 창 끝 tMs, 점수)
    for boot, g in acc.groupby("boot_id", sort=False):
        g = g.sort_values("seq")
        run = 0
        for e in range(n, len(g) + 1, HOP):
            w = g.iloc[e - n:e]
            body = {"tagId": "replay", "bootId": boot, "placement": args.placement, "rangeG": 8,
                    "samples": [{"seq": int(r.seq), "tMs": int(r.sample_time_ms), "ax": r.ax_g, "ay": r.ay_g,
                                 "az": r.az_g} for r in w.itertuples()]}
            res = post(args.url, body)
            n_req += 1
            run = run + 1 if res["score"] >= res["threshold"] else 0
            if run >= CONSEC:
                trig.append((boot, res["windowEndTMs"], res["score"]))
    dt = time.time() - t0
    print(f"요청 {n_req}개, {dt:.1f}s (요청당 {dt / max(n_req, 1) * 1000:.1f}ms), 모델 {res['modelVersion']}, 임계값 {res['threshold']}")

    # 같은 부팅에서 5초 안에 이어지는 경보 창은 한 건(백엔드는 기존 경보를 갱신)
    alarms = []                            # [(boot, [창 끝 tMs …], 최고 점수)]
    for b, t, sc in trig:
        if alarms and alarms[-1][0] == b and (t - alarms[-1][1][-1]) / 1000 <= MERGE_S:
            alarms[-1][1].append(t)
            alarms[-1][2] = max(alarms[-1][2], sc)
        else:
            alarms.append([b, [t], sc])

    falls = lab[lab.label == "FALL_LIKE"]
    used, detected = set(), 0
    for f in falls.itertuples():
        hit = [i for i, (b, ts, _) in enumerate(alarms)
               if b == f.boot_id and any(f.impact_ms <= t <= f.impact_ms + DETECT_AFTER_S * 1000 for t in ts)]
        used.update(hit)
        detected += bool(hit)
        first = min((t for i in hit for t in alarms[i][1] if t >= f.impact_ms), default=None)
        print(f"{f.recording_id}: {'감지' if hit else '놓침'}"
              + (f" (충격 후 {(first - f.impact_ms) / 1000:.2f}s)" if hit else ""))
    others = [a for i, a in enumerate(alarms) if i not in used]
    print(f"낙상 {len(falls)}건 중 감지 {detected}건, 구간 밖 경보 {len(others)}건")
    for b, ts, sc in others:
        print(f"  구간 밖 경보: boot {b} tMs {ts[0]}~{ts[-1]} 최고 점수 {sc:.3f}")


if __name__ == "__main__":
    main()
