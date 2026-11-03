"""엔진 구간 → /api/captures 발화 목록 변환 (기획서 5장). Android speech-core 와 같은 규칙이어야 한다.

- 빈 발화(공백만) 제거. 남은 발화가 없으면 NoSpeechDetected
- 시작 시각 순 정렬. 같은 화자(역할·클러스터 모두 같음)의 연속 구간은 간격이 MERGE_GAP_SEC 이하이면 하나로 합친다
- sequence 는 병합 후 배열 순서대로 1부터. startMs·endMs 는 병합한 구간의 시작·끝을 가장 가까운 ms 로 (floor(x + 0.5))
- speakerLabel 은 화자 분리 클러스터 + 1 (SPEAKER_1 부터). DICTATION 은 클러스터가 없어 SPEAKER_1
- confidence 는 쓰는 sherpa 모델이 주지 않아 None
- 역할을 휴리스틱으로 정했으면 모든 발화를 lowConfidenceSpeakerIndexes 에 넣는다
  (NURSE 가 틀리면 PATIENT·OTHER 도 같이 틀리기 때문)
"""

from __future__ import annotations

import math
import re
from collections.abc import Sequence
from datetime import datetime, timezone

from contract import CaptureResult, NoSpeechDetected, Segment, Utterance
from role_assign import RoleAssignment

MERGE_GAP_SEC = 1.0

_SPACES = re.compile(r"\s+")


def speaker_label(cluster: int | None) -> str:
    return f"SPEAKER_{(cluster or 0) + 1}"


def _ms(sec: float) -> int:
    return max(0, math.floor(sec * 1000 + 0.5))


def to_capture(
    segments: Sequence[Segment],
    assignment: RoleAssignment,
    captured_at: datetime,
    merge_gap: float = MERGE_GAP_SEC,
) -> CaptureResult:
    if captured_at.tzinfo is None:
        raise ValueError("captured_at 은 시간대가 있어야 한다")

    merged: list[list] = []  # [role, cluster, start, end, text]
    for s in sorted(segments, key=lambda s: s.start):
        text = _SPACES.sub(" ", s.text).strip()
        if not text:
            continue
        role = assignment.role_of(s.cluster)
        last = merged[-1] if merged else None
        if last and (last[0], last[1]) == (role, s.cluster) and s.start - last[3] <= merge_gap:
            last[3] = max(last[3], s.end)
            last[4] += " " + text
        else:
            merged.append([role, s.cluster, s.start, s.end, text])
    if not merged:
        raise NoSpeechDetected

    utterances = [
        Utterance(i, speaker_label(cluster), role, text, _ms(start), _ms(end))
        for i, (role, cluster, start, end, text) in enumerate(merged, 1)
    ]
    low = list(range(len(utterances))) if assignment.low_confidence else []
    return CaptureResult(captured_at.astimezone(timezone.utc), utterances, low)
