import pytest

from normalize import normalize, read_int, read_number, to_spoken

REPLACE = {"/": "에", "℃": "도", "mg": "밀리그램", "mmHg": ""}


@pytest.mark.parametrize("s, spoken", [
    ("0", "영"),
    ("1", "일"),
    ("10", "십"),
    ("12", "십이"),
    ("37", "삼십칠"),
    ("100", "백"),
    ("110", "백십"),
    ("120", "백이십"),
    ("302", "삼백이"),
    ("1945", "천구백사십오"),
    ("2026", "이천이십육"),
    ("10000", "만"),
    ("15000", "만오천"),
    ("110000", "십일만"),
    ("100000000", "일억"),
    ("010", "공일공"),
    ("007", "공공칠"),
])
def test_read_int(s, spoken):
    assert read_int(s) == spoken


def test_read_number_decimal():
    assert read_number("37.8") == "삼십칠점팔"
    assert read_number("0.5") == "영점오"
    assert read_number("36.05") == "삼십육점영오"


def test_to_spoken_replace_and_comma():
    assert to_spoken("혈압 120/80mmHg", REPLACE) == "혈압 백이십에팔십"
    assert to_spoken("타이레놀 1,000mg", REPLACE) == "타이레놀 천밀리그램"
    assert to_spoken("체온 37.8℃", REPLACE) == "체온 삼십칠점팔도"


def test_normalize_matches_digits_and_hangul():
    """숫자로 받아 적은 결과와 한글로 받아 적은 결과가 같은 형태가 된다."""
    assert normalize("체온 37.8℃, 혈압 120/80.", REPLACE) == normalize("체온 삼십칠 점 팔 도 혈압 백이십에 팔십", REPLACE)


def test_normalize_drops_space_punct_and_lowercases():
    assert normalize("  BP 측정, 완료! ") == "bp측정완료"
