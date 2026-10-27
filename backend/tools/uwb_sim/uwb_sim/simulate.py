"""경로 하나를 시뮬레이션해 측정값(ranges.csv)·정답(truth.csv)·재현 정보(meta.json)·그림(plot.svg)을 남긴다.

사용(uwb_sim 폴더에서):
    python -m uwb_sim.simulate --path paths/room-to-exit.json --seed 1 --out ../../../data/sim/room-to-exit-seed1
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import random
import statistics
from collections.abc import Sequence
from dataclasses import dataclass
from pathlib import Path

from .model import Layout, load_layout, true_distance
from .noise import LosNoise, NlosNoise, check_wall_kinds, load_los_noise, load_nlos_noise, measure
from .path import DEFAULT_FRONT_HALF_ANGLE_DEG, Pose, WalkPath, load_path, obstacles_at, pose_at, poses
from .plot import render_run_svg
from .timing import Outage, Timing, check_timing, ideal_timing, latency_ms, load_timing, local_clock_ms, parse_outage

ROOT = Path(__file__).resolve().parents[1]
SCHEMA_VERSION = 1
RAW_FAIL = 0xFFFF  # 보드가 실패 때 주는 distance 값(계획서 4.4)
DELIVERED, DROPPED, OUTAGE = "delivered", "dropped", "outage"

# 계획서 6.1 「측정 입력」 제안 계약의 필드 이름을 따른다
RANGE_FIELDS = [
    "schema_version", "producer_id", "boot_id", "session_id", "sequence", "target_id", "target_kind",
    "anchor_id", "measured_monotonic_ms", "received_at_ms", "distance_m", "status", "raw_distance_cm",
    "config_version",
]
TRUTH_FIELDS = [
    "anchor_id", "sequence", "t_ms", "x_m", "y_m", "zone_id", "heading_deg", "moving",
    "true_distance_m", "obstacles", "delivery",
]


@dataclass(frozen=True)
class SimResult:
    run_id: str
    poses: list[Pose]  # 측정 주기 간격의 정답 위치(경로 그림용)
    ranges: list[dict]  # 서버 도착(received_at_ms) 순서. 유실·단절된 측정은 없다
    truth: list[dict]  # 모든 측정 시도, 측정(t_ms) 순서. ranges와는 anchor_id + sequence로 맞춘다
    outages: tuple[Outage, ...]
    meta: dict


def simulate(
    layout: Layout,
    walk: WalkPath,
    los: LosNoise,
    nlos: NlosNoise,
    seed: int,
    front_half_angle_deg: float = DEFAULT_FRONT_HALF_ANGLE_DEG,
    timing: Timing | None = None,
    outages: Sequence[Outage] = (),
) -> SimResult:
    """timing을 주지 않으면 ideal_timing(): 모든 앵커가 같은 순간에 재고 지연·유실이 없다."""
    target = layout.target(walk.target_id)
    timing = timing or ideal_timing(layout)
    check_wall_kinds(layout, nlos)
    check_timing(timing, layout, target.interval_ms, outages)
    # 오차와 타이밍의 난수를 나눠, 타이밍 설정을 바꿔도 같은 측정 순서면 거리 오차가 같게 한다
    noise_rng = random.Random(seed)
    timing_rng = random.Random(f"timing-{seed}")
    run_id = f"sim-{walk.path_id}-seed{seed}"
    end_ms = math.floor(walk.duration_ms())

    attempts = sorted(
        (t, k, a)
        for k, a in enumerate(layout.anchors)
        for t in range(timing.anchors[a.id].phase_ms, end_ms + 1, target.interval_ms)
    )
    sequence = {a.id: 0 for a in layout.anchors}
    ranges, truth = [], []
    for t, _, a in attempts:
        at = timing.anchors[a.id]
        pose = pose_at(layout, walk, t)
        obstacles = obstacles_at(layout, pose, a, front_half_angle_deg)
        d = true_distance(a, pose.x, pose.y, target.z)
        m = measure(d, los.boards[a.board], obstacles, nlos, noise_rng)
        dropped = timing_rng.random() < at.drop_rate
        latency = latency_ms(at, timing_rng)
        if any(o.anchor_id == a.id and o.covers(t) for o in outages):
            delivery = OUTAGE
        else:
            delivery = DROPPED if dropped else DELIVERED
        seq = sequence[a.id]
        sequence[a.id] += 1

        truth.append({
            "anchor_id": a.id,
            "sequence": seq,
            "t_ms": t,
            "x_m": f"{pose.x:.3f}",
            "y_m": f"{pose.y:.3f}",
            "zone_id": pose.zone_id or "",
            "heading_deg": f"{pose.heading_deg:.1f}",
            "moving": int(pose.moving),
            "true_distance_m": f"{d:.4f}",
            "obstacles": ";".join(obstacles),
            "delivery": delivery,
        })
        if delivery != DELIVERED:
            continue
        ranges.append({
            "schema_version": SCHEMA_VERSION,
            "producer_id": f"anchor-{a.id}",
            "boot_id": f"{run_id}-{a.id}",
            "session_id": a.session_id,
            "sequence": seq,
            "target_id": target.target_id,
            "target_kind": target.target_kind,
            "anchor_id": a.id,
            "measured_monotonic_ms": local_clock_ms(t, at),
            "received_at_ms": t + latency,
            "distance_m": "" if m is None else f"{m:.2f}",
            "status": "fail" if m is None else "ok",
            "raw_distance_cm": RAW_FAIL if m is None else round(m * 100),
            "config_version": layout.config_version,
        })
    ranges.sort(key=lambda r: r["received_at_ms"])  # 같은 시각이면 측정 순서 유지

    pose_list = list(poses(layout, walk))
    meta = {
        "run_id": run_id,
        "seed": seed,
        "path_id": walk.path_id,
        "layout": layout.config_version,
        "los_noise": los.config_version,
        "nlos_noise": nlos.config_version,
        "timing": timing.config_version,
        "outages": [str(o) for o in outages],
        "target_id": target.target_id,
        "interval_ms": target.interval_ms,
        "front_half_angle_deg": front_half_angle_deg,
        "duration_ms": round(walk.duration_ms()),
        "poses": len(pose_list),
        "attempts": len(truth),
        "rows": len(ranges),
        "anchors": {a.id: _anchor_stats(a.id, ranges, truth) for a in layout.anchors},
    }
    return SimResult(run_id, pose_list, ranges, truth, tuple(outages), meta)


def _anchor_stats(anchor_id: str, ranges: list[dict], truth: list[dict]) -> dict:
    tries = [t for t in truth if t["anchor_id"] == anchor_id]
    by_seq = {r["sequence"]: r for r in ranges if r["anchor_id"] == anchor_id}
    delivered = [(by_seq[t["sequence"]], t) for t in tries if t["delivery"] == DELIVERED]
    ok = [(r, t) for r, t in delivered if r["status"] == "ok"]

    def mean_error(obstructed: bool) -> float | None:
        errs = [float(r["distance_m"]) - float(t["true_distance_m"]) for r, t in ok if bool(t["obstacles"]) == obstructed]
        return round(statistics.fmean(errs), 4) if errs else None

    fails = sum(r["status"] == "fail" for r, _ in delivered)
    return {
        "attempts": len(tries),
        "delivered": len(delivered),
        "dropped": sum(t["delivery"] == DROPPED for t in tries),
        "outage": sum(t["delivery"] == OUTAGE for t in tries),
        "fail_rate": round(fails / len(delivered), 4) if delivered else None,  # 전달된 측정 중 명시적 실패
        "obstructed_rate": round(sum(bool(t["obstacles"]) for t in tries) / len(tries), 4),
        "mean_error_los_m": mean_error(False),
        "mean_error_obstructed_m": mean_error(True),
    }


def write_outputs(result: SimResult, layout: Layout, out_dir: str | Path) -> None:
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    for name, fields, rows in (("ranges.csv", RANGE_FIELDS, result.ranges), ("truth.csv", TRUTH_FIELDS, result.truth)):
        with open(out / name, "w", encoding="utf-8", newline="") as f:
            writer = csv.DictWriter(f, fieldnames=fields, lineterminator="\n")
            writer.writeheader()
            writer.writerows(rows)
    (out / "meta.json").write_text(json.dumps(result.meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (out / "plot.svg").write_text(render_run_svg(layout, result), encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(description="UWB 거리 측정 시뮬레이션")
    parser.add_argument("--path", required=True, help="경로 파일 (paths/*.json)")
    parser.add_argument("--out", required=True, help="출력 폴더")
    parser.add_argument("--seed", type=int, default=1)
    parser.add_argument("--layout", default=ROOT / "layouts" / "sim-layout-01.json")
    parser.add_argument("--los", default=ROOT / "noise" / "los-default.json")
    parser.add_argument("--nlos", default=ROOT / "noise" / "nlos-default.json")
    parser.add_argument("--timing", default=ROOT / "timing" / "default.json")
    parser.add_argument("--outage", type=parse_outage, action="append", default=[], help="앵커:시작ms-끝ms, 여러 번 가능")
    parser.add_argument("--front-half-angle", type=float, default=DEFAULT_FRONT_HALF_ANGLE_DEG)
    args = parser.parse_args()

    layout = load_layout(args.layout)
    walk = load_path(args.path, layout)
    result = simulate(
        layout, walk, load_los_noise(args.los), load_nlos_noise(args.nlos), args.seed, args.front_half_angle,
        load_timing(args.timing), args.outage,
    )
    write_outputs(result, layout, args.out)

    m = result.meta
    print(f"{m['run_id']}: {m['duration_ms'] / 1000:.1f}초, 측정 시도 {m['attempts']}개, 전달 {m['rows']}행 → {args.out}")
    for anchor_id, s in m["anchors"].items():
        print(
            f"  {anchor_id}: 유실 {s['dropped']}, 단절 {s['outage']}, 실패 {s['fail_rate']:.1%}, 가림 {s['obstructed_rate']:.1%}, "
            f"평균 오차 LOS {s['mean_error_los_m']} m / 가림 {s['mean_error_obstructed_m']} m"
        )


if __name__ == "__main__":
    main()
