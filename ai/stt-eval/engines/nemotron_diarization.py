"""Nemotron 3 Diarization 화자 분리 (S15P31C101-542). Android 와 같은 NeMo-Speech.cpp C API(diar.h)를 ctypes 로 부른다.

- 모델: Nemotron-3-Diarization.q8_0.gguf, 런타임: NeMo-Speech.cpp v0.3.0 CPU 빌드 (download_models.py nemotron-diar nemo-speech)
- 스트리밍 + v3-offline preset (30.4초 버퍼). nemo_speech_diar_offline_f32 는 길이 제한이 있어 긴 녹음에서 실패한다
- 구간은 C API 의 nemo_speech_diar_segments 대신 프레임 확률을 받아 speaker_turns.probs_to_segments 로 만든다
- CPU 스레드는 런타임 기본값 4 (C API 로 바꿀 수 없음). Fold5 SpeechConfig.numThreads 와 같다
- 화자 번호(cluster)는 처음 말한 순서. 녹음 안에서만 유효하다
"""

from __future__ import annotations

import ctypes
import os
import sys
import time
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np

from contract import Segment
from engines.base import SAMPLE_RATE
from speaker_turns import THRESHOLD, probs_to_segments

MODELS_DIR = Path(__file__).parents[1] / "models"
GGUF = MODELS_DIR / "Nemotron-3-Diarization.q8_0.gguf"
RUNTIME_VERSION = "0.3.0"
RUNTIME_PLATFORM = {"win32": "windows-x86_64", "linux": "linux-x86_64", "darwin": "macos-aarch64"}.get(sys.platform, "")
RUNTIME_DIR = MODELS_DIR / f"nemo-speech-{RUNTIME_VERSION}-{RUNTIME_PLATFORM}-cpu"
_LIB_NAME = {"win32": "bin/nemo_speech_asr_c.dll", "darwin": "lib/libnemo_speech_asr_c.dylib"}.get(
    sys.platform, "lib/libnemo_speech_asr_c.so")


class _ModelConfig(ctypes.Structure):
    _fields_ = [
        ("size", ctypes.c_size_t),
        ("model_path", ctypes.c_char_p),
        ("gpu", ctypes.c_int32),
        ("preset", ctypes.c_char_p),
        ("chunk_frames", ctypes.c_int32),
        ("right_context_frames", ctypes.c_int32),
        ("left_context_frames", ctypes.c_int32),
        ("fifo_frames", ctypes.c_int32),
        ("spkcache_frames", ctypes.c_int32),
        ("update_period_frames", ctypes.c_int32),
    ]


_lib = None


def _load_lib() -> ctypes.CDLL:
    global _lib
    if _lib is not None:
        return _lib
    path = RUNTIME_DIR / _LIB_NAME
    if not path.exists():
        raise FileNotFoundError(f"{path} 없음. download_models.py nemo-speech")
    if sys.platform == "win32":
        os.add_dll_directory(str(path.parent))  # ggml*.dll 등 같은 폴더의 의존 DLL
    lib = ctypes.CDLL(str(path))
    p, i32, i64, st = ctypes.c_void_p, ctypes.c_int32, ctypes.c_int64, ctypes.c_int
    sigs = {
        "nemo_speech_asr_last_error": ([], ctypes.c_char_p),
        "nemo_speech_diar_create": ([ctypes.POINTER(_ModelConfig), ctypes.POINTER(p)], st),
        "nemo_speech_diar_destroy": ([p], None),
        "nemo_speech_diar_num_speakers": ([p], i32),
        "nemo_speech_diar_seconds_per_frame": ([p], ctypes.c_double),
        "nemo_speech_diar_stream_open": ([p, ctypes.POINTER(p)], st),
        "nemo_speech_diar_stream_push_f32": ([p, ctypes.POINTER(ctypes.c_float), ctypes.c_size_t, i32], st),
        "nemo_speech_diar_stream_finish": ([p], st),
        "nemo_speech_diar_stream_close": ([p], None),
        "nemo_speech_diar_frame_count": ([p], i64),
        "nemo_speech_diar_frame_probs_start": ([p], i64),
        "nemo_speech_diar_frame_probs": ([p, ctypes.POINTER(ctypes.c_float), ctypes.c_size_t], st),
    }
    for name, (args, res) in sigs.items():
        fn = getattr(lib, name)
        fn.argtypes, fn.restype = args, res
    _lib = lib
    return lib


