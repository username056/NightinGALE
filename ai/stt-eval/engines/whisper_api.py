"""whisper-1 기준점 (S15P31C101-511). 테스트셋 평가에만 쓰고 앱에는 넣지 않는다.

- SSAFY GMS(OpenAI 호환 프록시). .env 의 OPENAI_BASE_URL(/v1 없이, backend 와 같은 값), OPENAI_API_KEY
- 응답은 cache/whisper-1/ 에 (오디오 해시 + 요청 파라미터) 키로 저장. 같은 요청은 다시 보내지 않는다
- 실제 호출 전 runner 가 pending() 으로 호출 수·예상 비용을 보여 주고 확인받는다
- verbose_json 을 프록시가 지원하지 않으면 json 으로 받아 구간 하나로 처리 (README 미정 사항)
"""

from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path

import httpx
import numpy as np

from audio import duration, wav_bytes
from contract import Segment

CACHE_DIR = Path(__file__).parents[1] / "cache" / "whisper-1"
USD_PER_MIN = 0.006  # OpenAI 공개 단가. GMS 크레딧 차감은 다를 수 있음


class NotCached(Exception):
    """offline 모드에서 캐시에 없는 요청."""


class WhisperApi:
    def __init__(self, prompt: str | None = None, response_format: str = "verbose_json",
                 offline: bool = False, client: httpx.Client | None = None, cache_dir: Path = CACHE_DIR):
        self.name = "whisper-1" + ("+prompt" if prompt else "")
        self.params = {"model": "whisper-1", "language": "ko", "response_format": response_format}
        if prompt:
            self.params["prompt"] = prompt  # 용어 목록으로 문맥 편향 (핫워드 대응)
        self.offline = offline
        self.cache_dir = cache_dir
        self._client = client

    def _key(self, wav: bytes) -> str:
        h = hashlib.sha256(wav)
        h.update(json.dumps(self.params, sort_keys=True, ensure_ascii=False).encode())
        return h.hexdigest()

    def _path(self, wav: bytes) -> Path:
        return self.cache_dir / f"{self._key(wav)}.json"

    def is_cached(self, audio: np.ndarray) -> bool:
        return self._path(wav_bytes(audio)).exists()

    def _client_or_default(self) -> httpx.Client:
        if self._client is None:
            base = os.environ.get("OPENAI_BASE_URL", "").rstrip("/")
            key = os.environ.get("OPENAI_API_KEY", "")
            if not base or not key:
                raise RuntimeError("OPENAI_BASE_URL, OPENAI_API_KEY 를 ai/stt-eval/.env 에 넣는다 (.env.example)")
            self._client = httpx.Client(base_url=base, headers={"Authorization": f"Bearer {key}"}, timeout=120)
        return self._client

    def _request(self, wav: bytes) -> dict:
        data = dict(self.params)
        if data["response_format"] == "verbose_json":
            data["timestamp_granularities[]"] = "segment"
        r = self._client_or_default().post(
            "/v1/audio/transcriptions", data=data, files={"file": ("audio.wav", wav, "audio/wav")},
        )
        r.raise_for_status()
        return r.json()

    def raw(self, audio: np.ndarray) -> dict:
        wav = wav_bytes(audio)
        path = self._path(wav)
        if path.exists():
            return json.loads(path.read_text(encoding="utf-8"))
        if self.offline:
            raise NotCached(path.name)
        body = self._request(wav)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(body, ensure_ascii=False, indent=1), encoding="utf-8")
        return body

    def transcribe(self, audio: np.ndarray) -> list[Segment]:
        body = self.raw(audio)
        segs = body.get("segments")
        if segs:
            return [Segment(float(s["start"]), float(s["end"]), s["text"].strip()) for s in segs]
        return [Segment(0.0, duration(audio), body.get("text", "").strip())]


def estimate(audios: list[np.ndarray]) -> tuple[int, float, float]:
    """(호출 수, 분, 예상 USD). runner 가 확인 문구에 쓴다."""
    minutes = sum(duration(a) for a in audios) / 60
    return len(audios), minutes, minutes * USD_PER_MIN
