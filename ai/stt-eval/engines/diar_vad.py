"""diar-vad: VAD 대신 화자 분리 구간을 STT 입력으로 쓴다 (S15P31C101-542).

화자 분리 → merge_turns → 구간마다 STT. 구간이 한 사람 말이라 STT 결과 화자가 섞이지 않는다.
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field

import numpy as np

from contract import Segment
from engines.base import SAMPLE_RATE
from speaker_turns import merge_turns, turn_clips


@dataclass
class DiarVadTranscriber:
    """Transcriber 구현. stt 는 transcribe_chunks 가 있는 엔진(SherpaTranscriber)."""
    stt: object
    diarizer: object
    timing: dict[str, float] = field(default_factory=dict)

    def __post_init__(self):
        self.name = f"{self.stt.name}@{self.diarizer.name}"
        self.load_sec = getattr(self.stt, "load_sec", None)
        self.model_mb = getattr(self.stt, "model_mb", None)

    def transcribe(self, audio: np.ndarray) -> list[Segment]:
        t0 = time.perf_counter()
        turns = merge_turns(self.diarizer.diarize(audio))
        t1 = time.perf_counter()
        chunks = [(a / SAMPLE_RATE, audio[a:b]) for a, b in turn_clips(turns, audio.size, SAMPLE_RATE)]
        out = self.stt.transcribe_chunks(chunks)
        self.timing = {"diarization": t1 - t0, "stt": time.perf_counter() - t1}
        return out
