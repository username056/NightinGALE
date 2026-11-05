"""후보 모델 내려받기. sherpa-onnx GitHub 릴리스에서 받아 models/ 에 푼다 (git 제외).

    uv run python download_models.py              # 기본 후보 전부
    uv run python download_models.py sense-voice  # 일부만
    uv run python download_models.py --list

이름 목록은 2026-11-02 릴리스 자산 기준 (asr-models, speaker-segmentation-models, speaker-recongition-models).
Nemotron 3 Diarization(GGUF, HF 리비전 고정)과 NeMo-Speech.cpp 런타임(지금 OS 의 CPU 빌드)은 URL 을 직접 쓴다 (S15P31C101-542).
"""

from __future__ import annotations

import argparse
import shutil
import sys
import tarfile
import urllib.request
import zipfile
from pathlib import Path

MODELS_DIR = Path(__file__).parent / "models"
BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

# 이름 → (릴리스 태그, 파일). .tar.bz2 는 풀고, .onnx 는 그대로 둔다
CATALOG: dict[str, tuple[str, str]] = {
    # STT
    "sense-voice": ("asr-models", "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2"),
    "sense-voice-2509": ("asr-models", "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09.tar.bz2"),
    "zipformer-ko": ("asr-models", "sherpa-onnx-zipformer-korean-2024-06-24.tar.bz2"),
    "moonshine-tiny-ko": ("asr-models", "sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27.tar.bz2"),
    "whisper-small": ("asr-models", "sherpa-onnx-whisper-small.tar.bz2"),
    "whisper-turbo": ("asr-models", "sherpa-onnx-whisper-turbo.tar.bz2"),
    "dolphin-small": ("asr-models", "sherpa-onnx-dolphin-small-ctc-multi-lang-int8-2025-04-02.tar.bz2"),
    "qwen3-asr": ("asr-models", "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25.tar.bz2"),
    "whisper-medium": ("asr-models", "sherpa-onnx-whisper-medium.tar.bz2"),  # 1.9GB. 기본 목록에서 뺌
    # VAD
    "silero-vad": ("asr-models", "silero_vad.onnx"),
    # 화자 분리·임베딩
    "pyannote-seg": ("speaker-segmentation-models", "sherpa-onnx-pyannote-segmentation-3-0.tar.bz2"),
    "campplus": ("speaker-recongition-models", "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"),
    "resnet34": ("speaker-recongition-models", "wespeaker_en_voxceleb_resnet34_LM.onnx"),
}
_NEMO_SPEECH = {"win32": "windows-x86_64-cpu.zip", "linux": "linux-x86_64-cpu.tar.gz",
                "darwin": "macos-aarch64-cpu.tar.gz"}.get(sys.platform, "")
# 이름 → (URL 앞부분, 파일). .zip·.tar.gz 는 푼다
DIRECT: dict[str, tuple[str, str]] = {
    "nemotron-diar": ("https://huggingface.co/nvidia/Nemotron-3-Diarization/resolve/"
                      "f667ed73aee57d40cc39428eb768b4fd87a0a29e", "Nemotron-3-Diarization.q8_0.gguf"),  # 107MB
    "nemo-speech": ("https://github.com/NVIDIA/NeMo-Speech.cpp/releases/download/v0.3.0",
                    f"nemo-speech-0.3.0-{_NEMO_SPEECH}"),
}
OPTIONAL = {"whisper-medium", "sense-voice-2509"}  # 2509 는 광둥어 파인튜닝 모델이라 한국어를 yue 로 인식한다 (모델_선정.md 4.1절)


ARCHIVES = (".tar.bz2", ".tar.gz", ".zip")


def fetch(name: str) -> None:
    base, file = DIRECT[name] if name in DIRECT else (f"{BASE}/{CATALOG[name][0]}", CATALOG[name][1])
    ext = next((e for e in ARCHIVES if file.endswith(e)), "")
    target = MODELS_DIR / file.removesuffix(ext)
    if target.exists():
        print(f"[skip] {name}: {target.name}")
        return
    MODELS_DIR.mkdir(exist_ok=True)
    tmp = MODELS_DIR / (file + ".part")
    print(f"[get ] {name}: {file}", flush=True)
    with urllib.request.urlopen(f"{base}/{file}") as r, open(tmp, "wb") as f:
        shutil.copyfileobj(r, f, length=1 << 20)
    if ext == ".zip":
        with zipfile.ZipFile(tmp) as z:
            z.extractall(MODELS_DIR)
    elif ext:
        with tarfile.open(tmp, "r:*") as t:
            t.extractall(MODELS_DIR, filter="data")
    else:
        tmp.rename(target)
        return
    tmp.unlink()


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("names", nargs="*")
    p.add_argument("--list", action="store_true")
    a = p.parse_args()
    if a.list:
        for n, (_, f) in (CATALOG | DIRECT).items():
            print(f"{n:18} {f}{'  (선택)' if n in OPTIONAL else ''}")
        return
    names = a.names or [n for n in CATALOG | DIRECT if n not in OPTIONAL]
    unknown = set(names) - set(CATALOG) - set(DIRECT)
    if unknown:
        sys.exit(f"모르는 이름: {', '.join(sorted(unknown))}")
    for n in names:
        fetch(n)


if __name__ == "__main__":
    main()
