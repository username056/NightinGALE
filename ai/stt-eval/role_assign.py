"""화자 역할 배정 (기획서 5장). Android speech-core 와 같은 규칙이어야 한다 (parity/capture_cases.json).

DIALOGUE
1. 간호사 등록 임베딩과 가장 비슷한 클러스터가 임계값 이상이면 NURSE
2. 아니면 휴리스틱: 질문형 문장 비율이 가장 높은 클러스터, 없거나 동률이면 첫 발화자를 NURSE. 이때 low_confidence
3. 나머지 중 발화 시간이 가장 긴 클러스터 → PATIENT
4. 그 외 → OTHER (의사·보호자 등 제3자)
- 불확실하다고 OTHER 로 보내지 않는다. 환자 발화가 OTHER 가 되면 서버의 환자 호소·식별(-313)에서 빠진다
- 배정 결과에 없는 클러스터는 UNKNOWN. 휴리스틱으로 정한 역할은 그대로 두고 low_confidence 로만 표시한다

DICTATION: 모든 발화 NURSE
"""

from __future__ import annotations

import re
from collections.abc import Mapping, Sequence
from dataclasses import dataclass, field

import numpy as np

from contract import Mode, Segment, Speaker

# 등록 음성 유사도 임계값. 임베딩 모델에 따라 달라 M3 평가에서 정한다
DEFAULT_THRESHOLD = 0.5

# 문장 끝 질문형 어미 또는 의문사. 문장부호가 없는 엔진(Zipformer)도 있어 '?' 만 보지 않는다
# '주세요'는 요청이라 뺀다 (의사·환자도 자주 씀)
_QUESTION_END = re.compile(r"(\?|까요?|나요|가요|(?<!주)세요|셨어요|습니까|는지요)[\s.!?]*$")
_QUESTION_WORD = re.compile(r"(어디|언제|어떻게|어떠|얼마나|몇|무슨|뭐|왜|괜찮으)")


@dataclass
class RoleAssignment:
    roles: dict[int, Speaker]                  # 클러스터 → 역할. DICTATION 은 비어 있음
    method: str                                # "dictation" | "enrolled" | "heuristic"
    nurse_similarity: dict[int, float] = field(default_factory=dict)  # 추적·평가용

    @property
    def low_confidence(self) -> bool:
        return self.method == "heuristic"

    def role_of(self, cluster: int | None) -> Speaker:
        return Speaker.NURSE if self.method == "dictation" else self.roles.get(cluster, Speaker.UNKNOWN)


def is_question(text: str) -> bool:
    t = text.strip()
    return bool(_QUESTION_END.search(t) or _QUESTION_WORD.search(t))


def _cosine(a: np.ndarray, b: np.ndarray) -> float:
    a, b = np.asarray(a, dtype=np.float64), np.asarray(b, dtype=np.float64)
    return float(a @ b / (np.linalg.norm(a) * np.linalg.norm(b) + 1e-12))


def assign_roles(
    segments: Sequence[Segment],
    mode: Mode,
    cluster_embeddings: Mapping[int, np.ndarray] | None = None,
    nurse_embedding: np.ndarray | None = None,
    threshold: float = DEFAULT_THRESHOLD,
) -> RoleAssignment:
    if mode is Mode.DICTATION:
        return RoleAssignment({}, "dictation")
    if any(s.cluster is None for s in segments):
        raise ValueError("DIALOGUE 구간은 모두 클러스터가 있어야 한다")

    ordered = sorted(segments, key=lambda s: s.start)
    clusters = list(dict.fromkeys(s.cluster for s in ordered))  # 첫 발화 순
    if not clusters:
        return RoleAssignment({}, "heuristic")

    sims = {}
    if nurse_embedding is not None and cluster_embeddings:
        sims = {c: _cosine(cluster_embeddings[c], nurse_embedding) for c in clusters if c in cluster_embeddings}

    if sims and max(sims.values()) >= threshold:
        nurse, method = max(sims, key=sims.get), "enrolled"
    else:
        ratio = {}
        for c in clusters:
            texts = [s.text for s in ordered if s.cluster == c and s.text.strip()]
            ratio[c] = sum(map(is_question, texts)) / len(texts) if texts else 0.0
        top = max(ratio.values())
        leaders = [c for c in clusters if ratio[c] == top]
        nurse = leaders[0] if top > 0 and len(leaders) == 1 else clusters[0]
        method = "heuristic"

    roles = {nurse: Speaker.NURSE}
    rest = [c for c in clusters if c != nurse]
    if rest:
        def amount(c):  # 발화 시간, 같으면 글자 수. 동률이면 먼저 말한 쪽 (max 는 첫 최대값을 고름)
            segs = [s for s in ordered if s.cluster == c]
            return sum(s.end - s.start for s in segs), sum(len(s.text.strip()) for s in segs)

        patient = max(rest, key=amount)
        roles |= {c: Speaker.PATIENT if c == patient else Speaker.OTHER for c in rest}
    return RoleAssignment(roles, method, sims)
