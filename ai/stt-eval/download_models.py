"""후보 모델 내려받기. sherpa-onnx GitHub 릴리스에서 받아 models/ 에 푼다 (git 제외).

    uv run python download_models.py              # 기본 후보 전부
    uv run python download_models.py sense-voice  # 일부만
    uv run python download_models.py --list

이름 목록은 2026-11-02 릴리스 자산 기준 (asr-models, speaker-segmentation-models, speaker-recongition-models).
"""

from __future__ import annotations

import argparse
import shutil
import sys
import tarfile
import urllib.request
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
OPTIONAL = {"whisper-medium", "sense-voice-2509"}  # 2509 는 한국어 샘플에서 언어를 yue 로 오인식(2026-11-02 확인)


def fetch(name: str) -> None:
    tag, file = CATALOG[name]
    target = MODELS_DIR / file.removesuffix(".tar.bz2")
    if target.exists():
        print(f"[skip] {name}: {target.name}")
        return
    MODELS_DIR.mkdir(exist_ok=True)
    tmp = MODELS_DIR / (file + ".part")
    print(f"[get ] {name}: {file}", flush=True)
    with urllib.request.urlopen(f"{BASE}/{tag}/{file}") as r, open(tmp, "wb") as f:
        shutil.copyfileobj(r, f, length=1 << 20)
    if file.endswith(".tar.bz2"):
        with tarfile.open(tmp, "r:bz2") as t:
            t.extractall(MODELS_DIR, filter="data")
        tmp.unlink()
    else:
        tmp.rename(target)


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("names", nargs="*")
    p.add_argument("--list", action="store_true")
    a = p.parse_args()
    if a.list:
        for n, (_, f) in CATALOG.items():
            print(f"{n:18} {f}{'  (선택)' if n in OPTIONAL else ''}")
        return
    names = a.names or [n for n in CATALOG if n not in OPTIONAL]
    unknown = set(names) - set(CATALOG)
    if unknown:
        sys.exit(f"모르는 이름: {', '.join(sorted(unknown))}")
    for n in names:
        fetch(n)


if __name__ == "__main__":
    main()
