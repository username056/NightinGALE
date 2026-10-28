"""규칙 기준선, Random Forest, MiniRocket. 모두 fit(X, y, subject) / predict(X) → 점수 [N]."""

from __future__ import annotations

import numpy as np
from sklearn.ensemble import RandomForestClassifier
from sklearn.linear_model import LogisticRegression
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

from ..features import FEATURE_NAMES, channels, features

MAG_MAX, TILT = FEATURE_NAMES.index("mag_max"), FEATURE_NAMES.index("tilt")


class Rule:
    """FALL_LIKE = (mag_max > 2.5g) AND (tilt > 30°). 학습 없음, 점수는 0 또는 1."""

    def __init__(self, seed: int = 0, mag_g: float = 2.5, tilt_deg: float = 30.0):
        self.mag_g, self.tilt_deg = mag_g, tilt_deg

    def fit(self, X, y, subject):
        return self

    def predict(self, X):
        F = features(X)
        return ((F[:, MAG_MAX] > self.mag_g) & (F[:, TILT] > self.tilt_deg)).astype(np.float32)


class RF:
    def __init__(self, seed: int = 42, n_estimators: int = 200, max_depth: int = 12, min_samples_leaf: int = 2):
        self.clf = RandomForestClassifier(
            n_estimators=n_estimators, max_depth=max_depth, min_samples_leaf=min_samples_leaf,
            class_weight="balanced", random_state=seed, n_jobs=-1,
        )

    def fit(self, X, y, subject):
        self.clf.fit(features(X), y)
        return self

    def predict(self, X):
        return self.clf.predict_proba(features(X))[:, 1].astype(np.float32)


class MiniRocketLR:
    """MiniRocket 변환(학습 없음, 약 1만 특징) + 표준화 + 로지스틱 회귀.

    neg_per_pos: 학습 때 음성 창을 양성의 이 배수만큼만 무작위로 사용(메모리·시간). None 이면 전부.
    평가는 항상 전체 창.
    """

    def __init__(self, seed: int = 0, n_kernels: int = 10_000, C: float = 0.1, neg_per_pos: int | None = None):
        from aeon.transformations.collection.convolution_based import MiniRocket
        self.seed, self.neg_per_pos = seed, neg_per_pos
        self.rocket = MiniRocket(n_kernels=n_kernels, random_state=seed, n_jobs=-1)
        self.clf = make_pipeline(
            StandardScaler(),
            LogisticRegression(C=C, class_weight="balanced", max_iter=2000),
        )

    def _transform(self, X, batch: int = 20_000):
        C = channels(X).astype(np.float64)
        return np.concatenate([self.rocket.transform(C[i:i + batch]).astype(np.float32)
                               for i in range(0, len(C), batch)])

    def fit(self, X, y, subject):
        idx = np.arange(len(y))
        if self.neg_per_pos:
            rng = np.random.default_rng(self.seed)
            pos, neg = idx[y == 1], idx[y == 0]
            neg = rng.choice(neg, min(len(neg), self.neg_per_pos * len(pos)), replace=False)
            idx = np.sort(np.r_[pos, neg])
        self.rocket.fit(channels(X[idx]).astype(np.float64))
        self.clf.fit(self._transform(X[idx]), y[idx])
        return self

    def predict(self, X):
        return self.clf.predict_proba(self._transform(X))[:, 1].astype(np.float32)
