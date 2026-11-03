"""평가 지표 (기획서 9장). 케이스 하나 단위로 계산하고, 합산은 분자·분모를 더한다.

- CER·용어·식별 정보: normalize() 형태(읽는 형태, 공백·문장부호 제거)로 비교
- 숫자: 대본의 아라비아 숫자를 기준으로, 결과에서 같은 숫자나 같은 읽는 형태를 찾는다
- 화자: 정답 대본과 결과를 글자 단위로 정렬해, 정답 발화마다 가장 많이 겹친 결과 라벨을 그 발화의 판정으로 본다
  → 정답에 시각이 없어도 되고, 발화 경계가 달라도 비교할 수 있다
"""

from __future__ import annotations

import itertools
import re
from collections import Counter
from collections.abc import Hashable, Sequence
from dataclasses import dataclass, field

from rapidfuzz.distance import Levenshtein

from contract import Speaker
from normalize import (
    NUMBER_RE,
    NUMERAL_CHARS,
    NUMERAL_DIGITS,
    NUMERAL_UNITS,
    THOUSANDS_COMMA,
    apply_replace,
    normalize,
    read_number,
)

_NUMERAL_CLASS = "".join(sorted(NUMERAL_CHARS))
_NUMERAL_GAP = re.compile(rf"(?<=[{_NUMERAL_CLASS}])\s+(?=[{_NUMERAL_CLASS}])")  # "삼십칠 점 팔" → "삼십칠점팔"


@dataclass
class Ratio:
    """분자·분모를 같이 들고 다녀 케이스 합산이 가중 평균이 되게 한다."""
    hit: int = 0
    total: int = 0
    misses: list[str] = field(default_factory=list)

    @property
    def value(self) -> float | None:
        return self.hit / self.total if self.total else None

    def __add__(self, other: Ratio) -> Ratio:
        return Ratio(self.hit + other.hit, self.total + other.total, self.misses + other.misses)


# ---- STT ----

def cer(ref: str, hyp: str, replace: dict[str, str] | None = None) -> Ratio:
    """hit 자리에 편집 거리, total 에 정답 글자 수. value 가 CER."""
    r, h = normalize(ref, replace), normalize(hyp, replace)
    return Ratio(Levenshtein.distance(r, h), len(r))


def term_recall(ref: str, hyp: str, terms: dict[str, list[str]], replace: dict[str, str] | None = None) -> Ratio:
    """terms: 대표 표기 → 같은 것으로 인정할 표기 목록(대표 포함). 정답에 나온 횟수 중 결과에도 나온 횟수."""
    r, h = normalize(ref, replace), normalize(hyp, replace)
    out = Ratio()
    for name, forms in terms.items():
        keys = {normalize(f, replace) for f in forms}
        n_ref = sum(r.count(k) for k in keys)
        if not n_ref:
            continue
        n_hit = min(n_ref, sum(h.count(k) for k in keys))
        out.hit += n_hit
        out.total += n_ref
        out.misses += [name] * (n_ref - n_hit)
    return out


def identifier_accuracy(identifiers: Sequence[dict], hyp: str, replace: dict[str, str] | None = None) -> Ratio:
    """identifiers: cases.yaml 의 [{type, text, alt?}]. 표기 중 하나라도 결과에 있으면 맞음."""
    h = normalize(hyp, replace)
    out = Ratio()
    for ident in identifiers:
        forms = [ident["text"], *ident.get("alt", [])]
        out.total += 1
        if any(normalize(f, replace) in h for f in forms):
            out.hit += 1
        else:
            out.misses.append(f'{ident["type"]}:{ident["text"]}')
    return out


def _spoken_spans(text: str, spoken: str) -> list[tuple[int, int]]:
    """한글로 적힌 수에서 spoken 이 '하나의 수'로 나온 위치.

    - 왼쪽: 앞 글자가 수 글자가 아니어야 함 ('사이'의 '이'는 2가 아님)
    - 오른쪽: 뒤에 단위(십백천만…)가 오면 더 큰 수의 일부. spoken 이 단위로 끝나면 뒤의 숫자 글자도 같은 수 ('십이' 의 '십')
    - '삼십칠이에요' 처럼 한 자리 숫자 뒤의 조사 '이'는 허용. '백이십이에요'(120이에요)는 122로 보여 놓친다
    """
    spans = []
    for m in re.finditer(re.escape(spoken), text):
        i, j = m.span()
        nxt = text[j] if j < len(text) else ""
        if i and text[i - 1] in NUMERAL_CHARS:
            continue
        if nxt in NUMERAL_UNITS or (spoken[-1] in NUMERAL_UNITS and nxt in NUMERAL_DIGITS):
            continue
        spans.append((i, j))
    return spans


