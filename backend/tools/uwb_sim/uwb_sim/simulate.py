"""경로 하나를 시뮬레이션해 측정값(ranges.csv)·정답(truth.csv)·재현 정보(meta.json)·그림(plot.svg)을 남긴다.

사용(uwb_sim 폴더에서):
    python -m uwb_sim.simulate --path paths/room-to-exit.json --seed 1 --out ../../../data/sim/room-to-exit-seed1
"""

from __future__ import annotations

import argparse
import csv
import json
import random
import statistics
from dataclasses import dataclass
from pathlib import Path

from .model import Layout, load_layout, true_distance
from .noise import LosNoise, NlosNoise, check_wall_kinds, load_los_noise, load_nlos_noise, measure
from .path import DEFAULT_FRONT_HALF_ANGLE_DEG, Pose, WalkPath, load_path, obstacles_at, poses
from .plot import render_run_svg

ROOT = Path(__file__).resolve().parents[1]
SCHEMA_VERSION = 1
RAW_FAIL = 0xFFFF  # 보드가 실패 때 주는 distance 값(계획서 4.4)

# 계획서 6.1 「측정 입력」 제안 계약의 필드 이름을 따른다
RANGE_FIELDS = [
    "schema_version", "producer_id", "boot_id", "session_id", "sequence", "target_id", "target_kind",
    "anchor_id", "measured_monotonic_ms", "distance_m", "status", "raw_distance_cm", "config_version",
]
TRUTH_FIELDS = [
    "anchor_id", "sequence", "t_ms", "x_m", "y_m", "zone_id", "heading_deg", "moving",
    "true_distance_m", "obstacles",
]


@dataclass(frozen=True)
class SimResult:
    boot_id: str
    poses: list[Pose]
    ranges: list[dict]  # RANGE_FIELDS 순서, ranges[i]와 truth[i]가 같은 측정
    truth: list[dict]
    meta: dict


def simulate(
    layout: Layout,
    walk: WalkPath,
    los: LosNoise,
    nlos: NlosNoise,
    seed: int,
    front_half_angle_deg: float = DEFAULT_FRONT_HALF_ANGLE_DEG,
) -> SimResult:
    check_wall_kinds(layout, nlos)
    rng = random.Random(seed)
    target = layout.target(walk.target_id)
    boot_id = f"sim-{walk.path_id}-seed{seed}"
    sequence = {a.id: 0 for a in layout.anchors}
    pose_list, ranges, truth = [], [], []

    for pose in poses(layout, walk):
        pose_list.append(pose)
        for a in layout.anchors:
            obstacles = obstacles_at(layout, pose, a, front_half_angle_deg)
            d = true_distance(a, pose.x, pose.y, target.z)
            m = measure(d, los.boards[a.board], obstacles, nlos, rng)
            seq = sequence[a.id]
            sequence[a.id] += 1
            ranges.append({
                "schema_version": SCHEMA_VERSION,
                "producer_id": f"anchor-{a.id}",
                "boot_id": boot_id,
                "session_id": a.session_id,
                "sequence": seq,
                "target_id": target.target_id,
                "target_kind": target.target_kind,
                "anchor_id": a.id,
                "measured_monotonic_ms": pose.t_ms,
                "distance_m": "" if m is None else f"{m:.2f}",
                "status": "fail" if m is None else "ok",
                "raw_distance_cm": RAW_FAIL if m is None else round(m * 100),
                "config_version": layout.config_version,
            })
            truth.append({
                "anchor_id": a.id,
                "sequence": seq,
                "t_ms": pose.t_ms,
                "x_m": f"{pose.x:.3f}",
                "y_m": f"{pose.y:.3f}",
                "zone_id": pose.zone_id or "",
                "heading_deg": f"{pose.heading_deg:.1f}",
                "moving": int(pose.moving),
                "true_distance_m": f"{d:.4f}",
                "obstacles": ";".join(obstacles),
            })

    meta = {
        "boot_id": boot_id,
        "seed": seed,
        "path_id": walk.path_id,
        "layout": layout.config_version,
        "los_noise": los.config_version,
        "nlos_noise": nlos.config_version,
        "target_id": target.target_id,
        "interval_ms": target.interval_ms,
        "front_half_angle_deg": front_half_angle_deg,
        "duration_ms": round(walk.duration_ms()),
        "poses": len(pose_list),
        "rows": len(ranges),
        "anchors": {a.id: _anchor_stats(a.id, ranges, truth) for a in layout.anchors},
    }
    return SimResult(boot_id, pose_list, ranges, truth, meta)


def _anchor_stats(anchor_id: str, ranges: list[dict], truth: list[dict]) -> dict:
    rows = [(r, t) for r, t in zip(ranges, truth) if r["anchor_id"] == anchor_id]
    ok = [(r, t) for r, t in rows if r["status"] == "ok"]

    def mean_error(obstructed: bool) -> float | None:
        errs = [float(r["distance_m"]) - float(t["true_distance_m"]) for r, t in ok if bool(t["obstacles"]) == obstructed]
        return round(statistics.fmean(errs), 4) if errs else None

    return {
        "attempts": len(rows),
        "fail_rate": round(sum(r["status"] == "fail" for r, _ in rows) / len(rows), 4),
        "obstructed_rate": round(sum(bool(t["obstacles"]) for _, t in rows) / len(rows), 4),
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
    parser.add_argument("--front-half-angle", type=float, default=DEFAULT_FRONT_HALF_ANGLE_DEG)
    args = parser.parse_args()

    layout = load_layout(args.layout)
    walk = load_path(args.path, layout)
    result = simulate(
        layout, walk, load_los_noise(args.los), load_nlos_noise(args.nlos), args.seed, args.front_half_angle
    )
    write_outputs(result, layout, args.out)

    m = result.meta
    print(f"{m['boot_id']}: {m['duration_ms'] / 1000:.1f}초, 위치 {m['poses']}개, 측정 {m['rows']}행 → {args.out}")
    for anchor_id, s in m["anchors"].items():
        print(
            f"  {anchor_id}: 실패 {s['fail_rate']:.1%}, 가림 {s['obstructed_rate']:.1%}, "
            f"평균 오차 LOS {s['mean_error_los_m']} m / 가림 {s['mean_error_obstructed_m']} m"
        )


if __name__ == "__main__":
    main()
