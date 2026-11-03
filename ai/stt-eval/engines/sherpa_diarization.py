"""sherpa-onnx 화자 분리·화자 임베딩 (S15P31C101-513).

- 화자 분리: pyannote segmentation-3.0 + 화자 임베딩 + 군집. 화자 수를 모르므로 임계값 군집(num_clusters=-1)
- 화자 임베딩: 간호사 음성 등록과 클러스터 대표값에 같은 모델을 쓴다
"""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path

import numpy as np
import sherpa_onnx

from contract import Segment
from engines.base import SAMPLE_RATE

MODELS_DIR = Path(__file__).parents[1] / "models"
SEGMENTATION = MODELS_DIR / "sherpa-onnx-pyannote-segmentation-3-0" / "model.onnx"
EMBEDDING_MODELS = {
    "campplus": "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx",
    "resnet34": "wespeaker_en_voxceleb_resnet34_LM.onnx",
}
MAX_CENTROID_SEC = 30.0  # 클러스터 대표 임베딩에 쓰는 최대 길이


def _embedding_path(name: str) -> str:
    path = MODELS_DIR / EMBEDDING_MODELS[name]
    if not path.exists():
        raise FileNotFoundError(f"{path} 없음. download_models.py {name}")
    return str(path)


@dataclass
class SherpaEmbedder:
    """SpeakerEmbedder 구현."""
    model: str = "campplus"
    num_threads: int = 2

    def __post_init__(self):
        self.name = self.model
        cfg = sherpa_onnx.SpeakerEmbeddingExtractorConfig(model=_embedding_path(self.model),
                                                          num_threads=self.num_threads)
        self._ex = sherpa_onnx.SpeakerEmbeddingExtractor(cfg)

    def embed(self, audio: np.ndarray) -> np.ndarray:
        s = self._ex.create_stream()
        s.accept_waveform(SAMPLE_RATE, audio)
        s.input_finished()
        if not self._ex.is_ready(s):
            raise ValueError("음성이 너무 짧아 임베딩을 만들 수 없다")
        return np.asarray(self._ex.compute(s), dtype=np.float32)


@dataclass
class SherpaDiarizer:
    """Diarizer 구현. threshold 가 클수록 클러스터가 적게 나온다."""
    embedding: str = "campplus"
    threshold: float = 0.5
    num_speakers: int = -1
    min_duration_on: float = 0.3
    min_duration_off: float = 0.5
    window_shift: float = 0.25     # pyannote 분할 창 이동 비율. case01 에서 0.1 과 정확도 같고 2.4배 빠름. 0.5 는 역할 뒤바뀜
    num_threads: int = 4           # 주지 않으면 1개로 돈다
    timing: dict[str, float] = field(default_factory=dict)

    def __post_init__(self):
        self.name = f"pyannote+{self.embedding}@{self.threshold}" + (f"/shift{self.window_shift}" if self.window_shift != 0.25 else "")
        if not SEGMENTATION.exists():
            raise FileNotFoundError(f"{SEGMENTATION} 없음. download_models.py pyannote-seg")
        cfg = sherpa_onnx.OfflineSpeakerDiarizationConfig(
            segmentation=sherpa_onnx.OfflineSpeakerSegmentationModelConfig(
                pyannote=sherpa_onnx.OfflineSpeakerSegmentationPyannoteModelConfig(
                    model=str(SEGMENTATION), window_shift_ratio=self.window_shift),
                num_threads=self.num_threads,
            ),
            embedding=sherpa_onnx.SpeakerEmbeddingExtractorConfig(model=_embedding_path(self.embedding),
                                                                  num_threads=self.num_threads),
            clustering=sherpa_onnx.FastClusteringConfig(num_clusters=self.num_speakers, threshold=self.threshold),
            min_duration_on=self.min_duration_on,
            min_duration_off=self.min_duration_off,
        )
        if not cfg.validate():
            raise ValueError("화자 분리 설정 오류")
        self._sd = sherpa_onnx.OfflineSpeakerDiarization(cfg)

    def diarize(self, audio: np.ndarray) -> list[Segment]:
        result = self._sd.process(audio).sort_by_start_time()
        return [Segment(float(r.start), float(r.end), "", int(r.speaker)) for r in result]


def cluster_embeddings(audio: np.ndarray, diar: list[Segment], embedder) -> dict[int, np.ndarray]:
    """클러스터별 구간 오디오를 이어 붙여(최대 MAX_CENTROID_SEC) 임베딩 하나를 만든다."""
    out = {}
    for c in dict.fromkeys(s.cluster for s in diar):
        parts, total = [], 0.0
        for s in sorted((s for s in diar if s.cluster == c), key=lambda s: s.start - s.end):  # 긴 구간부터
            if total >= MAX_CENTROID_SEC:
                break
            parts.append(audio[int(s.start * SAMPLE_RATE):int(s.end * SAMPLE_RATE)])
            total += s.end - s.start
        try:
            out[c] = embedder.embed(np.concatenate(parts))
        except ValueError:
            continue  # 너무 짧은 클러스터는 등록 음성 비교에서 빠진다
    return out
