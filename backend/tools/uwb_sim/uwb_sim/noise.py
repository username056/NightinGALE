"""장애물 없는(LOS) 환경의 거리 측정 오차 모델.

측정값 = 정답 거리 + 편향 + 가우시안 잡음 → cm 단위 반올림 → fail_rate 확률로 실패.
파라미터 이름은 개발 계획서 10.1 측정 항목(평균 편향, 표준편차, 성공률)에 맞춘다.
"""

from __future__ import annotations

import json
import math
import random
from dataclasses import dataclass
from pathlib import Path

from .model import BOARDS


class NoiseConfigError(ValueError):
    def __init__(self, problems: list[str]):
        super().__init__("\n".join(problems))
        self.problems = problems


@dataclass(frozen=True)
class LosParams:
    bias_m: float
    sigma_m: float
    fail_rate: float


@dataclass(frozen=True)
class LosNoise:
    config_version: str
    unit: str
    boards: dict[str, LosParams]  # 키는 Anchor.board


def measure_los(true_distance_m: float, params: LosParams, rng: random.Random) -> float | None:
    """정답 거리(m)에 LOS 오차를 입힌 측정값(m). 측정 실패면 None.

    보드는 거리를 정수 cm(uint16)로 주므로 cm 단위로 반올림하고 음수는 0으로 둔다.
    """
    if rng.random() < params.fail_rate:
        return None
    d = true_distance_m + params.bias_m + rng.gauss(0.0, params.sigma_m)
    return max(0, round(d * 100)) / 100


def load_los_noise(path: str | Path) -> LosNoise:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    noise = LosNoise(
        config_version=data["config_version"],
        unit=data["unit"],
        boards={board: LosParams(**p) for board, p in data["boards"].items()},
    )
    validate(noise)
    return noise


def validate(noise: LosNoise) -> None:
    problems: list[str] = []
    if noise.unit != "m":
        problems.append(f"unit은 m이어야 함: {noise.unit}")
    for board in BOARDS:
        if board not in noise.boards:
            problems.append(f"board {board}의 파라미터가 없음")
    for board, p in noise.boards.items():
        if board not in BOARDS:
            problems.append(f"알 수 없는 board: {board}")
        if not math.isfinite(p.bias_m):
            problems.append(f"{board}: bias_m이 유한한 수가 아님")
        if not (math.isfinite(p.sigma_m) and p.sigma_m >= 0):
            problems.append(f"{board}: sigma_m은 0 이상: {p.sigma_m}")
        if not 0 <= p.fail_rate < 1:
            problems.append(f"{board}: fail_rate는 0 이상 1 미만: {p.fail_rate}")
    if problems:
        raise NoiseConfigError(problems)
