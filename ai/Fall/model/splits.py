"""피험자 단위 분할. 같은 사람의 창이 학습과 평가에 함께 들어가지 않게 한다."""

from __future__ import annotations

import numpy as np
from sklearn.model_selection import GroupKFold


def subject_folds(subject: np.ndarray, n_splits: int = 10) -> np.ndarray:
    """창마다 바깥 fold 번호. GroupKFold 는 무작위가 아니라 크기 균형으로 배정하므로 항상 같은 결과."""
    fold = np.full(len(subject), -1, np.int8)
    for k, (_, test) in enumerate(GroupKFold(n_splits).split(subject, groups=subject)):
        fold[test] = k
    return fold


def inner_val(subject: np.ndarray, n_splits: int = 9) -> np.ndarray:
    """학습 창 중 조기 종료용 검증 창 마스크 (학습 피험자의 약 1/n_splits)."""
    _, val = next(GroupKFold(n_splits).split(subject, groups=subject))
    mask = np.zeros(len(subject), bool)
    mask[val] = True
    return mask
