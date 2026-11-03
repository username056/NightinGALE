"""비교용 텍스트 정규화.

- CER·용어·식별 정보는 '읽는 형태'로 비교한다: 숫자를 한자어 수사로 읽어 한글로 바꾼다 ("37.8" → "삼십칠점팔")
  - 숫자 → 한글은 결정적이라 오변환이 없다. 한글 → 숫자는 '사이'·'이번'·'백혈구'처럼 애매해서 쓰지 않는다
  - 그래서 대본은 측정값·날짜·번호를 숫자로, 고유어로 읽는 수(세 개, 두 시)는 한글로 쓴다 (README 2절)
- 기호 치환("/" → "에", "mg" → "밀리그램")은 terms.yaml 의 normalize.replace 를 따른다
"""

from __future__ import annotations

import re

DIGITS = "영일이삼사오육칠팔구"
SMALL_UNITS = ("", "십", "백", "천")
BIG_UNITS = ("", "만", "억", "조")

# 한자어 수를 이루는 글자. 숫자 경계 판단에 쓴다
NUMERAL_DIGITS = set(DIGITS[1:]) | {"영", "공"}
NUMERAL_UNITS = set("십백천만억조")
NUMERAL_CHARS = NUMERAL_DIGITS | NUMERAL_UNITS | {"점"}

NUMBER_RE = re.compile(r"\d+(?:\.\d+)?")
THOUSANDS_COMMA = re.compile(r"(?<=\d),(?=\d{3}(?!\d))")
_NOT_WORD = re.compile(r"[^0-9a-z가-힣]")


def _read_group(n: int) -> str:
    """0~9999. 십·백·천 앞의 1은 읽지 않는다 (백십이)."""
    out = []
    for p in range(3, -1, -1):
        d = n // 10**p % 10
        if d == 0:
            continue
        out.append(("" if d == 1 and p > 0 else DIGITS[d]) + SMALL_UNITS[p])
    return "".join(out)


def read_int(s: str) -> str:
    """정수 문자열을 한자어 수사로. 0으로 시작하면(010, 007) 한 자리씩 '공'으로 읽는다."""
    if len(s) > 1 and s[0] == "0" or len(s) > 16:
        return "".join("공" if c == "0" else DIGITS[int(c)] for c in s)
    n = int(s)
    if n == 0:
        return "영"
    out = []
    for i in range(len(BIG_UNITS) - 1, -1, -1):
        g = n // 10_000**i % 10_000
        if g == 0:
            continue
        out.append(("" if g == 1 and i == 1 else _read_group(g)) + BIG_UNITS[i])  # 만은 '일만'이라 하지 않음
    return "".join(out)


def read_number(s: str) -> str:
    """'37.8' → '삼십칠점팔'. 소수부는 한 자리씩."""
    whole, _, frac = s.partition(".")
    spoken = read_int(whole)
    if frac:
        spoken += "점" + "".join(DIGITS[int(c)] for c in frac)
    return spoken


def apply_replace(text: str, replace: dict[str, str] | None) -> str:
    """긴 키부터 바꿔 'mmHg' 가 'mg' 보다 먼저 걸리게 한다."""
    for k in sorted(replace or {}, key=len, reverse=True):
        text = text.replace(k, replace[k])
    return text


def to_spoken(text: str, replace: dict[str, str] | None = None) -> str:
    text = apply_replace(text, replace)
    text = THOUSANDS_COMMA.sub("", text)
    return NUMBER_RE.sub(lambda m: read_number(m.group()), text)


def normalize(text: str, replace: dict[str, str] | None = None) -> str:
    """CER·용어 비교 형태: 읽는 형태 → 소문자 → 한글·영문·숫자 외 모두 제거(공백·문장부호 포함)."""
    return _NOT_WORD.sub("", to_spoken(text, replace).lower())
