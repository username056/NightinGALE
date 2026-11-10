"""MQTT 없이 메시지 해석과 발행 형식(백엔드 PositionReport, 6.2)을 본다"""
import json
import os
from pathlib import Path

from posserver.service import Config, Service, parse_ranges, position_message
from posserver.engine import Estimate

# 레포에서는 공통 도면 파일, 이미지 안(check 단계)에서는 LAYOUT_PATH
LAYOUT = Path(os.environ.get("LAYOUT_PATH") or Path(__file__).resolve().parents[3] / "frontend" / "src" / "mocks" / "data" / "lab-layout.json")


def ranges(anchor, at_ms, cms, statuses=None):
    statuses = statuses or [0] * len(cms)
    return json.dumps({
        "anchor_id": anchor, "tag_id": "patient-tag-01", "gateway_id": "c33-03",
        "received_at_ms": at_ms,
        "ranges": [{"ms": i, "status": s, "distance_cm": c} for i, (c, s) in enumerate(zip(cms, statuses))],
    }).encode()


def test_parse_drops_failed_ranges():
    tag, anchor, at, d = parse_ranges(ranges("B", 1_000_500, [412, 65535, 415], [0, 2, 0]))
    assert (tag, anchor, at) == ("patient-tag-01", "B", 1000.5)
    assert d == [4.12, 4.15]
    assert parse_ranges(b"not json") is None
    assert parse_ranges(b'{"tag_id": 1}') is None


def test_unknown_message_has_no_coordinates():
    lay = __import__("posserver.layout", fromlist=["load"]).load(LAYOUT)
    msg = position_message("patient-tag-01", Estimate(None, None, "unknown", "gap", 10.0, "none", []), lay, 12.0,
                           "patient_tag")
    assert msg["x_m"] is None and msg["y_m"] is None and msg["zone_id"] is None
    assert msg["measured_at_ms"] == 10_000 and msg["age_ms"] == 2000


def test_backend_clock_skew_does_not_drop_ranges(monkeypatch):
    """백엔드 시계가 몇 초 어긋나도(received_at_ms) 받은 거리를 버리지 않는다"""
    svc = Service(Config(layout_path=str(LAYOUT)), __import__("posserver.engine", fromlist=["Settings"]).Settings())
    import time as _t
    t0 = _t.time()
    out = []
    for i in range(10):
        now = t0 + 0.5 * i
        monkeypatch.setattr(_t, "time", lambda now=now: now)
        for anchor, cm in (("c33-02", 576), ("B", 510), ("C", 381)):
            class M:
                payload = ranges(anchor, int((now - 2.5) * 1000), [cm])  # 백엔드 시계가 2.5초 늦다
            svc._on_message(None, None, M)
        out += svc.step(now)
    assert [m["state"] for m in out[-4:]] == ["valid"] * 4


def test_service_publishes_position_in_room(monkeypatch):
    cfg = Config(layout_path=str(LAYOUT))
    svc = Service(cfg, __import__("posserver.engine", fromlist=["Settings"]).Settings())
    import time as _t
    t0 = _t.time()
    out = []
    for i in range(6):
        now = t0 + 0.5 * i
        monkeypatch.setattr(_t, "time", lambda now=now: now)
        for anchor, cm in (("c33-02", 576), ("B", 510), ("C", 381)):  # 305호 가운데쯤
            class M:  # paho 메시지 흉내
                payload = ranges(anchor, int(now * 1000), [cm])
            svc._on_message(None, None, M)
        out += svc.step(now)
    last = out[-1]
    assert last["target_id"] == "patient-tag-01" and last["target_kind"] == "patient_tag"
    assert last["state"] in ("valid", "degraded") and last["zone_id"] == "room-101"
    assert set(last) >= {"target_id", "target_kind", "x_m", "y_m", "zone_id", "state", "measured_at_ms"}


def test_stabilize_is_off_by_default(monkeypatch):
    # 11/10: 보정 없는 위치가 더 자연스러워 표시 안정화를 기본으로 끈다. 꺼져 있으면 계산 위치를 그대로 보낸다
    monkeypatch.delenv("STABLE_ENABLED", raising=False)
    svc = Service(Config(layout_path=str(LAYOUT)), __import__("posserver.engine", fromlist=["Settings"]).Settings())
    assert svc.stabilize.enabled is False
    est = Estimate(3.0, 4.0, "valid", "ok", 1000.0, "trilat3", ["A", "B", "C"])
    msg = position_message("patient-tag-01", est, svc.lay, 1000.0, "patient_tag")
    X, Y = svc.lay.to_map(3.0, 4.0)
    assert (msg["x_m"], msg["y_m"]) == (round(X, 3), round(Y, 3))
    monkeypatch.setenv("STABLE_ENABLED", "1")
    assert Service(Config(layout_path=str(LAYOUT)), __import__("posserver.engine", fromlist=["Settings"]).Settings()).stabilize.enabled is True
