"""runner 를 가짜 엔진으로 끝까지 돌려 본다. 모델·네트워크 없이."""

import json
import shutil
from pathlib import Path

import numpy as np
import soundfile as sf

import runner
from contract import Segment
from dataset import load_cases

FIXTURES = Path(__file__).parent / "fixtures" / "eval_data"
TERMS = Path(__file__).parents[1] / "eval_data" / "terms.yaml"


class Echo:
    """정답 대본을 그대로 돌려주는 엔진. 숫자는 한글로 바꿔 정규화 경로도 지나게 한다."""
    name = "echo"

    def __init__(self, texts):
        self.texts = iter(texts)

    def transcribe(self, audio):
        return [Segment(0.0, 1.0, next(self.texts))]


def make_data(tmp_path: Path) -> Path:
    data = tmp_path / "eval_data"
    shutil.copytree(FIXTURES, data)
    shutil.copy(TERMS, data / "terms.yaml")
    (data / "audio").mkdir()
    for c in load_cases(data):
        sf.write(data / "audio" / f"{c.id}.wav", np.zeros(8_000, dtype=np.float32), 8_000)  # 리샘플 경로 포함
    return data


def test_run_stt_end_to_end(tmp_path, monkeypatch):
    data = make_data(tmp_path)
    cases = load_cases(data)
    texts = [c.text.replace("37.8", "삼십칠 점 팔") for c in cases]
    monkeypatch.setattr(runner, "make_transcriber", lambda *a, **k: Echo(texts))

    run_dir = runner.run_stt(runner.argparse.Namespace(
        data=str(data), cases=None, engines="echo", out=str(tmp_path / "runs"),
        offline=False, yes=False, threads=1,
    ))
    rows = json.loads((run_dir / "metrics.json").read_text(encoding="utf-8"))
    assert {r["case"] for r in rows} == {"sample01", "sample02"}
    for r in rows:
        assert r["cer"]["hit"] == 0
        assert r["numbers"]["hit"] == r["numbers"]["total"]
        assert r["identifiers"]["hit"] == r["identifiers"]["total"]
    report = (run_dir / "report.md").read_text(encoding="utf-8")
    assert "| echo | 0.000 |" in report and "### noise" in report
    saved = json.loads((run_dir / "results" / "echo" / "sample01.json").read_text(encoding="utf-8"))
    assert saved["segments"][0]["text"].startswith("302호")
