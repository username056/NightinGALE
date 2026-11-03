"""오디오 읽기: 어떤 형식이든 16kHz 모노 float32 로. 앱 녹음 형식(-316 미정)이 m4a 여도 평가할 수 있게 ffmpeg 를 대안으로 둔다."""

from __future__ import annotations

import io
import subprocess
from pathlib import Path

import numpy as np
import soundfile as sf
import soxr

from engines.base import SAMPLE_RATE


def load(path: Path) -> np.ndarray:
    try:
        x, sr = sf.read(path, dtype="float32", always_2d=True)
    except sf.LibsndfileError:
        return _ffmpeg(path)
    x = x.mean(axis=1)
    if sr != SAMPLE_RATE:
        x = soxr.resample(x, sr, SAMPLE_RATE)
    return x.astype(np.float32)


def _ffmpeg(path: Path) -> np.ndarray:
    out = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", str(path), "-ac", "1", "-ar", str(SAMPLE_RATE), "-f", "f32le", "-"],
        check=True, capture_output=True,
    ).stdout
    return np.frombuffer(out, dtype=np.float32).copy()


def wav_bytes(audio: np.ndarray) -> bytes:
    """API 전송·캐시 키용 16kHz 모노 16bit wav."""
    buf = io.BytesIO()
    sf.write(buf, audio, SAMPLE_RATE, format="WAV", subtype="PCM_16")
    return buf.getvalue()


def duration(audio: np.ndarray) -> float:
    return len(audio) / SAMPLE_RATE
