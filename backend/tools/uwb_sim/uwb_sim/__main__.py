"""레이아웃 파일 검증. 사용: python -m uwb_sim layouts/sim-layout-01.json"""

import sys

from .model import LayoutError, load_layout, true_distance


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__)
        return 2
    try:
        layout = load_layout(sys.argv[1])
    except LayoutError as e:
        print("레이아웃 오류:")
        for p in e.problems:
            print(f"  - {p}")
        return 1

    print(f"{layout.config_version}: 앵커 {len(layout.anchors)}, 대상 {len(layout.targets)}, 지점 {len(layout.points)}")
    for target in layout.targets:
        print(f"\n[{target.target_id}] z={target.z} m, 지점별 참값 거리(m)")
        print("point  zone        " + "  ".join(f"{a.id:>6}" for a in layout.anchors))
        for p in layout.points:
            ds = "  ".join(f"{true_distance(a, p.x, p.y, target.z):6.2f}" for a in layout.anchors)
            print(f"{p.id:<6} {p.zone_id:<11} {ds}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
