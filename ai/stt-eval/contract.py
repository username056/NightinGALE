"""서버 /api/captures 계약의 발화 부분과 모듈 출력 형식.

- 기준: backend charting/dto/UtteranceDto.java, charting/Speaker.java (tests/test_contract.py 가 필드명을 대조)
- Mode 는 서버 계약에 없는 앱·모듈 내부 구분이다
"""

from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime, timezone
from enum import Enum


class Speaker(str, Enum):
    NURSE = "NURSE"
    PATIENT = "PATIENT"
    UNKNOWN = "UNKNOWN"  # 화자 분리 라벨은 있지만 역할을 정하지 못함
    OTHER = "OTHER"


class Mode(str, Enum):
    DIALOGUE = "DIALOGUE"    # 간호사–환자 대화. STT + 화자 분리 + 역할 배정
    DICTATION = "DICTATION"  # 간호사 혼자 구술. 전 발화 NURSE


@dataclass(frozen=True)
class Segment:
    """엔진이 낸 구간 하나. 시각은 녹음 시작 기준 초. cluster 는 화자 분리의 익명 라벨(DICTATION 은 None).

    tokens: 토큰별 (시작 초, 조각). 이를 내는 모델만 채운다. 화자가 바뀌는 곳에서 구간을 나눌 때 쓴다
    """
    start: float
    end: float
    text: str
    cluster: int | None = None
    tokens: tuple[tuple[float, str], ...] = ()


@dataclass(frozen=True)
class Utterance:
    """서버 UtteranceDto. 시각은 녹음 시작 기준 ms. confidence 는 엔진이 주지 않으면 None."""
    sequence: int
    speaker_label: str
    speaker: Speaker
    text: str
    start_ms: int
    end_ms: int
    confidence: float | None = None


@dataclass
class CaptureResult:
    captured_at: datetime                 # UTC
    utterances: list[Utterance]
    low_confidence_speaker_indexes: list[int] = field(default_factory=list)  # 앱 검토 화면용. 서버 미전송


class NoSpeechDetected(Exception):
    """빈 발화를 지우고 나니 남은 발화가 없음. 앱은 서버로 보내지 않는다."""


def instant_str(dt: datetime) -> str:
    """java.time.Instant 문자열. 초 아래가 0이면 생략 (Kotlin Instant.toString 과 같은 모양)."""
    if dt.tzinfo is None:
        raise ValueError("capturedAt 은 시간대가 있어야 한다")
    dt = dt.astimezone(timezone.utc)
    spec = "seconds" if dt.microsecond == 0 else "milliseconds"
    return dt.isoformat(timespec=spec).replace("+00:00", "Z")


def to_json(result: CaptureResult) -> dict:
    """요청 본문 중 모듈이 채우는 부분. clientCaptureId·templateType·candidateTagIds·alertId·audio 는 앱이 붙인다."""
    return {
        "capturedAt": instant_str(result.captured_at),
        "utterances": [
            {"sequence": u.sequence, "speakerLabel": u.speaker_label, "speaker": u.speaker.value, "text": u.text,
             "startMs": u.start_ms, "endMs": u.end_ms, "confidence": u.confidence}
            for u in result.utterances
        ],
    }
