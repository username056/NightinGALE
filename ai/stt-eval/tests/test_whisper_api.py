"""whisper-1 은 가짜 전송으로만 확인한다. 자동 테스트에서 실제 API 를 부르지 않는다 (기획서 11장)."""

import httpx
import numpy as np
import pytest

from engines.whisper_api import NotCached, WhisperApi, estimate

AUDIO = np.zeros(16_000 * 3, dtype=np.float32)


def fake_client(calls: list, body: dict) -> httpx.Client:
    def handler(req: httpx.Request) -> httpx.Response:
        calls.append(req)
        return httpx.Response(200, json=body)
    return httpx.Client(base_url="https://proxy.test", transport=httpx.MockTransport(handler))


def test_request_and_cache(tmp_path):
    calls = []
    body = {"text": "어디가 불편하세요? 머리가 아파요.",
            "segments": [{"start": 0.0, "end": 1.5, "text": " 어디가 불편하세요?"},
                         {"start": 1.8, "end": 3.0, "text": " 머리가 아파요."}]}
    api = WhisperApi(client=fake_client(calls, body), cache_dir=tmp_path)
    assert not api.is_cached(AUDIO)

    segs = api.transcribe(AUDIO)
    assert [(s.start, s.text) for s in segs] == [(0.0, "어디가 불편하세요?"), (1.8, "머리가 아파요.")]
    req = calls[0]
    assert req.url.path == "/v1/audio/transcriptions"
    payload = req.content.decode("utf-8", errors="ignore")
    for field in ('name="model"', "whisper-1", 'name="language"', "ko", "verbose_json", 'filename="audio.wav"'):
        assert field in payload

    api.transcribe(AUDIO)
    assert len(calls) == 1 and api.is_cached(AUDIO)


def test_prompt_changes_cache_key(tmp_path):
    calls = []
    body = {"text": "네"}
    WhisperApi(client=fake_client(calls, body), cache_dir=tmp_path).transcribe(AUDIO)
    WhisperApi(prompt="혈압, 체온", client=fake_client(calls, body), cache_dir=tmp_path).transcribe(AUDIO)
    assert len(calls) == 2


def test_offline_never_sends(tmp_path):
    calls = []
    api = WhisperApi(offline=True, client=fake_client(calls, {"text": "x"}), cache_dir=tmp_path)
    with pytest.raises(NotCached):
        api.transcribe(AUDIO)
    assert calls == []


def test_json_without_segments_is_one_segment(tmp_path):
    api = WhisperApi(response_format="json", client=fake_client([], {"text": " 네 "}), cache_dir=tmp_path)
    segs = api.transcribe(AUDIO)
    assert len(segs) == 1 and segs[0].text == "네" and segs[0].end == pytest.approx(3.0)


def test_estimate():
    n, minutes, usd = estimate([np.zeros(16_000 * 60, dtype=np.float32)] * 2)
    assert (n, minutes) == (2, 2.0) and usd == pytest.approx(0.012)
