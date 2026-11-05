"""Nemotron 3 Diarization 프레임 확률 → 화자 구간 → STT 입력 구간 (S15P31C101-542). Android 와 같은 규칙 (parity/turn_cases.json).

1. probs_to_segments: 화자 채널마다 확률이 threshold 를 넘는 프레임이 이어지는 곳을 한 구간으로. 채널 번호가 곧 클러스터
   (채널은 처음 말한 순서). 말이 겹치면 구간도 겹친다
   - NeMo-Speech.cpp 의 nemo_speech_diar_segments 는 후처리(앞뒤 늘리기·짧은 쉼 메우기)를 0 으로 끌 수 없어 쓰지 않는다.
     기본 후처리는 두 발화를 한 구간으로 합쳐 SenseVoice 가 음절을 되풀이했다 (화자분리_Nemotron.md 4절)
2. merge_turns (diar-vad): 화자 구간을 VAD 대신 STT 입력으로 쓸 때. 같은 화자가 max_gap 이내로 이어 말하면 합치고,
   min_len 보다 짧은 구간은 버리고, max_len 보다 긴 구간은 자른다. 기본값은 Silero VAD 설정(VadParams)과 맞춤
3. turn_clips: STT 에 넣을 샘플 범위. 앞뒤로 CLIP_PAD_SEC 씩 늘리고 녹음 범위로 자른다
"""

from __future__ import annotations

import math
from collections.abc import Sequence

import numpy as np

from contract import Segment

THRESHOLD = 0.5
MAX_GAP_SEC = 0.3   # VadParams.min_silence
MIN_LEN_SEC = 0.2
MAX_LEN_SEC = 20.0  # VadParams.max_speech
CLIP_PAD_SEC = 0.1  # STT 에 넣을 때 구간 앞뒤에 더하는 여유
EPS = 1e-6         # 경계값 비교의 부동소수 오차 (1.3 - 1.0 = 0.30000000000000004). Kotlin 도 같은 값


def probs_to_segments(probs: np.ndarray, frame_sec: float, threshold: float = THRESHOLD) -> list[Segment]:
    """probs: (프레임 수, 화자 수). 시작 시각 순으로 정렬, 같으면 채널 순."""
    active = np.asarray(probs) > threshold
    out = []
    for spk in range(active.shape[1]):
        edges = np.diff(np.concatenate([[0], active[:, spk].astype(np.int8), [0]]))
        for a, b in zip(np.flatnonzero(edges == 1), np.flatnonzero(edges == -1)):
            out.append(Segment(round(a * frame_sec, 3), round(b * frame_sec, 3), "", spk))
    return sorted(out, key=lambda s: (s.start, s.cluster))


def merge_turns(diar: Sequence[Segment], max_gap: float = MAX_GAP_SEC, min_len: float = MIN_LEN_SEC,
                max_len: float = MAX_LEN_SEC) -> list[Segment]:
    merged: list[Segment] = []
    for d in sorted(diar, key=lambda s: (s.start, s.cluster)):
        last = merged[-1] if merged else None
        if last is not None and last.cluster == d.cluster and d.start - last.end <= max_gap + EPS:
            merged[-1] = Segment(last.start, max(last.end, d.end), "", last.cluster)
        else:
            merged.append(Segment(d.start, d.end, "", d.cluster))
    out = []
    for m in merged:
        if m.end - m.start < min_len - EPS:
            continue
        t = m.start
        while t < m.end - EPS:
            out.append(Segment(round(t, 3), round(min(m.end, t + max_len), 3), "", m.cluster))
            t += max_len
    return out


def turn_clips(turns: Sequence[Segment], n_samples: int, sample_rate: int,
               pad: float = CLIP_PAD_SEC) -> list[tuple[int, int]]:
    """[(시작 샘플, 끝 샘플)]. 가장 가까운 샘플로 반올림 (floor(x + 0.5), Kotlin 과 같게)."""
    def at(sec: float) -> int:
        return math.floor(sec * sample_rate + 0.5)

    return [(max(0, at(t.start - pad)), min(n_samples, at(t.end + pad))) for t in turns]
