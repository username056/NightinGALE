"""후보 모델 등록. 모든 모델은 fit(X, y, subject) / predict(X) → 점수 [N] (X 는 원시 3축 [N, 40, 3])."""

from __future__ import annotations

SEEDED = {"cnn", "tcn"}   # 초기값에 따라 결과가 흔들려 시드 여러 개로 돌리는 모델


def make(name: str, seed: int = 0):
    if name == "rule":
        from .classic import Rule
        return Rule()
    if name == "rf":
        from .classic import RF
        return RF()
    if name == "minirocket":
        from .classic import MiniRocketLR
        return MiniRocketLR(seed=seed)
    if name in ("cnn", "tcn"):
        from .nn import NNModel
        return NNModel(name, seed=seed)
    raise ValueError(f"알 수 없는 모델: {name}")
