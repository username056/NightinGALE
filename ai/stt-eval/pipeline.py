"""녹음 한 건 → CaptureResult. Android speech-core 처리 순서와 같다 (기획서 7장 Phase C).

16kHz 모노 → VAD·STT → (DIALOGUE) 화자 분리 → 병합 → 역할 배정 → 변환 규칙
ProcessingTrace 는 기기 내부·평가용이라 서버로 보내지 않는다. keep_text=False 면 전사 원문을 남기지 않는다.
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field
from datetime import datetime

import numpy as np

from contract import CaptureResult, Mode, Segment
from engines.sherpa_diarization import cluster_embeddings
from merge import attach_clusters
from role_assign import DEFAULT_THRESHOLD, RoleAssignment, assign_roles
from to_capture import to_capture


@dataclass
class ProcessingTrace:
    stt: str
    diarizer: str | None
    timing: dict[str, float] = field(default_factory=dict)
    clusters: int = 0
    role: RoleAssignment | None = None
    segments: list[Segment] = field(default_factory=list)   # keep_text=False 면 text·tokens 를 비운 구간


def process(
    audio: np.ndarray,
    mode: Mode,
    captured_at: datetime,
    transcriber,
    diarizer=None,
    embedder=None,
    nurse_embedding: np.ndarray | None = None,
    threshold: float = DEFAULT_THRESHOLD,
    keep_text: bool = True,
) -> tuple[CaptureResult, ProcessingTrace]:
    trace = ProcessingTrace(transcriber.name, getattr(diarizer, "name", None))
    t = time.perf_counter()
    segs = transcriber.transcribe(audio)
    trace.timing["stt"] = time.perf_counter() - t

    embeddings = {}
    if mode is Mode.DIALOGUE:
        if diarizer is None:
            raise ValueError("DIALOGUE 는 화자 분리가 필요하다")
        t = time.perf_counter()
        diar = diarizer.diarize(audio)
        trace.timing["diarization"] = time.perf_counter() - t
        trace.clusters = len({d.cluster for d in diar})
        segs = attach_clusters(segs, diar)
        if embedder is not None and nurse_embedding is not None:
            t = time.perf_counter()
            embeddings = cluster_embeddings(audio, diar, embedder)
            trace.timing["embedding"] = time.perf_counter() - t

    trace.role = assign_roles(segs, mode, embeddings, nurse_embedding, threshold)
    trace.segments = segs if keep_text else [Segment(s.start, s.end, "", s.cluster) for s in segs]
    return to_capture(segs, trace.role, captured_at), trace
