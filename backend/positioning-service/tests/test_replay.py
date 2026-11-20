"""11/09 실험 방 복도 왕복 거리 기록을 다시 넣어 ng-relay(로컬 시험 도구)와 거의 같은 위치가 나오는지 본다(문틀 허용 뒤 0.8 m 안, 구역 같음).

fixtures/*.csv: 0.5초마다 앵커별 거리 중앙값(m, 빈 칸은 그 주기에 거리 없음)과 ng-relay 가 낸 지도 좌표·상태.
"""
import csv
import os
import math
from pathlib import Path

import pytest

from posserver import layout as layout_mod
from posserver.engine import Settings, TagTracker
from posserver.lib import load

FIXTURES = sorted((Path(__file__).parent / "fixtures").glob("corridor_*.csv"))
# 레포에서는 공통 도면 파일, 이미지 안(check 단계)에서는 LAYOUT_PATH
LAYOUT = Path(os.environ.get("LAYOUT_PATH") or Path(__file__).resolve().parents[3] / "frontend" / "src" / "mocks" / "data" / "lab-layout.json")


# fixtures 를 녹화할 때(11/09)의 앵커 실측 좌표(앵커 좌표계, m)
ANCHORS_2026_11_09 = {"A": (0.0, 0.0), "B": (4.1, -0.34), "C": (2.8, 7.75)}


def tracker(**kw):
    solve_xy, PositionFilter = load()
    # ng-relay 의 방 경계(--room)와 같게 둔다. ng-relay 는 앵커 하나가 빠지면 제자리라 비교할 때는 missing_two 를 끈다
    lay = layout_mod.load(LAYOUT, room=(-0.3, -0.34, 7.0, 7.75))
    # 기록은 11/09 앵커 배치로 잰 거리다. 공통 도면의 앵커는 11/20 에 옮겼으므로 기록 당시 좌표로 되돌려 푼다
    lay.anchors = dict(ANCHORS_2026_11_09)
    return TagTracker(lay, Settings(**{"missing_two": False, **kw}), solve_xy, PositionFilter), lay


@pytest.mark.parametrize("path", FIXTURES, ids=lambda p: p.stem)
def test_same_as_ng_relay(path):
    tr, lay = tracker()
    rows = list(csv.DictReader(path.open()))
    worst = 0.0
    zones_old, zones_new = set(), set()
    for i, row in enumerate(rows):
        now = 1000 + 0.5 * (i + 1)
        for a in "ABC":
            tr.buf[a].clear()
            if row["d" + a]:
                tr.add(a, [float(row["d" + a])], now)
        est = tr.tick(now)
        if row["state"] == "none":
            assert est is None
            continue
        assert est is not None and est.state == row["state"], f"tick {i}"
        X, Y = lay.to_map(est.x, est.y)
        old = (float(row["x_m"]), float(row["y_m"]))
        zones_old.add(lay.zone_of(old))
        zones_new.add(lay.zone_of((X, Y)))
        worst = max(worst, math.dist((X, Y), old))
    # 11/10 문틀 허용(door_tol_m) 뒤로 복도 안에서만 최대 0.6 m 달라졌다(전에는 0.1 m 안). 다른 구역으로 새지 않아야 한다
    assert zones_new == zones_old
    assert worst <= 1.0, worst  # 문틀 허용 0.3 m 에서 한 점이 0.83 m


def test_door_jamb_is_not_a_wall():
    # 11/10 13:51: 305호 문(13.2~14.1, 8.1) 오른쪽 문틀 앞(14.35, 7.96)에 잡힌 뒤 복도로 가는 위치가 모두 벽에 걸렸다
    lay = layout_mod.load(LAYOUT)
    assert lay.first_hit((14.35, 7.96), (14.5, 9.51)) is None  # 문틀 바로 옆: 문으로 지난 것으로 본다
    assert lay.first_hit((11.0, 7.5), (11.0, 8.7)) is not None  # 문에서 먼 305호 앞벽은 그대로 막는다
    assert lay.first_hit((5.0, 9.5), (5.0, 11.0)) is not None  # 복도 → 관계자 외 출입 금지 벽(문 9.05~11.35 에서 멂)


def test_room_from_layout_matches_anchor_zone():
    lay = layout_mod.load(LAYOUT)
    x0, y0, x1, y1 = lay.room
    assert (x0, x1) == pytest.approx((-0.3, 7.0), abs=0.01)
    assert (y0, y1) == pytest.approx((-0.35, 7.75), abs=0.01)
    assert lay.anchor_name("c33-02") == "A"  # 앵커 A 거리는 게이트웨이 ID 로 온다
    assert lay.anchor_name("B") == "B" and lay.anchor_name("x") is None


def test_unknown_after_long_gap():
    tr, _ = tracker()
    for i in range(4):
        now = 1000 + 0.5 * i
        for a, d in zip("ABC", (5.5, 4.9, 3.6)):
            tr.add(a, [d], now)
        tr.tick(now)
    assert tr.tick(1000 + 5).state == "stale"
    est = tr.tick(1000 + 40)
    assert est.state == "unknown" and est.x is None


@pytest.mark.parametrize("path", FIXTURES, ids=lambda p: p.stem)
def test_missing_anchor_uses_two_circles(path):
    # 앵커 하나의 거리가 빠진 주기에 남은 두 앵커로 계산해도 다른 구역으로 새지 않고, 제자리(hold)가 줄어야 한다
    rows = list(csv.DictReader(path.open()))
    holds = {}
    for on in (False, True):
        tr, lay = tracker(missing_two=on)
        zones, hold = set(), 0
        for i, row in enumerate(rows):
            now = 1000 + 0.5 * (i + 1)
            for a in "ABC":
                tr.buf[a].clear()
                if row["d" + a]:
                    tr.add(a, [float(row["d" + a])], now)
            est = tr.tick(now)
            if est is None or est.x is None:
                continue
            zones.add(lay.zone_of(lay.to_map(est.x, est.y)))
            hold += est.method == "hold"
        holds[on] = (hold, zones)
    assert holds[True][1] <= {"room-101", "corridor"}
    assert holds[True][0] <= holds[False][0]
