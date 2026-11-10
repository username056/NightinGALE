"""표시 안정화: 정지 고정, 걷기 따라가기, 도면 안으로 당기기, 상태 깜빡임"""
import math
import os
from pathlib import Path

from posserver import layout as L
from posserver.stabilize import Stabilizer, clamp_inside

# 레포에서는 공통 도면 파일, 이미지 안(check 단계)에서는 LAYOUT_PATH
LAYOUT = Path(os.environ.get("LAYOUT_PATH") or Path(__file__).resolve().parents[3] / "frontend" / "src" / "mocks" / "data" / "lab-layout.json")

# 11/09 배포 서버에서 가만히 있을 때 받은 위치(지도 좌표). 약 1 m 떨어진 두 자리를 오간다
STILL = [(8.8, 0.8), (9.2, 0.6), (9.3, 0.2), (9.8, 0.0), (9.7, 0.0), (9.4, 0.6), (8.4, 0.6), (8.4, 0.6),
         (9.6, 0.1), (9.4, 0.2), (8.8, 0.8), (9.9, 0.4), (8.8, 0.8), (8.8, 0.8), (9.5, 0.1), (9.6, 0.1),
         (9.7, 0.1), (9.1, 0.2), (9.6, 0.0), (9.3, 0.2), (9.0, 0.3), (9.7, 0.4), (8.8, 0.9), (9.6, 0.3)]


def lay():
    return L.load(str(LAYOUT))


def run(sb, pts, state="valid"):
    return [sb.update(p, state, 1000 + 0.5 * i, 0.5) for i, p in enumerate(pts)]


def test_still_marker_stays():
    out = run(Stabilizer(lay()), STILL)
    moves = sum(1 for a, b in zip(out, out[1:]) if math.dist(a[0], b[0]) > 0.01)
    # 1:N 이전(앵커 겹침으로 두 자리를 오가던) 12초 기록. 다시 고정을 3초로 늦춘 뒤 2 → 5번(움직이기 시작하면 3초는 따라감).
    # 1:N 이후 정지 기록에서는 1분 7번, 5분 6번(11/10)
    assert moves <= 5


def test_walk_is_followed():
    lo = lay()
    start = next(iter(dict(lo.zones).values()))
    x0 = min(q[0] for q in start) + 0.5
    y0 = (min(q[1] for q in start) + max(q[1] for q in start)) / 2
    pts = [(x0, y0)] * 4 + [(x0 + 0.5 * i, y0) for i in range(1, 9)]  # 1 m/s 로 4 m
    pts = [p for p in pts if lo.zone_of(p) is not None]
    out = run(Stabilizer(lo), pts)
    assert math.dist(out[-1][0], pts[-1]) < 1.2
    assert out[-1][0][0] > x0 + 1.5


def test_outside_is_pulled_in():
    lo = lay()
    xs = [q[0] for _, poly in lo.zones for q in poly]
    ys = [q[1] for _, poly in lo.zones for q in poly]
    p = clamp_inside(lo, (min(xs) - 3, min(ys) - 3), 0.15)
    assert lo.zone_of(p) is not None


def test_state_flicker_is_held():
    sb = Stabilizer(lay())
    p = STILL[0]
    states = [sb.update(p, s, 1000 + 0.5 * i, 0.5)[1]
              for i, s in enumerate(["valid", "degraded", "valid", "degraded", "valid"])]
    assert states == ["valid"] * 5
    assert sb.update(p, "stale", 1003, 0.5)[1] == "stale"


def test_weak_does_not_unlock():
    # 11/09 17:42 출발 직전: 일관성이 애매한 값 3개가 반대쪽(1 m)으로 끌고 갔다
    sb = Stabilizer(lay())
    run(sb, [(9.0, 0.5)] * 6)
    for i, p in enumerate([(8.0, 0.6), (7.9, 0.6), (7.7, 0.7), (7.7, 0.7)]):
        shown, _ = sb.update(p, "degraded", 1010 + 0.5 * i, 0.5, weak=True)
    assert shown == (9.0, 0.5)



# 11/10 12:00:05~18 복도 → 305호 문(위치 서버 계산 위치, 0.5초 간격). 천천히 걸어 12:00:12 에 다시 고정됐고
# 계산 위치가 1.7 m 움직이는 4초 동안 마커가 멈췄다가 한 번에 따라갔다
CORRIDOR = [(12.3, 10.64)] * 7 + [(12.97, 10.49), (13.45, 10.37), (13.74, 10.31), (13.73, 10.41), (13.68, 10.48),
            (13.58, 10.53), (13.46, 10.52), (13.49, 10.21), (13.6, 9.96), (13.77, 9.88), (13.67, 9.8), (13.66, 9.54),
            (13.7, 9.19), (13.8, 8.94), (13.93, 8.8), (13.64, 8.27), (13.64, 8.27), (13.54, 8.07), (13.56, 8.06),
            (13.53, 7.91)]


def test_slow_walk_does_not_relock():
    out = [p for p, _ in run(Stabilizer(lay()), CORRIDOR, "degraded")]
    # 출발 직후(멈춰 있다 움직이기 시작, 앞 11개)는 고정을 푸는 데 걸리는 늦음이라 빼고, 따라가기 시작한 뒤만 본다
    lag = max(math.dist(o, c) for o, c in zip(out[11:], CORRIDOR[11:]))
    assert lag < 0.8  # 다시 고정이 1초(2번)였을 때 1.6 m, 3초(6번)면 0.6 m
