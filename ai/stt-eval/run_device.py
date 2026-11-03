"""Fold5 벤치마크를 adb 로 모델마다 차례로 실행하고 결과를 가져온다. 화면 조작 없이 돈다.

    uv run python run_device.py --wav case01.wav --stt SENSE_VOICE ZIPFORMER_KO --repeats 3
    uv run python compare_device.py runs/device/*.json

- 먼저 push_device.py 로 모델·wav 를 넣고, 벤치마크 앱(android/speech)을 설치해 둔다
- 모델마다 앱을 새로 띄워(am start -S) 이전 모델이 메모리에 남지 않게 한다
- 측정 중에는 충전기를 빼고 화면을 켜 둔다 (배터리·발열 값)
"""

from __future__ import annotations

import argparse
import subprocess
import time
from pathlib import Path

from push_device import ADB, DEVICE_DIR, PKG

ROOT = Path(__file__).parent
STATUS = f"{DEVICE_DIR}/results/last_status.txt"


def adb(*args: str, check: bool = True) -> str:
    return subprocess.run([ADB, *args], check=check, capture_output=True, text=True, encoding="utf-8").stdout.strip()


def run_one(a, stt: str) -> str:
    adb("shell", "rm", "-f", STATUS, check=False)
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP", check=False)
    adb("shell", "am", "start", "-S", "-n", f"{PKG}/.MainActivity",
        "--es", "stt", stt, "--es", "wav", a.wav, "--es", "mode", a.mode, "--es", "embedding", a.embedding,
        "--ef", "cluster", str(a.cluster), "--ef", "shift", str(a.shift), "--ei", "repeats", str(a.repeats), "--ei", "threads", str(a.threads))
    t = time.time()
    while time.time() - t < a.timeout:
        time.sleep(5)
        status = adb("shell", "cat", STATUS, check=False)
        if status.startswith(("ok ", "fail ")):
            return status
    return "fail 시간 초과"


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--stt", nargs="+", required=True, help="Android SttModel 이름. 예: SENSE_VOICE WHISPER_SMALL")
    ap.add_argument("--wav", required=True)
    ap.add_argument("--mode", default="DIALOGUE")
    ap.add_argument("--embedding", default="RESNET34")
    ap.add_argument("--cluster", type=float, default=0.5)
    ap.add_argument("--shift", type=float, default=0.25, help="화자 분리 창 이동 비율")
    ap.add_argument("--repeats", type=int, default=3)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--timeout", type=int, default=1800, help="모델 하나당 최대 초")
    ap.add_argument("--out", type=Path, default=ROOT / "runs" / "device")
    a = ap.parse_args()

    a.out.mkdir(parents=True, exist_ok=True)
    for stt in a.stt:
        t = time.time()
        status = run_one(a, stt)
        print(f"{stt:18} {time.time() - t:6.0f}s  {status}", flush=True)
        if status.startswith("ok "):
            adb("pull", f"{DEVICE_DIR}/results/{status[3:]}", str(a.out))


if __name__ == "__main__":
    main()