def number_accuracy(ref: str, hyp: str, replace: dict[str, str] | None = None) -> Ratio:
    """대본의 숫자(아라비아 숫자로 적힌 것) 중 결과에서 찾은 비율. 결과의 같은 위치는 한 번만 쓴다.

    숫자 추출 전에는 기호 치환과 천 단위 쉼표 제거만 한다.
    """
    ref_nums = NUMBER_RE.findall(THOUSANDS_COMMA.sub("", apply_replace(ref, replace)))
    h = THOUSANDS_COMMA.sub("", apply_replace(hyp, replace))
    # 1) 결과에 숫자로 나온 것
    pool = Counter(NUMBER_RE.findall(h))
    out, rest = Ratio(total=len(ref_nums)), []
    for n in ref_nums:
        if pool[n]:
            pool[n] -= 1
            out.hit += 1
        else:
            rest.append(n)
    # 2) 결과에 한글로 나온 것. 숫자 자리는 가리고, 수 글자 사이 공백은 지운다
    text = NUMBER_RE.sub(" # ", h)
    text = re.sub(f"(?<=[{''.join(NUMERAL_CHARS)}])\\s+(?=[{''.join(NUMERAL_CHARS)}])", "", text)
    used: list[tuple[int, int]] = []
    for n in sorted(rest, key=lambda s: -len(read_number(s))):  # 긴 수(37.8)가 먼저 자리를 차지
        span = next((s for s in _spoken_spans(text, read_number(n))
                     if all(s[1] <= a or b <= s[0] for a, b in used)), None)
        if span:
            used.append(span)
            out.hit += 1
        else:
            out.misses.append(n)
    return out


# ---- 화자 ----

def align_speakers(ref: Sequence[tuple[Hashable, str]], hyp: Sequence[tuple[Hashable, str]],
                   replace: dict[str, str] | None = None) -> list[Counter]:
    """정답 발화마다, 정렬된 결과 글자들의 라벨 개수. ref·hyp 는 (라벨, 텍스트) 목록."""
    def flatten(utts):
        chars, owner = [], []
        for k, (label, text) in enumerate(utts):
            t = normalize(text, replace)
            chars.append(t)
            owner += [(k, label)] * len(t)
        return "".join(chars), owner

    r, r_owner = flatten(ref)
    h, h_owner = flatten(hyp)
    counts = [Counter() for _ in ref]
    for op in Levenshtein.opcodes(r, h):
        if op.tag not in ("equal", "replace"):
            continue
        for a, b in zip(range(op.src_start, op.src_end), range(op.dest_start, op.dest_end)):
            counts[r_owner[a][0]][h_owner[b][1]] += 1
    return counts


def _majority(c: Counter):
    return c.most_common(1)[0][0] if c else None


@dataclass
class RoleScores:
    accuracy: Ratio          # 역할이 맞은 정답 발화 비율
    patient_missed: Ratio    # 정답 PATIENT 발화 중 PATIENT 가 아닌 것으로 간 비율
    patient_to_other: int
    patient_to_nurse: int


def role_scores(ref_roles: Sequence[Speaker], counts: Sequence[Counter]) -> RoleScores:
    """counts 는 align_speakers(ref, 결과를 (역할, 텍스트)로) 의 결과."""
    acc, missed = Ratio(), Ratio()
    to_other = to_nurse = 0
    for k, (role, c) in enumerate(zip(ref_roles, counts)):
        got = _majority(c)
        acc.total += 1
        acc.hit += got == role
        if got != role:
            acc.misses.append(f"#{k} {role.value}→{got.value if got else '-'}")
        if role is Speaker.PATIENT:
            missed.total += 1
            if got is not Speaker.PATIENT:
                missed.hit += 1
                to_other += got is Speaker.OTHER
                to_nurse += got is Speaker.NURSE
    return RoleScores(acc, missed, to_other, to_nurse)


def diarization_accuracy(ref_speakers: Sequence[Hashable], counts: Sequence[Counter]) -> Ratio:
    """익명 클러스터를 정답 화자에 1:1로 대응시켜(겹친 글자 수 최대) 맞은 정답 발화 비율.

    counts 는 align_speakers(ref, 결과를 (클러스터, 텍스트)로) 의 결과. 클러스터가 화자보다 많으면 남는 클러스터는 오답.
    """
    speakers = list(dict.fromkeys(ref_speakers))
    clusters = list(dict.fromkeys(cl for c in counts for cl in c))
    overlap = Counter()
    for spk, c in zip(ref_speakers, counts):
        for cl, n in c.items():
            overlap[cl, spk] += n
    targets = speakers + [None] * max(0, len(clusters) - len(speakers))
    best = max(
        (dict(zip(clusters, perm)) for perm in itertools.permutations(targets, len(clusters))),
        key=lambda m: sum(overlap[cl, spk] for cl, spk in m.items()),
        default={},
    )
    out = Ratio()
    for k, (spk, c) in enumerate(zip(ref_speakers, counts)):
        mapped = Counter()
        for cl, n in c.items():
            mapped[best.get(cl)] += n
        out.total += 1
        if _majority(mapped) == spk and spk is not None:
            out.hit += 1
        else:
            out.misses.append(f"#{k} {spk}")
    return out
