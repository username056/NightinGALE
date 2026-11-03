"""pipeline.process 를 가짜 엔진으로 확인한다. 화자 분리로 STT 구간이 나뉘고 역할이 붙는지."""

from datetime import datetime, timezone

import numpy as np
import pytest

from contract import Mode, Segment, Speaker
from pipeline import process

AT = datetime(2026, 11, 3, 5, 0, tzinfo=timezone.utc)
AUDIO = np.concatenate([np.full(16_000 * 2, 0.5, np.float32), np.full(16_000 * 2, -0.5, np.float32)])


class Stt:
    name = "stt"

    def transcribe(self, audio):
        toks = ((0.1, "어디가"), (0.6, " 불편하세요?"), (2.1, " 머리가"), (2.8, " 아파요."))
        return [Segment(0.0, 4.0, "어디가 불편하세요? 머리가 아파요.", tokens=toks)]


class Diar:
    name = "diar"

    def diarize(self, audio):
        return [Segment(0.0, 2.0, "", 3), Segment(2.0, 4.0, "", 8)]


class Emb:
    name = "emb"

    def embed(self, audio):
        return np.array([1.0, 0.0]) if audio.mean() > 0 else np.array([0.0, 1.0])


def test_dialogue_enrolled_splits_and_assigns():
    result, trace = process(AUDIO, Mode.DIALOGUE, AT, Stt(), Diar(), Emb(), nurse_embedding=np.array([1.0, 0.0]))
    assert [(u.speaker, u.speaker_label, u.text, u.start_ms) for u in result.utterances] == [
        (Speaker.NURSE, "SPEAKER_4", "어디가 불편하세요?", 0), (Speaker.PATIENT, "SPEAKER_9", "머리가 아파요.", 2100)]
    assert trace.role.method == "enrolled" and trace.clusters == 2 and not result.low_confidence_speaker_indexes
    assert set(trace.timing) == {"stt", "diarization", "embedding"}


def test_dialogue_without_enrollment_is_low_confidence():
    result, trace = process(AUDIO, Mode.DIALOGUE, AT, Stt(), Diar())
    assert trace.role.method == "heuristic" and result.low_confidence_speaker_indexes == [0, 1]


def test_dictation_skips_diarization_and_can_drop_text_from_trace():
    result, trace = process(AUDIO, Mode.DICTATION, AT, Stt(), keep_text=False)
    assert [u.speaker for u in result.utterances] == [Speaker.NURSE]
    assert "diarization" not in trace.timing and all(s.text == "" and not s.tokens for s in trace.segments)


def test_dialogue_requires_diarizer():
    with pytest.raises(ValueError):
        process(AUDIO, Mode.DIALOGUE, AT, Stt())
