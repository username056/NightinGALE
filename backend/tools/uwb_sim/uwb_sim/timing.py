"""앵커별 측정 시각·시계·전달 모델.

- phase_ms: 측정 주기 안에서 그 앵커가 재는 시점. 앵커마다 다른 순간의 위치를 잰다.
- boot_offset_ms, drift_ppm: 앵커 자기 시계(measured_monotonic_ms) = 켜진 뒤 흐른 시간 + 경과 × (1 + ppm).
- latency_mean_ms, latency_jitter_ms: 측정 후 서버 도착까지 걸리는 시간(가우시안, 0 미만은 0).
- drop_rate: 콜백 없이 사라지는 측정 비율. 앵커 순번(sequence)은 증가하므로 구멍으로 보인다.
단절(Outage)은 지정 구간 동안 그 앵커의 측정이 서버에 오지 않는 것이다. 순번은 계속 증가한다.
"""

from __future__ import annotations

import json
import math
import random
from dataclasses import dataclass
from pathlib import Path

from .model import Layout


class TimingError(ValueError):
    def __init__(self, problems: list[str]):
        super().__init__("\n".join(problems))
        self.problems = problems


@dataclass(frozen=True)
class AnchorTiming:
    phase_ms: int = 0
    boot_offset_ms: int = 0
    drift_ppm: float = 0.0
    latency_mean_ms: float = 0.0
    latency_jitter_ms: float = 0.0
    drop_rate: float = 0.0


@dataclass(frozen=True)
class Timing:
    config_version: str
    anchors: dict[str, AnchorTiming]  # 키는 앵커 id


@dataclass(frozen=True)
class Outage:
    anchor_id: str
    start_ms: int
    end_ms: int

    def covers(self, t_ms: int) -> bool:
        return self.start_ms <= t_ms < self.end_ms

    def __str__(self) -> str:
        return f"{self.anchor_id}:{self.start_ms}-{self.end_ms}"


def ideal_timing(layout: Layout) -> Timing:
    """모든 앵커가 같은 순간에 재고, 시계 오차·지연·유실이 없는 타이밍."""
    return Timing("timing-ideal", {a.id: AnchorTiming() for a in layout.anchors})


def load_timing(path: str | Path) -> Timing:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    return Timing(data["config_version"], {a: AnchorTiming(**t) for a, t in data["anchors"].items()})


def parse_outage(text: str) -> Outage:
    """'A:10000-20000' → 앵커 A, 10초 이상 20초 미만."""
    try:
        anchor_id, span = text.split(":")
        start, end = (int(v) for v in span.split("-"))
    except ValueError:
        raise TimingError([f"단절 형식은 앵커:시작ms-끝ms (예: A:10000-20000): {text}"]) from None
    return Outage(anchor_id, start, end)


def check_timing(timing: Timing, layout: Layout, interval_ms: int, outages: list[Outage] = ()) -> None:
    problems: list[str] = []
    anchor_ids = {a.id for a in layout.anchors}
    for a in sorted(anchor_ids - set(timing.anchors)):
        problems.append(f"앵커 {a}의 타이밍이 없음")
    for a, t in timing.anchors.items():
        if a not in anchor_ids:
            problems.append(f"레이아웃에 없는 앵커: {a}")
        if not 0 <= t.phase_ms < interval_ms:
            problems.append(f"{a}: phase_ms는 0 이상 측정 주기({interval_ms} ms) 미만: {t.phase_ms}")
        if t.boot_offset_ms < 0:
            problems.append(f"{a}: boot_offset_ms는 0 이상: {t.boot_offset_ms}")
        if not math.isfinite(t.drift_ppm):
            problems.append(f"{a}: drift_ppm이 유한한 수가 아님")
        if t.latency_mean_ms < 0 or t.latency_jitter_ms < 0:
            problems.append(f"{a}: latency_mean_ms·latency_jitter_ms는 0 이상")
        if not 0 <= t.drop_rate < 1:
            problems.append(f"{a}: drop_rate는 0 이상 1 미만: {t.drop_rate}")
    for o in outages:
        if o.anchor_id not in anchor_ids:
            problems.append(f"단절 {o}: 레이아웃에 없는 앵커")
        if not 0 <= o.start_ms < o.end_ms:
            problems.append(f"단절 {o}: 0 ≤ 시작 < 끝이어야 함")
    if problems:
        raise TimingError(problems)


def local_clock_ms(t_ms: int, timing: AnchorTiming) -> int:
    """공통 시각 t_ms에 앵커 자기 시계가 가리키는 값."""
    return round(timing.boot_offset_ms + t_ms * (1 + timing.drift_ppm * 1e-6))


def latency_ms(timing: AnchorTiming, rng: random.Random) -> int:
    return max(0, round(rng.gauss(timing.latency_mean_ms, timing.latency_jitter_ms)))
