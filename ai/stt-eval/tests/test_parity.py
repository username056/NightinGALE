"""parity/capture_cases.json: Android speech-core 도 같은 파일로 같은 결과를 확인한다."""

import json
from datetime import datetime
from pathlib import Path

import numpy as np
import pytest

from contract import Mode, NoSpeechDetected, Segment, to_json
from role_assign import DEFAULT_THRESHOLD, assign_roles
from to_capture import MERGE_GAP_SEC, to_capture

VECTORS = json.loads((Path(__file__).parents[1] / "parity" / "capture_cases.json").read_text(encoding="utf-8"))


@pytest.mark.parametrize("case", VECTORS["cases"], ids=lambda c: c["name"])
def test_capture_vector(case):
    segments = [Segment(**s) for s in case["segments"]]
    nurse = case.get("nurseEmbedding")
    assignment = assign_roles(
        segments,
        Mode(case["mode"]),
        {int(k): np.array(v) for k, v in case.get("clusterEmbeddings", {}).items()},
        np.array(nurse) if nurse is not None else None,
        case.get("threshold", DEFAULT_THRESHOLD),
    )
    captured_at = datetime.fromisoformat(case["capturedAt"])
    gap = case.get("mergeGapSec", MERGE_GAP_SEC)
    expected = case["expected"]

    if "error" in expected:
        assert expected["error"] == "NoSpeechDetected"
        with pytest.raises(NoSpeechDetected):
            to_capture(segments, assignment, captured_at, gap)
        return

    result = to_capture(segments, assignment, captured_at, gap)
    assert assignment.method == expected["method"]
    assert to_json(result) == expected["capture"]
    assert result.low_confidence_speaker_indexes == expected["lowConfidenceSpeakerIndexes"]
