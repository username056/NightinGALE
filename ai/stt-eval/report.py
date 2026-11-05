"""metrics.json 행 → 마크다운 리포트. 합산은 케이스별 분자·분모를 더한 값 (metrics.Ratio)."""

from __future__ import annotations

from collections import Counter, defaultdict

from metrics import Ratio

STT_METRICS = [("cer", "CER ↓"), ("terms", "핵심 용어 ↑"), ("numbers", "숫자 ↑"), ("identifiers", "식별 정보 ↑")]


def _ratio(d: dict) -> Ratio:
    return Ratio(d["hit"], d["total"], list(d.get("misses", [])))


def _sum(rows: list[dict], key: str) -> Ratio:
    total = Ratio()
    for r in rows:
        total = total + _ratio(r[key])
    return total


def _fmt(r: Ratio, pct: bool = True) -> str:
    v = r.value
    if v is None:
        return "-"
    return f"{v * 100:.1f}% ({r.hit}/{r.total})" if pct else f"{v:.3f}"


def _table(header: list[str], body: list[list[str]]) -> str:
    lines = ["| " + " | ".join(header) + " |", "|" + "---|" * len(header)]
    lines += ["| " + " | ".join(row) + " |" for row in body]
    return "\n".join(lines)


def _group(rows: list[dict], key) -> dict:
    g = defaultdict(list)
    for r in rows:
        g[key(r)].append(r)
    return g


def stt_report(rows: list[dict]) -> str:
    by_engine = _group(rows, lambda r: r["engine"])
    out = ["# STT 평가 결과", "", f"- 케이스 {len({r['case'] for r in rows})}개, 엔진 {len(by_engine)}개",
           "- CER 은 숫자를 한글 읽기로 맞추고 공백·문장부호를 뺀 뒤 계산 (README 3절)", ""]

    body = []
    for eng, rs in by_engine.items():
        audio_sec = sum(r["audio_sec"] for r in rs)
        rtf = sum(r["elapsed_sec"] for r in rs) / audio_sec if audio_sec else 0
        load, mb = rs[0].get("load_sec"), rs[0].get("model_mb")
        body.append([eng, _fmt(_sum(rs, "cer"), pct=False)] + [_fmt(_sum(rs, k)) for k, _ in STT_METRICS[1:]]
                    + [f"{rtf:.3f}", f"{load:.1f}s" if load is not None else "-", f"{mb:.0f}MB" if mb else "-"])
    out += ["## 1. 엔진별 합산", "",
            _table(["엔진", *(t for _, t in STT_METRICS), "RTF (PC)", "로딩 (PC)", "모델 크기"], body),
            "", "- RTF: 처리 시간 / 오디오 길이. PC 값이라 기기 성능은 M5 에서 따로 잰다", ""]

    # 녹음 조건별 CER
    cond_keys = sorted({k for r in rows for k in (r.get("condition") or {})})
    out += ["## 2. 조건별 CER", ""]
    for ck in ["mode", *cond_keys]:
        get = (lambda r: r["mode"]) if ck == "mode" else (lambda r, ck=ck: (r.get("condition") or {}).get(ck, "-"))
        values = sorted({str(get(r)) for r in rows})
        body = [[eng] + [_fmt(_sum([r for r in rs if str(get(r)) == v], "cer"), pct=False) for v in values]
                for eng, rs in by_engine.items()]
        out += [f"### {ck}", "", _table(["엔진", *values], body), ""]

    # 케이스별 CER
    case_ids = list(dict.fromkeys(r["case"] for r in rows))
    body = []
    for eng, rs in by_engine.items():
        by_case = {r["case"]: r for r in rs}
        body.append([eng] + [_fmt(_ratio(by_case[c]["cer"]), pct=False) if c in by_case else "-" for c in case_ids])
    out += ["## 3. 케이스별 CER", "", _table(["엔진", *case_ids], body), ""]

    # 놓친 항목
    out += ["## 4. 놓친 항목", "", "- 숫자는 경계 판단이 근사라 사람이 결과 JSON 을 같이 확인한다", ""]
    for eng, rs in by_engine.items():
        out.append(f"### {eng}")
        for key, title in STT_METRICS[1:]:
            miss = Counter(m for r in rs for m in r[key].get("misses", []))
            if miss:
                out.append(f"- {title.split()[0]}: " + ", ".join(f"{m}×{n}" if n > 1 else m for m, n in miss.most_common(20)))
        out.append("")
    return "\n".join(out)


