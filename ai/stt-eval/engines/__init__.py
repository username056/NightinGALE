"""엔진 이름 → 인스턴스.

- sherpa 모델: engines/sherpa_stt.STT_MODELS 의 이름. "+hotwords" 를 붙이면 terms.yaml 용어로 문맥 편향
- whisper-1 기준점: "whisper-1", 용어 프롬프트를 주려면 "whisper-1+prompt"
- "@nemotron" 을 붙이면 VAD 대신 Nemotron 화자 분리 구간으로 나눠 인식 (diar-vad). 예: "sense-voice@nemotron"
"""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from dataset import Terms


def term_list(terms: Terms) -> list[str]:
    return list(dict.fromkeys(f for forms in terms.terms.values() for f in forms))


@lru_cache
def nemotron_diarizer(preset: str = "v3-offline"):
    """diar-vad STT 와 dialogue 화자 분리가 같은 인스턴스(같은 계산 결과)를 쓴다."""
    from engines.nemotron_diarization import NemotronDiarizer

    return NemotronDiarizer(preset)


def make_transcriber(name: str, terms: Terms, work_dir: Path, offline: bool = False, num_threads: int = 4):
    name, _, segmenter = name.partition("@")
    if segmenter:
        from engines.diar_vad import DiarVadTranscriber

        if segmenter != "nemotron":
            raise ValueError(f"모르는 구간 나누기: @{segmenter}. 가능: @nemotron")
        stt = make_transcriber(name, terms, work_dir, offline, num_threads)
        if not hasattr(stt, "transcribe_chunks"):
            raise ValueError(f"{name} 은 구간 입력(transcribe_chunks)을 지원하지 않는다")
        return DiarVadTranscriber(stt, nemotron_diarizer())

    base, _, opt = name.partition("+")
    if base == "whisper-1":
        from engines.whisper_api import WhisperApi

        if opt not in ("", "prompt"):
            raise ValueError(name)
        # Whisper 프롬프트는 224 토큰까지. 용어를 쉼표로 이어 앞부분만 쓴다
        prompt = ", ".join(term_list(terms))[:400] if opt else None
        return WhisperApi(prompt=prompt, offline=offline)

    from engines.sherpa_stt import STT_MODELS, SherpaTranscriber

    if base not in STT_MODELS or opt not in ("", "hotwords"):
        raise ValueError(f"모르는 엔진: {name}. 가능: {', '.join(STT_MODELS)}, whisper-1")
    hotwords = None
    if opt:
        work_dir.mkdir(parents=True, exist_ok=True)
        path = work_dir / "hotwords.txt"
        path.write_text("\n".join(term_list(terms)) + "\n", encoding="utf-8")
        hotwords = str(path)
    return SherpaTranscriber(base, num_threads=num_threads, hotwords_file=hotwords)
