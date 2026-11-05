"""벤치마크 앱(android/speech/speech-benchmark)에 모델·테스트 wav 넣기. adb 는 PATH 또는 Android SDK 기본 위치에서 찾는다.

    uv run python push_device.py                                # 공통 모델 + STT 후보 전부 + eval_data/audio
    uv run python push_device.py --stt sense-voice zipformer-ko --wavs eval_data/audio
    uv run python push_device.py --pkg com.nightingale.speech.nemotron --stt sense-voice --nemotron   # Nemotron 데모 앱
    uv run python push_device.py --pkg com.nightingale.staff --stt sense-voice --nemotron             # 간호사 앱

- 앱을 먼저 한 번 설치해야 /sdcard/Android/data/<패키지>/files 가 생긴다
- int8 파일이 있으면 fp32 는 넣지 않는다. 테스트 wav·README·변환 스크립트도 넣지 않는다
- Zipformer 핫워드용 bpe.vocab 과 terms.yaml 용어로 만든 hotwords.txt 를 같이 넣는다
"""

from __future__ import annotations

import argparse
import os
import shutil
import subprocess
from pathlib import Path

from dataset import load_terms
from engines import term_list
from engines.sherpa_diarization import EMBEDDING_MODELS, SEGMENTATION
from engines.sherpa_stt import MODELS_DIR, STT_MODELS, VAD_MODEL, _bpe_vocab

ROOT = Path(__file__).parent
PKG = "com.nightingale.speech.benchmark"
DEVICE_DIR = f"/sdcard/Android/data/{PKG}/files"
NEMOTRON_GGUF = MODELS_DIR / "Nemotron-3-Diarization.q8_0.gguf"
SKIP = {"test_wavs", "README.md", "LICENSE", "export-onnx.py", "run.sh", "show-onnx.py", "bpe.model"}


# PATH 에 없으면 Android SDK 기본 위치
ADB = shutil.which("adb") or str(Path(os.environ.get("LOCALAPPDATA", "")) / "Android/Sdk/platform-tools/adb.exe")


def adb(*args: str) -> None:
    print("adb", *args, flush=True)
    subprocess.run([ADB, *args], check=True)


def model_files(folder: Path) -> list[Path]:
    files = []
    for f in sorted(folder.iterdir()):
        if f.name in SKIP or f.suffix == ".py" or f.name.endswith(".sh"):
            continue
        if f.suffix == ".onnx" and ".int8." not in f.name and (folder / f.name.replace(".onnx", ".int8.onnx")).exists():
            continue  # int8 이 있으면 fp32 는 뺀다
        files.append(f)
    return files


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--stt", nargs="*", default=[m for m in STT_MODELS if m != "whisper-medium"])
    ap.add_argument("--wavs", type=Path, default=ROOT / "eval_data" / "audio")
    ap.add_argument("--pkg", default=PKG, help="모델을 넣을 앱 패키지 (기본: 벤치마크 앱)")
    ap.add_argument("--nemotron", action="store_true", help="Nemotron 3 Diarization GGUF 도 넣는다 (download_models.py nemotron-diar)")
    a = ap.parse_args()
    device_dir = f"/sdcard/Android/data/{a.pkg}/files"

    adb("shell", "mkdir", "-p", f"{device_dir}/models", f"{device_dir}/wavs")
    for f in [VAD_MODEL, *(MODELS_DIR / n for n in EMBEDDING_MODELS.values())]:
        adb("push", str(f), f"{device_dir}/models/")
    seg_dir = f"{device_dir}/models/{SEGMENTATION.parent.name}"
    adb("shell", "mkdir", "-p", seg_dir)
    adb("push", str(SEGMENTATION), f"{seg_dir}/")
    adb("shell", "chmod", "-R", "a+rX", seg_dir)  # adb 가 만든 폴더는 앱이 못 읽을 수 있다

    for name in a.stt:
        spec = STT_MODELS[name]
        folder = MODELS_DIR / spec.folder
        if spec.hotwords:
            _bpe_vocab(folder)
        dst = f"{device_dir}/models/{spec.folder}"
        adb("shell", "mkdir", "-p", dst)
        for f in model_files(folder):
            adb("push", str(f), f"{dst}/")
        adb("shell", "chmod", "-R", "a+rX", dst)

    hotwords = ROOT / "runs" / "hotwords.txt"
    hotwords.parent.mkdir(exist_ok=True)
    hotwords.write_text("\n".join(term_list(load_terms(ROOT / "eval_data" / "terms.yaml"))) + "\n", encoding="utf-8")
    adb("push", str(hotwords), f"{device_dir}/models/hotwords.txt")

    if a.nemotron:
        adb("push", str(NEMOTRON_GGUF), f"{device_dir}/models/")

    for wav in sorted(a.wavs.glob("*")) if a.wavs.exists() else []:
        adb("push", str(wav), f"{device_dir}/wavs/")


if __name__ == "__main__":
    main()
