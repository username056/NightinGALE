"""parity 벡터 밖의 세부 규칙."""

import pytest

from contract import Mode, Segment, Speaker
from role_assign import assign_roles, is_question


@pytest.mark.parametrize("text, q", [
    ("어디가 불편하세요?", True),
    ("식사는 하셨어요", True),       # 문장부호 없는 엔진
    ("약 드셨나요", True),
    ("몇 시에 주무셨어요", True),
    ("아침부터 아파요.", False),
    ("네.", False),
    ("혈압 다시 재 주세요.", False),  # 요청은 질문이 아님
])
def test_is_question(text, q):
    assert is_question(text) is q


def test_dialogue_requires_clusters():
    with pytest.raises(ValueError):
        assign_roles([Segment(0, 1, "네", None)], Mode.DIALOGUE)


def test_single_cluster_dialogue_is_nurse_low_confidence():
    a = assign_roles([Segment(0, 1, "약 드릴게요", 4)], Mode.DIALOGUE)
    assert a.roles == {4: Speaker.NURSE} and a.low_confidence


def test_patient_is_longest_speaker_not_first():
    segs = [
        Segment(0, 2, "어떠세요?", 0),
        Segment(2, 3, "괜찮아요.", 1),     # 짧게 말한 보호자
        Segment(3, 9, "허리가 너무 아파서 잠을 못 잤어요.", 2),
    ]
    a = assign_roles(segs, Mode.DIALOGUE)
    assert a.roles == {0: Speaker.NURSE, 1: Speaker.OTHER, 2: Speaker.PATIENT}


def test_question_tie_falls_back_to_first_speaker():
    segs = [Segment(0, 1, "네", 1), Segment(1, 2, "어디가 아프세요?", 0), Segment(2, 3, "언제부터요?", 1)]
    # 0: 1/1, 1: 1/2 → 0 이 질문 비율 최고
    assert assign_roles(segs, Mode.DIALOGUE).roles[0] is Speaker.NURSE
    segs = [Segment(0, 1, "뭐 드셨어요?", 1), Segment(1, 2, "어디 가세요?", 0)]
    # 둘 다 1.0 동률 → 첫 발화자 1
    assert assign_roles(segs, Mode.DIALOGUE).roles[1] is Speaker.NURSE


def test_cluster_without_role_is_unknown():
    a = assign_roles([Segment(0, 1, "약 드릴게요", 4)], Mode.DIALOGUE)
    assert a.role_of(7) is Speaker.UNKNOWN
