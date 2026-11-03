"""평가 데이터 읽기. 형식은 README 2절."""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from pathlib import Path

import yaml

from contract import Mode, Speaker

# "NURSE: 텍스트" 또는 "OTHER/doctor: 텍스트". / 뒤는 같은 역할의 다른 사람을 구분하는 화자 ID
_LINE = re.compile(r"^(NURSE|PATIENT|OTHER)(?:/(\w+))?\s*:\s*(.+)$")


@dataclass(frozen=True)
class RefUtterance:
    role: Speaker
    speaker_id: str   # 화자 분리 정답. 없으면 역할 이름
    text: str


@dataclass
class Case:
    id: str
    mode: Mode
    references: list[RefUtterance]
    nurse: str | None = None                                  # speakers/<nurse>.wav
    identifiers: list[dict] = field(default_factory=list)     # [{type, text, alt?}]
    meta: dict = field(default_factory=dict)                  # 녹음 조건 등 나머지

    @property
    def text(self) -> str:
        return " ".join(u.text for u in self.references)


@dataclass
class Terms:
    terms: dict[str, list[str]]   # 대표 표기 → 인정 표기(대표 포함)
    replace: dict[str, str]


def load_reference(path: Path) -> list[RefUtterance]:
    out = []
    for no, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        m = _LINE.match(line)
        if not m:
            raise ValueError(f"{path}:{no} 형식 오류: {line!r}")
        role, sid, text = m.groups()
        out.append(RefUtterance(Speaker(role), sid or role, text.strip()))
    return out


def load_cases(root: Path) -> list[Case]:
    raw = yaml.safe_load((root / "cases.yaml").read_text(encoding="utf-8")) or {}
    cases = []
    for c in raw.get("cases", []):
        c = dict(c)
        cid = c.pop("id")
        cases.append(Case(
            id=cid,
            mode=Mode(c.pop("mode")),
            references=load_reference(root / "references" / f"{cid}.txt"),
            nurse=c.pop("nurse", None),
            identifiers=c.pop("identifiers", []),
            meta=c,
        ))
    return cases


def load_terms(path: Path) -> Terms:
    raw = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
    aliases = raw.get("aliases", {})
    terms = {}
    for group in (raw.get("terms") or {}).values():
        for t in group:
            terms[t] = [t, *aliases.get(t, [])]
    return Terms(terms, (raw.get("normalize") or {}).get("replace", {}))
