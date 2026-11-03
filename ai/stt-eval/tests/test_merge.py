"""parity/merge_cases.json: Android speech-core 도 같은 파일로 확인한다."""

import json
from pathlib import Path

import pytest

from contract import Segment
from merge import attach_clusters

VECTORS = json.loads((Path(__file__).parents[1] / "parity" / "merge_cases.json").read_text(encoding="utf-8"))


@pytest.mark.parametrize("case", VECTORS["cases"], ids=lambda c: c["name"])
def test_merge_vector(case):
    stt = [Segment(s["start"], s["end"], s["text"], tokens=tuple(map(tuple, s.get("tokens", []))))
           for s in case["stt"]]
    diar = [Segment(d["start"], d["end"], "", d["cluster"]) for d in case["diar"]]
    got = [{"start": s.start, "end": s.end, "text": s.text, "cluster": s.cluster} for s in attach_clusters(stt, diar)]
    assert got == case["expected"]
