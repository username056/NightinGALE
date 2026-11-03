"""Fold5 벤치마크 결과와 PC 결과 비교 (S15P31C101-517).

    adb pull /sdcard/Android/data/com.nightingale.speech.benchmark/files/results runs/device
    uv run python compare_device.py runs/device/*.json --wavs eval_data/audio

같은 wav·같은 모델·같은 모드를 PC 에서 pipeline.process 로 돌려 발화 텍스트를 맞춰 본다.
- 텍스트: 기기와 PC 의 이어 붙인 텍스트 사이 CER (0 이면 완전히 같음)
- 화자: 발화 수와 화자 순서가 같은지. 등록 음성은 기기에만 있어 DIALOGUE 는 둘 다 휴리스틱으로 비교한다
"""

from __future__ import annotations

import argparse
import json
from datetime import datetime, timezone
from pathlib import Path

import audio
from contract import Mode, to_json
from metrics import cer
from pipeline import process

# Android SttModel / EmbeddingModel 이름 → PC 엔진 이름
STT = {
    "SENSE_VOICE": "sense-voice", "ZIPFORMER_KO": "zipformer-ko", "MOONSHINE_TINY_KO": "moonshine-tiny-ko",
    "WHISPER_SMALL": "whisper-small", "WHISPER_TURBO": "whisper-turbo", "DOLPHIN_SMALL": "dolphin-small",
    "QWEN3_ASR": "qwen3-asr",
}
EMBEDDING = {"CAMPPLUS": "campplus", "RESNET34": "resnet34"}


def pc_capture(device: dict, wav: Path) -> dict:
    from engines.sherpa_diarization import SherpaDiarizer
    from engines.sherpa_stt import SherpaTranscriber

    mode = Mode(device["mode"])
    stt = SherpaTranscriber(STT[device["stt"]], num_threads=device.get("numThreads", 4))
    diar = SherpaDiarizer(embedding=EMBEDDING[device["embedding"]], threshold=device.get("clusterThreshold", 0.5),
                          window_shift=device.get("windowShift", 0.1)) if mode is Mode.DIALOGUE else None
    result, _ = process(audio.load(wav), mode, datetime.now(timezone.utc), stt, diar)
    return to_json(result)


def compare(device: dict, pc: dict) -> dict:
    d, p = device["capture"]["utterances"], pc["utterances"]
    text = cer(" ".join(u["text"] for u in p), " ".join(u["text"] for u in d))
    return {
        "text_cer": text.value or 0.0,
        "same_text": text.hit == 0,
        "utterances": (len(d), len(p)),
        "same_speakers": [u["speaker"] for u in d] == [u["speaker"] for u in p],
    }


def timing_table(devs: list[dict]) -> str:
    """기기 측정 요약 (마크다운). 시간은 회차 평균, 첫 회는 엔진 예열이 섞일 수 있어 따로 적는다."""
    rows = ["| STT | 임베딩 | 오디오 | 로딩 STT | STT | 화자 분리 | 전체 (평균) | 전체 (회차) | RTF | 최대 PSS | 모델 | 발열 상태 |",
            "|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for d in devs:
        runs = [r for r in d["runs"] if r["outcome"] != "Failed"]
        if not runs:
            rows.append(f"| {d['stt']} | {d['embedding']} | - | 실패: {d['runs'][0].get('error') if d['runs'] else '-'} |")
            continue
        avg = lambda k: sum(r["timingMs"].get(k, 0) for r in runs) / len(runs) / 1000  # noqa: E731
        total = sum(r["totalMs"] for r in runs) / len(runs) / 1000
        rows.append(
            f"| {d['stt']} | {d['embedding'] if d['mode'] == 'DIALOGUE' else '-'} | {d['audioSec']:.0f}s"
            f" | {d['loadMs'].get('stt', 0) / 1000:.1f}s | {avg('stt'):.1f}s | {avg('diarization'):.1f}s"
            f" | {total:.1f}s | {' / '.join(f'{r['totalMs'] / 1000:.1f}' for r in runs)} | {total / d['audioSec']:.2f}"
            f" | {max(r['peakPssKb'] for r in runs) / 1024:.0f}MB | {d['sttModelBytes'] / 1e6:.0f}MB"
            f" | {max(r['thermalStatus'] for r in runs)} |")
    return "\n".join(rows)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("results", nargs="+", type=Path)
    ap.add_argument("--wavs", type=Path, default=Path(__file__).parent / "eval_data" / "audio")
    ap.add_argument("--no-pc", action="store_true", help="PC 비교 없이 기기 측정표만")
    a = ap.parse_args()
    devs = [json.loads(p.read_text(encoding="utf-8")) for p in a.results]
    print(timing_table(devs))
    if a.no_pc:
        return
    for path, dev in zip(a.results, devs):
        if "capture" not in dev:
            print(f"{path.name}: 기기 처리 실패라 비교하지 않음")
            continue
        if dev.get("hotwords") or dev.get("method") == "ENROLLED":
            print(f"{path.name}: 주의 - 핫워드·등록 음성 설정은 PC 에서 같게 재현하지 않는다")
        c = compare(dev, pc_capture(dev, a.wavs / dev["wav"]))
        print(f"{path.name}: {dev['stt']:18} 텍스트 CER {c['text_cer']:.4f} {'일치' if c['same_text'] else '다름'}"
              f" · 발화 수 기기/PC {c['utterances'][0]}/{c['utterances'][1]}"
              f" · 화자 순서 {'같음' if c['same_speakers'] else '다름'}")


if __name__ == "__main__":
    main()
