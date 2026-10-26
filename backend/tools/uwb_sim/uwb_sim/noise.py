"""거리 측정 오차 모델.

LOS: 측정값 = 정답 거리 + 편향 + 가우시안 잡음 → cm 단위 반올림 → fail_rate 확률로 실패.
NLOS: 장애물마다 추가 실패 확률을 적용하고, 지수분포 초과 거리를 정답 거리에 더한 뒤 LOS 모델에 넣는다.
파라미터 이름은 개발 계획서 10.1 측정 항목(평균 편향, 표준편차, 성공률)에 맞춘다.
"""

from __future__ import annotations

import json
import math
import random
from collections.abc import Sequence
from dataclasses import dataclass
from pathlib import Path

from .model import BOARDS, Layout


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


@dataclass(frozen=True)
class NlosParams:
    excess_mean_m: float  # 초과 거리(지수분포)의 평균
    fail_rate: float  # LOS 실패율에 더해지는 추가 실패 확률


@dataclass(frozen=True)
class NlosNoise:
    config_version: str
    unit: str
    obstacles: dict[str, NlosParams]  # 키는 장애물 종류(Wall.kind, "body")


def measure(
    true_distance_m: float,
    los: LosParams,
    obstacles: Sequence[str],
    nlos: NlosNoise,
    rng: random.Random,
) -> float | None:
    """장애물(obstacles)에 가린 측정값(m). 실패면 None. 장애물이 없으면 measure_los()와 같다.

    장애물이 여럿이면 초과 거리는 더하고 실패 확률은 각각 따로 적용한다.
    """
    params = [nlos.obstacles[kind] for kind in obstacles]
    for p in params:
        if rng.random() < p.fail_rate:
            return None
    excess = sum(rng.expovariate(1 / p.excess_mean_m) for p in params if p.excess_mean_m > 0)
    return measure_los(true_distance_m + excess, los, rng)


def load_nlos_noise(path: str | Path) -> NlosNoise:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    noise = NlosNoise(
        config_version=data["config_version"],
        unit=data["unit"],
        obstacles={kind: NlosParams(**p) for kind, p in data["obstacles"].items()},
    )
    validate_nlos(noise)
    return noise


def validate_nlos(noise: NlosNoise) -> None:
    problems: list[str] = []
    if noise.unit != "m":
        problems.append(f"unit은 m이어야 함: {noise.unit}")
    for kind, p in noise.obstacles.items():
        if not (math.isfinite(p.excess_mean_m) and p.excess_mean_m >= 0):
            problems.append(f"{kind}: excess_mean_m은 0 이상: {p.excess_mean_m}")
        if not 0 <= p.fail_rate < 1:
            problems.append(f"{kind}: fail_rate는 0 이상 1 미만: {p.fail_rate}")
    if problems:
        raise NoiseConfigError(problems)


def check_wall_kinds(layout: Layout, nlos: NlosNoise) -> None:
    """레이아웃의 벽 종류가 모두 NLOS 파라미터에 있는지 확인."""
    missing = sorted({w.kind for w in layout.space.walls} - set(nlos.obstacles))
    if missing:
        raise NoiseConfigError([f"벽 종류 {kind}의 NLOS 파라미터가 없음" for kind in missing])
