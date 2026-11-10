"""MQTT 입출력. nightingale/ranges 를 받아 태그별 TagTracker 에 넣고, 0.5초마다 nightingale/positions 로 낸다.

거리 메시지(백엔드 → 여기, 설계 2.1):
  {"anchor_id", "tag_id", "gateway_id", "received_at_ms", "ranges": [{"ms", "status", "distance_cm"}]}
위치 메시지(여기 → 백엔드, UWB 계획서 6.2, 백엔드 PositionReport):
  {"target_id", "target_kind", "x_m", "y_m", "zone_id", "state", "measured_at_ms", + 참고 필드}
"""
from __future__ import annotations

import json
import logging
import os
import threading
import time
from dataclasses import dataclass

import paho.mqtt.client as mqtt

from . import layout as layout_mod
from .engine import Estimate, Settings, TagTracker
from .lib import load
from .median import MedianFilter, MedianSettings
from .stabilize import StabilizeSettings, Stabilizer

log = logging.getLogger("posserver")

FAIL_CM = 0xFFFF


@dataclass
class Config:
    host: str = "mosquitto"
    port: int = 1883
    username: str = "positioning"
    password: str = ""
    ranges_topic: str = "nightingale/ranges"
    positions_topic: str = "nightingale/positions"
    layout_path: str = "/app/layout.json"
    period_s: float = 0.5
    target_kind: str = "patient_tag"
    # unknown 을 한 번 낸 뒤 거리가 다시 올 때까지 내지 않는다. 이 시간 넘게 조용한 태그는 잊는다
    forget_s: float = 600.0

    @classmethod
    def from_env(cls) -> "Config":
        e = os.environ.get
        return cls(
            host=e("MQTT_HOST", cls.host),
            port=int(e("MQTT_PORT", cls.port)),
            username=e("MQTT_USERNAME", cls.username),
            password=e("MQTT_PASSWORD", ""),
            ranges_topic=e("RANGES_TOPIC", cls.ranges_topic),
            positions_topic=e("POSITIONS_TOPIC", cls.positions_topic),
            layout_path=e("LAYOUT_PATH", cls.layout_path),
            period_s=float(e("PERIOD_S", cls.period_s)),
        )


def settings_from_env() -> Settings:
    """POS_OFFSET_M 처럼 POS_ + 필드 이름 대문자로 문턱값을 바꾼다"""
    s = Settings()
    for name in s.__dataclass_fields__:
        v = os.environ.get("POS_" + name.upper())
        if v is not None:
            setattr(s, name, type(getattr(s, name))(float(v)))
    return s


def median_settings_from_env() -> MedianSettings:
    """MEDIAN_N 처럼 MEDIAN_ + 필드 이름 대문자. MEDIAN_N=1 이면 끈다"""
    s = MedianSettings()
    for name in s.__dataclass_fields__:
        v = os.environ.get("MEDIAN_" + name.upper())
        if v is not None:
            setattr(s, name, type(getattr(s, name))(float(v)))
    return s


def stabilize_settings_from_env() -> StabilizeSettings:
    """STABLE_LOCK_M 처럼 STABLE_ + 필드 이름 대문자로 바꾼다. 안정화는 기본으로 꺼져 있고 STABLE_ENABLED=1 이면 켠다"""
    s = StabilizeSettings()
    for name in s.__dataclass_fields__:
        v = os.environ.get("STABLE_" + name.upper())
        if v is not None:
            setattr(s, name, type(getattr(s, name))(float(v)))
    return s


def parse_ranges(payload: bytes):
    """(tag_id, anchor_id, 수신 시각 s, 성공 거리 m 목록). 형식이 틀리면 None"""
    try:
        m = json.loads(payload)
        tag, anchor = m["tag_id"], m["anchor_id"]
        at = float(m["received_at_ms"]) / 1000.0
        dists = [r["distance_cm"] / 100.0 for r in m["ranges"]
                 if r.get("status") == 0 and r.get("distance_cm") not in (None, FAIL_CM)]
    except (ValueError, KeyError, TypeError):
        return None
    if not isinstance(tag, str) or not isinstance(anchor, str):
        return None
    return tag, anchor, at, dists


def position_message(
    tag: str, est: Estimate, lay, now: float, kind: str, shown: tuple[tuple[float, float], str] | None = None
) -> dict:
    measured = est.measured_at if est.measured_at is not None else now
    msg = {
        "target_id": tag,
        "target_kind": kind,
        "x_m": None,
        "y_m": None,
        "zone_id": None,
        "state": est.state,
        "measured_at_ms": int(measured * 1000),
        # 참고(백엔드는 무시)
        "age_ms": int(max(0.0, now - measured) * 1000),
        "anchor_ids": est.anchor_ids,
        "method": est.method,
        "config_version": lay.config_version,
    }
    if est.state != "unknown" and est.x is not None:
        if shown is not None:  # 안정시킨 위치·상태(stabilize)
            (X, Y), state = shown
            msg["state"] = state
        else:
            X, Y = lay.to_map(est.x, est.y)
        X, Y = round(X, 3), round(Y, 3)
        msg.update(x_m=X, y_m=Y, zone_id=lay.zone_of((X, Y)))
    return msg