def dialogue_report(rows: list[dict]) -> str:
    out = ["# 화자 분리·역할 배정 평가 결과", "",
           f"- DIALOGUE 케이스 {len({r['case'] for r in rows})}개",
           "- 정답 발화마다 정렬된 결과 글자의 다수 라벨로 판정 (README 3절)", ""]

    diar_rows = [r for r in rows if r["variant"] == "heuristic"]  # 화자 분리 지표는 역할 방식과 무관
    body = []
    for (stt, dz, emb, cth), rs in _group(diar_rows, lambda r: (r["stt"], r.get("diarizer", "pyannote"), r["embedding"],
                                                                 r["cluster_threshold"])).items():
        exact = sum(r["clusters"] == r["ref_speakers"] for r in rs)
        over = sum(r["clusters"] > r["ref_speakers"] for r in rs)
        body.append([stt, dz, emb, "-" if cth is None else str(cth), _fmt(_sum(rs, "diarization")), f"{exact}/{len(rs)}", f"{over}/{len(rs)}",
                     f"{sum(r['diar_sec'] for r in rs) / len(rs):.2f}s"])
    out += ["## 1. 화자 분리", "",
            _table(["STT", "화자 분리", "임베딩", "군집 임계값", "발화 클러스터 정확도", "화자 수 일치", "화자 수 초과", "평균 처리 (PC)"],
                   body), ""]

    body = []
    key = lambda r: (r["stt"], r.get("diarizer", "pyannote"), r["embedding"], r["cluster_threshold"], r["variant"])  # noqa: E731
    for (stt, dz, emb, cth, var), rs in _group(rows, key).items():
        n = len(rs)
        by_spk = _group(rs, lambda r: "2인" if r["ref_speakers"] <= 2 else "3인+")
        body.append([stt, dz, emb, "-" if cth is None else str(cth), var, _fmt(_sum(rs, "role")),
                     *(_fmt(_sum(by_spk[k], "role")) if k in by_spk else "-" for k in ("2인", "3인+")),
                     _fmt(_sum(rs, "patient_missed")),
                     f"{sum(r['patient_to_other'] for r in rs)} / {sum(r['patient_to_nurse'] for r in rs)}",
                     f"{sum(r['low_confidence'] for r in rs)}/{n}"])
    out += ["## 2. 역할 배정", "",
            _table(["STT", "화자 분리", "임베딩", "군집", "방식", "역할 정확도", "2인", "3인+", "환자 오배정률",
                    "환자→OTHER / →NURSE", "낮은 신뢰 표시"], body),
            "", "- `enrolled@t`: 등록 음성 유사도가 t 이상이면 등록 방식, 아니면 휴리스틱으로 내려감 (낮은 신뢰 표시로 구분)",
            ""]

    body = []
    for emb, rs in _group(diar_rows, lambda r: r["embedding"]).items():
        en = [x for r in rows if r["embedding"] == emb and r["variant"] != "heuristic" for x in r["nurse_sim"]]
        ot = [x for r in rows if r["embedding"] == emb and r["variant"] != "heuristic" for x in r["other_sim"]]
        stat = lambda xs: f"{min(xs):.2f} / {sum(xs) / len(xs):.2f} / {max(xs):.2f}" if xs else "-"  # noqa: E731
        body.append([emb, stat(en), stat(ot)])
    out += ["## 3. 등록 음성 유사도 분포 (임계값 고르기)", "",
            _table(["임베딩", "간호사 클러스터 (최소/평균/최대)", "다른 클러스터 (최소/평균/최대)"], body),
            "", "- 간호사 최소값과 다른 클러스터 최대값 사이에 임계값을 두면 등록 방식이 틀리지 않는다", ""]
    return "\n".join(out)
