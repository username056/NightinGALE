"""모듈 출력이 서버 계약(UtteranceDto, Speaker)과 필드명·타입이 같은지 확인한다. 서버 코드가 바뀌면 여기서 깨진다."""

import json
import re
from datetime import datetime, timezone
from pathlib import Path

import pytest

from contract import CaptureResult, Speaker, Utterance, instant_str, to_json

CHARTING = Path(__file__).parents[3] / "backend/src/main/java/com/ssafy/nightingale/charting"


def _read(rel: str) -> str:
    path = CHARTING / rel
    if not path.exists():
        pytest.skip(f"{path} 없음")
    return path.read_text(encoding="utf-8")


def test_utterance_fields_match_server_dto():
    src = _read("dto/UtteranceDto.java")
    # 레코드 컴포넌트: 애너테이션 뒤의 "타입 이름" 이 , 또는 ) 로 끝남
    fields = re.findall(r"\b(Speaker|String|Integer|Long|Double)\s+(\w+)\s*[,)]", src)
    assert fields == [("Integer", "sequence"), ("String", "speakerLabel"), ("Speaker", "speaker"), ("String", "text"),
                      ("Long", "startMs"), ("Long", "endMs"), ("Double", "confidence")]

    out = to_json(CaptureResult(
        datetime(2026, 11, 3, 5, 12, 30, tzinfo=timezone.utc),
        [Utterance(1, "SPEAKER_1", Speaker.NURSE, "어디가 불편하세요?", 0, 1800)],
    ))
    u = json.loads(json.dumps(out, ensure_ascii=False))["utterances"][0]
    assert list(u) == [name for _, name in fields]
    assert all(type(u[k]) is int for k in ("sequence", "startMs", "endMs"))
    assert isinstance(u["speakerLabel"], str) and isinstance(u["speaker"], str) and u["confidence"] is None


def test_speaker_values_match_server_enum():
    src = _read("Speaker.java")
    body = re.search(r"enum\s+Speaker\s*\{([^}]*)\}", src).group(1)
    assert re.findall(r"[A-Z_]+", body) == [s.value for s in Speaker]


def test_captured_at_field_name_matches_request():
    assert re.search(r"Instant\s+capturedAt\b", _read("dto/CaptureCreateRequest.java"))
    assert "capturedAt" in to_json(CaptureResult(datetime.now(timezone.utc), []))


def test_instant_format():
    assert instant_str(datetime.fromisoformat("2026-11-03T14:12:30+09:00")) == "2026-11-03T05:12:30Z"
    assert instant_str(datetime(2026, 11, 3, 5, 0, 0, 250_000, tzinfo=timezone.utc)) == "2026-11-03T05:00:00.250Z"
    with pytest.raises(ValueError):
        instant_str(datetime(2026, 11, 3))
