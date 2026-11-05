"""parity/turn_cases.json: Android speech-core 도 같은 파일로 같은 결과를 확인한다."""

import json
from pathlib import Path

import numpy as np
import pytest

from contract import Segment
from speaker_turns import merge_turns, probs_to_segments, turn_clips

VECTORS = json.loads((Path(__file__).parents[1] / "parity" / "turn_cases.json").read_text(encoding="utf-8"))


def _plain(segs):
    return [{"start": s.start, "end": s.end, "cluster": s.cluster} for s in segs]


@pytest.mark.parametrize("case", VECTORS["probsCases"], ids=lambda c: c["name"])
def test_probs_vector(case):
    got = probs_to_segments(np.array(case["probs"]), case["frameSec"], case["threshold"])
    assert _plain(got) == case["expected"]


@pytest.mark.parametrize("case", VECTORS["turnCases"], ids=lambda c: c["name"])
def test_turn_vector(case):
    diar = [Segment(d["start"], d["end"], "", d["cluster"]) for d in case["diar"]]
    assert _plain(merge_turns(diar, case["maxGap"], case["minLen"], case["maxLen"])) == case["expected"]


@pytest.mark.parametrize("case", VECTORS["clipCases"], ids=lambda c: c["name"])
def test_clip_vector(case):
    turns = [Segment(t["start"], t["end"], "", t["cluster"]) for t in case["turns"]]
    got = turn_clips(turns, case["nSamples"], case["sampleRate"], case["pad"])
    assert [list(c) for c in got] == case["expected"]


class _FakeStt:
    name = "fake-stt"

    def transcribe_chunks(self, chunks):
        return [Segment(start, start + len(x) / 16_000, f"{len(x)}") for start, x in chunks]


class _FakeDiarizer:
    name = "fake-diar"

    def diarize(self, audio):
        return [Segment(0.0, 1.0, "", 0), Segment(1.2, 1.3, "", 0), Segment(1.5, 2.5, "", 1)]


def test_diar_vad_transcriber_uses_merged_turns():
    from engines.diar_vad import DiarVadTranscriber

    t = DiarVadTranscriber(_FakeStt(), _FakeDiarizer())
    segs = t.transcribe(np.zeros(48_000, dtype=np.float32))
    assert t.name == "fake-stt@fake-diar"
    # 0~1.3 은 같은 화자 0.2초 쉼이라 합쳐지고, 앞뒤 0.1초 여유
    assert [(s.start, s.text) for s in segs] == [(0.0, "22400"), (1.4, "19200")]
    assert set(t.timing) == {"diarization", "stt"}
