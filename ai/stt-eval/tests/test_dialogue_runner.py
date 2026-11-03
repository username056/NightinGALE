"""dialogue 평가를 가짜 STT·화자 분리·임베딩으로 끝까지 돌려 본다. 모델 없이.

정답 발화 i 를 [i, i+1) 초에 두고, 화자마다 오디오 값을 다르게 해 가짜 임베딩이 화자를 구분하게 한다.
"""

import json

import numpy as np
import pytest
import soundfile as sf

import runner
from contract import Segment, Speaker
from dataset import load_cases
from test_runner import make_data

SR = 16_000
LEVEL = {"NURSE": 0.5, "PATIENT": -0.5, "doctor": -0.25}
CLUSTER = {"NURSE": 5, "PATIENT": 2, "doctor": 9}  # 익명 라벨은 아무 숫자


class FakeStt:
    name = "fake-stt"

    def __init__(self, refs):
        self.refs = refs

    def transcribe(self, audio):
        return [Segment(i, i + 1, u.text) for i, u in enumerate(self.refs)]


class FakeDiarizer:
    name = "fake-diar"

    def __init__(self, refs):
        self.refs = refs

    def diarize(self, audio):
        return [Segment(i, i + 1, "", CLUSTER[u.speaker_id]) for i, u in enumerate(self.refs)]


class FakeEmbedder:
    """간호사 오디오(양수)면 [1, 0], 아니면 [0, 1]."""
    name = "fake-emb"

    def embed(self, audio):
        return np.array([1.0, 0.0]) if audio.mean() > 0.25 else np.array([0.0, 1.0])


def test_run_dialogue_end_to_end(tmp_path, monkeypatch):
    data = make_data(tmp_path)
    case = next(c for c in load_cases(data) if c.id == "sample01")
    x = np.concatenate([np.full(SR, LEVEL[u.speaker_id], dtype=np.float32) for u in case.references])
    sf.write(data / "audio" / "sample01.wav", x, SR)
    (data / "speakers").mkdir()
    sf.write(data / "speakers" / "nurse_a.wav", np.full(SR, 0.5, dtype=np.float32), SR)

    monkeypatch.setattr(runner, "make_transcriber", lambda *a, **k: FakeStt(case.references))
    monkeypatch.setattr(runner, "make_diarizer", lambda *a, **k: FakeDiarizer(case.references))
    monkeypatch.setattr(runner, "make_embedder", lambda *a, **k: FakeEmbedder())

    run_dir = runner.run_dialogue(runner.argparse.Namespace(
        data=str(data), cases=None, stt="fake", embeddings="fake", cluster_thresholds="0.5",
        enroll_thresholds="0.5", out=str(tmp_path / "runs"), offline=False, yes=False, threads=1,
    ))
    rows = {r["variant"]: r for r in json.loads((run_dir / "metrics.json").read_text(encoding="utf-8"))}
    assert set(rows) == {"heuristic", "enrolled@0.5"}  # DICTATION 케이스(sample02)는 빠짐

    enrolled = rows["enrolled@0.5"]
    assert enrolled["method"] == "enrolled" and not enrolled["low_confidence"]
    assert enrolled["diarization"]["hit"] == enrolled["diarization"]["total"] == 7
    assert enrolled["role"]["hit"] == 7 and enrolled["patient_missed"]["hit"] == 0
    assert enrolled["nurse_sim"] == [pytest.approx(1.0)] and enrolled["other_sim"] == [0.0, 0.0]
    assert [u["speaker"] for u in enrolled["utterances"]][:2] == [Speaker.NURSE.value, Speaker.PATIENT.value]

    assert rows["heuristic"]["low_confidence"]
    report = (run_dir / "report.md").read_text(encoding="utf-8")
    assert "## 3. 등록 음성 유사도 분포" in report and "| fake | 1.00 / 1.00 / 1.00 | 0.00 / 0.00 / 0.00 |" in report
