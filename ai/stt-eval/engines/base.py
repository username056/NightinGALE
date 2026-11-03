"""엔진 인터페이스. 후보 모델은 이 세 가지 중 필요한 것을 구현한다 (S15P31C101-510, -511).

- 입력 오디오는 16kHz 모노 float32 (-1~1)
- 반환 시각은 녹음 시작 기준 초
"""

from __future__ import annotations

from typing import Protocol

import numpy as np

from contract import Segment

SAMPLE_RATE = 16_000


class Transcriber(Protocol):
    name: str

    def transcribe(self, audio: np.ndarray) -> list[Segment]:
        """cluster 는 비워 둔다."""
        ...


class Diarizer(Protocol):
    name: str

    def diarize(self, audio: np.ndarray) -> list[Segment]:
        """text 는 비워 두고 start, end, cluster 만 채운다."""
        ...


class SpeakerEmbedder(Protocol):
    name: str

    def embed(self, audio: np.ndarray) -> np.ndarray:
        """간호사 음성 등록과 클러스터 대표값에 같은 모델을 쓴다."""
        ...