def _check(status: int, what: str) -> None:
    if status != 0:
        err = _lib.nemo_speech_asr_last_error()
        raise RuntimeError(f"{what} 실패 (status {status}): {err.decode('utf-8', 'replace') if err else ''}")


@dataclass
class NemotronDiarizer:
    """Diarizer 구현. 같은 오디오는 한 번만 계산한다 (diar-vad 에서 STT 와 화자 분리가 같은 결과를 쓴다)."""
    preset: str = "v3-offline"
    threshold: float = THRESHOLD
    timing: dict[str, float] = field(default_factory=dict)

    def __post_init__(self):
        self.name = f"nemotron-{self.preset}"
        lib = _load_lib()
        if not GGUF.exists():
            raise FileNotFoundError(f"{GGUF} 없음. download_models.py nemotron-diar")
        cfg = _ModelConfig(ctypes.sizeof(_ModelConfig), str(GGUF).encode(), -1, self.preset.encode(),
                           0, 0, -1, 0, 0, 0)  # 0·-1 은 preset 값 유지
        self._model = ctypes.c_void_p()
        t = time.perf_counter()
        _check(lib.nemo_speech_diar_create(ctypes.byref(cfg), ctypes.byref(self._model)), "nemo_speech_diar_create")
        self.load_sec = time.perf_counter() - t
        self.model_mb = GGUF.stat().st_size / 1e6
        self._cache: dict[tuple, list[Segment]] = {}

    def frame_probs(self, audio: np.ndarray) -> tuple[np.ndarray, float]:
        """(프레임 수, 화자 수) 확률과 프레임 길이(초)."""
        lib, audio = _lib, np.ascontiguousarray(audio, dtype=np.float32)
        stream = ctypes.c_void_p()
        _check(lib.nemo_speech_diar_stream_open(self._model, ctypes.byref(stream)), "nemo_speech_diar_stream_open")
        try:
            ptr = audio.ctypes.data_as(ctypes.POINTER(ctypes.c_float))
            _check(lib.nemo_speech_diar_stream_push_f32(stream, ptr, audio.size, SAMPLE_RATE), "stream_push_f32")
            _check(lib.nemo_speech_diar_stream_finish(stream), "stream_finish")
            n_spk = lib.nemo_speech_diar_num_speakers(self._model)
            start = lib.nemo_speech_diar_frame_probs_start(stream)
            n = lib.nemo_speech_diar_frame_count(stream) - start
            if start != 0:  # 약 20분 넘는 녹음. 앞부분 확률이 버려져 프레임 시각이 어긋난다
                raise RuntimeError(f"프레임 확률이 {start} 프레임부터만 남아 있다 (녹음이 너무 김)")
            out = np.zeros(n * n_spk, dtype=np.float32)
            _check(lib.nemo_speech_diar_frame_probs(stream, out.ctypes.data_as(ctypes.POINTER(ctypes.c_float)),
                                                    out.size), "frame_probs")
        finally:
            lib.nemo_speech_diar_stream_close(stream)
        return out.reshape(n, n_spk), lib.nemo_speech_diar_seconds_per_frame(self._model)

    def diarize(self, audio: np.ndarray) -> list[Segment]:
        key = (audio.size, float(audio[::997].sum()))
        if key not in self._cache:
            t = time.perf_counter()
            probs, frame_sec = self.frame_probs(audio)
            self.timing = {"diarization": time.perf_counter() - t}
            self._cache = {key: probs_to_segments(probs, frame_sec, self.threshold)}
        return self._cache[key]

    def close(self) -> None:
        if self._model:
            _lib.nemo_speech_diar_destroy(self._model)
            self._model = ctypes.c_void_p()

    def __del__(self):
        try:
            self.close()
        except Exception:
            pass
