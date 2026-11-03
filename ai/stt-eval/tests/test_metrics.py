from pathlib import Path

import pytest

from contract import Speaker
from dataset import load_cases, load_terms
from metrics import (
    Ratio,
    align_speakers,
    cer,
    diarization_accuracy,
    identifier_accuracy,
    number_accuracy,
    role_scores,
    term_recall,
)

ROOT = Path(__file__).parents[1]
FIXTURES = Path(__file__).parent / "fixtures" / "eval_data"
TERMS = load_terms(ROOT / "eval_data" / "terms.yaml")
R = TERMS.replace


@pytest.fixture(scope="module")
def cases():
    return {c.id: c for c in load_cases(FIXTURES)}


# ---- CER ----

def test_cer_exact_and_spacing_ignored():
    assert cer("혈압 120/80입니다.", "혈압 백이십에 팔십 입니다", R).value == 0


def test_cer_counts_edits_over_reference_length():
    r = cer("어디가 불편하세요", "어디가 편하세요")
    assert (r.hit, r.total) == (1, 8)


def test_ratio_adds_as_weighted_sum():
    total = cer("가나다라", "가나다라") + cer("가나", "가다")
    assert (total.hit, total.total) == (1, 6)


# ---- 용어 ----

def test_term_recall_with_alias_and_counts(cases):
    ref = cases["sample01"].text
    hyp = "타이레놀 오백 미리 드리고 혈압 다시 재 주세요 혈압 백오십에 구십 체온 삼십칠 점 팔"
    r = term_recall(ref, hyp, TERMS.terms, R)
    # 정답: 타이레놀 1, 혈압 2, 체온 1, 어지러움 0(대본은 '어지러워요')
    assert (r.hit, r.total) == (4, 4)
    alias = term_recall("산소포화도 95%", "산포도 구십오 퍼센트", TERMS.terms, R)
    assert alias.value == 1


def test_term_recall_reports_misses():
    r = term_recall("혈압 재고 인슐린 투여", "혈압 재고 인술린 투여", TERMS.terms, R)
    assert (r.hit, r.total, r.misses) == (1, 2, ["인슐린"])


# ---- 숫자 ----

def test_numbers_from_digits():
    r = number_accuracy("혈압 150/90, 체온 37.8℃", "혈압 150에 90 체온 37.8도", R)
    assert (r.hit, r.total) == (3, 3)


def test_numbers_from_hangul():
    r = number_accuracy("혈압 150/90, 체온 37.8℃", "혈압 백오십에 구십 체온 삼십칠 점 팔 도", R)
    assert (r.hit, r.total) == (3, 3)


def test_numbers_wrong_value_missed():
    r = number_accuracy("체온 37.8℃", "체온 삼십칠 점 칠 도", R)
    assert (r.hit, r.misses) == (0, ["37.8"])


@pytest.mark.parametrize("ref, hyp, hit", [
    ("2", "사이에 있어요", 0),        # '사이'의 '이'는 2가 아님
    ("10", "십이 시", 0),             # 12의 일부
    ("37", "삼십칠이에요", 1),        # 조사 '이' 허용
    ("7", "칠 점이에요", 1),          # 통증 점수 7점
    ("3", "삼십", 0),
])
def test_numbers_hangul_boundaries(ref, hyp, hit):
    assert number_accuracy(ref, hyp, R).hit == hit


def test_numbers_each_hyp_position_used_once():
    assert number_accuracy("80, 80", "팔십", R).hit == 1
    assert number_accuracy("80, 80", "80 팔십", R).hit == 2


# ---- 식별 정보 ----

def test_identifiers_with_alt_form(cases):
    c = cases["sample01"]
    hyp = "삼백이 호 김영희 님 생년월일 말씀해 주시겠어요 사십오 년 삼 월 이 일이요"
    r = identifier_accuracy(c.identifiers, hyp, R)
    assert (r.hit, r.total) == (3, 3)
    r = identifier_accuracy(c.identifiers, "302호 김영이 님 1945년 3월 2일", R)
    assert (r.hit, r.misses) == (2, ["name:김영희"])


# ---- 화자 ----

REF = [
    (Speaker.NURSE, "어디가 불편하세요"),
    (Speaker.PATIENT, "아침부터 머리가 아파요"),
    (Speaker.OTHER, "진통제 드릴게요"),
    (Speaker.PATIENT, "네"),
]


def test_role_scores_perfect_with_different_boundaries():
    hyp = [
        (Speaker.NURSE, "어디가 불편하세요 아침부터"),   # 경계가 어긋나도 발화별 다수로 판정
        (Speaker.PATIENT, "머리가 아파요"),
        (Speaker.OTHER, "진통제 드릴게요"),
        (Speaker.PATIENT, "네"),
    ]
    s = role_scores([r for r, _ in REF], align_speakers(REF, hyp))
    assert s.accuracy.value == 1 and s.patient_missed.hit == 0


def test_role_scores_patient_to_other():
    hyp = [
        (Speaker.NURSE, "어디가 불편하세요"),
        (Speaker.OTHER, "아침부터 머리가 아파요"),
        (Speaker.OTHER, "진통제 드릴게요"),
        (Speaker.NURSE, "네"),
    ]
    s = role_scores([r for r, _ in REF], align_speakers(REF, hyp))
    assert (s.accuracy.hit, s.accuracy.total) == (2, 4)
    assert (s.patient_missed.hit, s.patient_missed.total) == (2, 2)
    assert (s.patient_to_other, s.patient_to_nurse) == (1, 1)


def test_role_scores_dropped_utterance_is_wrong():
    hyp = [(Speaker.NURSE, "어디가 불편하세요"), (Speaker.PATIENT, "아침부터 머리가 아파요 진통제 드릴게요")]
    s = role_scores([r for r, _ in REF], align_speakers(REF, hyp))
    assert s.accuracy.hit == 2  # OTHER 는 PATIENT 로, 마지막 '네'는 빠짐


def test_diarization_accuracy_label_permutation():
    ids = ["nurse", "patient", "doctor", "patient"]
    hyp = [(7, "어디가 불편하세요"), (3, "아침부터 머리가 아파요"), (5, "진통제 드릴게요"), (3, "네")]
    assert diarization_accuracy(ids, align_speakers(REF, hyp)).value == 1


def test_diarization_accuracy_merged_speakers():
    ids = ["nurse", "patient", "doctor", "patient"]
    hyp = [(0, "어디가 불편하세요"), (1, "아침부터 머리가 아파요 진통제 드릴게요 네")]
    r = diarization_accuracy(ids, align_speakers(REF, hyp))
    assert (r.hit, r.total) == (3, 4)


def test_empty_ratio_value_is_none():
    assert Ratio().value is None