class Service:
    def __init__(self, cfg: Config, settings: Settings):
        self.cfg = cfg
        self.settings = settings
        self.lay = layout_mod.load(cfg.layout_path)
        self.solve_xy, self.Filter = load()
        self.tags: dict[str, TagTracker] = {}
        self.stable: dict[str, Stabilizer] = {}
        self.stabilize = stabilize_settings_from_env()
        self.median_settings = median_settings_from_env()
        self.median: dict[str, MedianFilter] = {}
        self.seen: dict[str, float] = {}  # 태그 → 마지막 거리 수신(서비스 시계)
        self.unknown_sent: set[str] = set()
        self.lock = threading.Lock()
        self.client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id="nightingale-positioning")
        self.client.username_pw_set(cfg.username, cfg.password)
        self.client.on_connect = self._on_connect
        self.client.on_message = self._on_message
        self.client.reconnect_delay_set(1, 30)
        log.info("layout %s anchors=%s aliases=%s room=%s", self.lay.config_version,
                 self.lay.anchors, self.lay.aliases, self.lay.room)

    def _on_connect(self, client, userdata, flags, reason_code, properties):
        if reason_code.is_failure:
            log.error("MQTT connect failed: %s", reason_code)
            return
        log.info("MQTT connected %s:%s → subscribe %s", self.cfg.host, self.cfg.port, self.cfg.ranges_topic)
        client.subscribe(self.cfg.ranges_topic, qos=0)

    def _on_message(self, client, userdata, msg):
        parsed = parse_ranges(msg.payload)
        if parsed is None:
            log.debug("ranges message ignored (형식)")
            return
        tag, anchor_id, at, dists = parsed
        anchor = self.lay.anchor_name(anchor_id)
        if anchor is None:
            log.debug("ranges for unknown anchor %s", anchor_id)
            return
        with self.lock:
            tr = self.tags.get(tag)
            if tr is None:
                tr = self.tags[tag] = TagTracker(self.lay, self.settings, self.solve_xy, self.Filter)
                log.info("new tag %s", tag)
            # 1초 창은 이 서비스가 받은 시각으로 잰다. received_at_ms(백엔드 시계)는 형식 확인에만 쓴다:
            # 두 시계가 2초만 어긋나도 받은 거리가 모두 창 밖으로 버려졌다(11/09 노트북 ↔ 서버 비교)
            now = time.time()
            tr.add(anchor, dists, now)
            self.seen[tag] = now
            self.unknown_sent.discard(tag)

    def step(self, now: float) -> list[dict]:
        out = []
        with self.lock:
            for tag, tr in list(self.tags.items()):
                if now - self.seen.get(tag, now) > self.cfg.forget_s:
                    del self.tags[tag]
                    self.stable.pop(tag, None)
                    self.median.pop(tag, None)
                    continue
                est = tr.tick(now, self.cfg.period_s)
                if est is None:
                    continue
                st = self.stable.setdefault(tag, Stabilizer(self.lay, self.stabilize))
                shown = None
                med = self.median.setdefault(tag, MedianFilter(self.median_settings))
                if est.state == "unknown":
                    st.reset()
                    med.reset()
                    if tag in self.unknown_sent:
                        continue
                    self.unknown_sent.add(tag)
                elif est.x is not None and self.stabilize.enabled:
                    weak = est.note == "weak" or est.method.startswith("drop1")
                    shown = st.update(self.lay.to_map(est.x, est.y), est.state, now, self.cfg.period_s, weak)
                elif est.x is not None:
                    # 안정화가 꺼져 있으면(기본) 최근 3개 중앙값만 낸다. 상태는 계산 그대로
                    shown = (med.update(self.lay.to_map(est.x, est.y), now), est.state)
                out.append(position_message(tag, est, self.lay, now, self.cfg.target_kind, shown))
        return out

    def run(self) -> None:
        self.client.connect_async(self.cfg.host, self.cfg.port, keepalive=30)
        self.client.loop_start()
        nxt = time.monotonic()
        while True:
            nxt += self.cfg.period_s
            for msg in self.step(time.time()):
                self.client.publish(self.cfg.positions_topic, json.dumps(msg), qos=1)
            time.sleep(max(0.0, nxt - time.monotonic()))
