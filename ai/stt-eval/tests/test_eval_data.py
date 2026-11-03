"""eval_data/ 의 실제 대본·케이스가 형식에 맞는지. 녹음 전에 대본 오류를 잡는다."""

from pathlib import Path

import pytest

from contract import Mode, Speaker
from dataset import load_cases, load_terms
from metrics import term_recall
from normalize import normalize

DATA = Path(__file__).parents[1] / "eval_data"
CASES = load_cases(DATA)
TERMS = load_terms(DATA / "terms.yaml")


def test_case_set_covers_both_modes():
    """대략적인 확인용 최소 세트: 두 모드, 3인 대화 하나 이상."""
    assert len({c.id for c in CASES}) == len(CASES)
    modes = [c.mode for c in CASES]
    assert Mode.DIALOGUE in modes and Mode.DICTATION in modes
    assert any(c.meta["speakers"] >= 3 for c in CASES)


@pytest.mark.parametrize("case", CASES, ids=lambda c: c.id)
def test_case(case):
    roles = {u.role for u in case.references}
    if case.mode is Mode.DICTATION:
        assert roles == {Speaker.NURSE}
    else:
        assert {Speaker.NURSE, Speaker.PATIENT} <= roles
    assert len({u.speaker_id for u in case.references}) == case.meta["speakers"]

    # 식별 정보는 대본에 실제로 나와야 한다 (정답 대본을 결과로 넣으면 100%)
    text = normalize(case.text, TERMS.replace)
    for ident in case.identifiers:
        assert normalize(ident["text"], TERMS.replace) in text, ident
    assert term_recall(case.text, case.text, TERMS.terms, TERMS.replace).total >= 3

    # 1분 내외: 초당 5음절 + 발화 사이 0.5초로 어림
    syllables = sum("가" <= ch <= "힣" for ch in text)
    est = syllables / 5 + 0.5 * len(case.references)
    assert 30 <= est <= 90, f"예상 {est:.0f}초"

    pair = case.meta.get("pair")
    if pair:
        other = next(c for c in CASES if c.id == pair)
        assert other.meta.get("pair") == case.id and other.identifiers[0] == case.identifiers[0]
