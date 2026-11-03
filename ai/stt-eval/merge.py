"""STT 구간에 화자 분리 클러스터 붙이기 (기획서 7장 '병합'). Android speech-core 와 같은 규칙 (parity/merge_cases.json).

1. 토큰 시각이 있는 구간: 토큰마다 그 시각을 덮는 화자 구간의 클러스터(없으면 가장 가까운 구간)를 붙이고,
   클러스터가 바뀌는 곳에서 구간을 나눈다. MIN_RUN_SEC 보다 짧은 조각은 앞 조각(첫 조각이면 뒤 조각)에 합친다
2. 토큰 시각이 없는 구간: 겹치는 시간이 가장 긴 클러스터. 겹침이 없으면 가장 가까운 화자 구간
3. 화자 구간이 하나도 없으면 모두 클러스터 0
- 나눈 조각의 텍스트는 토큰을 이어 붙인 것. 나누지 않은 구간은 엔진 텍스트를 그대로 쓴다
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import replace

from contract import Segment

MIN_RUN_SEC = 0.4


def _gap(t0: float, t1: float, d: Segment) -> float:
    """[t0, t1] 과 화자 구간 d 사이 거리. 겹치면 0."""
    return max(0.0, d.start - t1, t0 - d.end)


def _overlap(s: Segment, d: Segment) -> float:
    return max(0.0, min(s.end, d.end) - max(s.start, d.start))


def _cluster_at(t: float, diar: Sequence[Segment]) -> int:
    """시각 t 의 클러스터. 여러 구간이 덮으면(말 겹침) 먼저 시작한 쪽, 아무것도 없으면 가장 가까운 구간."""
    return min(diar, key=lambda d: (_gap(t, t, d), d.start)).cluster


def _join(pieces: Sequence[str]) -> str:
    return " ".join("".join(pieces).replace("▁", " ").split())


def attach_clusters(stt: Sequence[Segment], diar: Sequence[Segment]) -> list[Segment]:
    if not diar:
        return [replace(s, cluster=0) for s in stt]
    out = []
    for s in stt:
        if not s.tokens:
            best = max(diar, key=lambda d: (_overlap(s, d), -_gap(s.start, s.end, d), -d.start))
            out.append(replace(s, cluster=best.cluster))
            continue

        # 같은 클러스터가 이어지는 토큰 묶음: [클러스터, 시작, [토큰들]]
        runs: list[list] = []
        for t, piece in s.tokens:
            c = _cluster_at(t, diar)
            if runs and runs[-1][0] == c:
                runs[-1][2].append((t, piece))
            else:
                runs.append([c, t, [(t, piece)]])

        def run_len(k: int) -> float:
            end = runs[k + 1][1] if k + 1 < len(runs) else s.end
            return end - runs[k][1]

        # 짧은 조각 흡수 → 같은 클러스터끼리 다시 이어 붙음
        k = 0
        while len(runs) > 1 and k < len(runs):
            if run_len(k) < MIN_RUN_SEC:
                if k == 0:
                    runs[1][1] = runs[0][1]
                    runs[1][2] = runs[0][2] + runs[1][2]
                else:
                    runs[k - 1][2] += runs[k][2]
                del runs[k]
                # 흡수 후 이웃이 같은 클러스터면 합친다
                merged = []
                for r in runs:
                    if merged and merged[-1][0] == r[0]:
                        merged[-1][2] += r[2]
                    else:
                        merged.append(r)
                runs = merged
                k = 0
            else:
                k += 1

        if len(runs) == 1:
            out.append(replace(s, cluster=runs[0][0]))
            continue
        for k, (c, start, toks) in enumerate(runs):
            end = runs[k + 1][1] if k + 1 < len(runs) else s.end
            out.append(Segment(start if k else s.start, end, _join([p for _, p in toks]), c, tuple(toks)))
    return out
