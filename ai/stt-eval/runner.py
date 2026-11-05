"""평가 실행.

    uv run python runner.py stt --engines sense-voice,zipformer-ko,zipformer-ko+hotwords,whisper-1
    uv run python runner.py stt --engines whisper-1 --offline     # 캐시된 whisper-1 응답만 사용
    uv run python runner.py dialogue --stt sense-voice --embeddings campplus,resnet34 --cluster-thresholds 0.4,0.5,0.6

- 결과: runs/<시각>-stt/, runs/<시각>-dialogue/ (git 제외). 엔진·케이스별 전사 JSON, metrics.json, report.md
- whisper-1 은 캐시에 없는 호출 수·예상 비용을 보여 주고 확인받은 뒤에만 보낸다 (--yes 로 생략)
"""

from __future__ import annotations

import argparse
import json
import sys
import time
from collections import Counter
from dataclasses import asdict
from datetime import datetime, timezone
from pathlib import Path

from dotenv import load_dotenv

import audio
from contract import CaptureResult, Mode, NoSpeechDetected, Speaker
from dataset import Case, load_cases, load_terms
from engines import make_transcriber
from engines.sherpa_diarization import cluster_embeddings
from merge import attach_clusters
from metrics import (
    align_speakers,
    cer,
    diarization_accuracy,
    identifier_accuracy,
    number_accuracy,
    role_scores,
    term_recall,
)
from report import dialogue_report, stt_report
from role_assign import assign_roles
from to_capture import to_capture

ROOT = Path(__file__).parent


def select_cases(data: Path, ids: str | None) -> list[Case]:
    cases = load_cases(data)
    if ids:
        want = set(ids.split(","))
        cases = [c for c in cases if c.id in want]
        missing = want - {c.id for c in cases}
        if missing:
            sys.exit(f"cases.yaml 에 없음: {', '.join(sorted(missing))}")
    if not cases:
        sys.exit(f"{data}/cases.yaml 에 케이스가 없다")
    return cases


def audio_path(data: Path, case_id: str) -> Path:
    hits = sorted((data / "audio").glob(f"{case_id}.*"))
    if not hits:
        raise FileNotFoundError(f"{data}/audio/{case_id}.* 없음")
    return hits[0]


def confirm_whisper(engine, audios: dict[str, object], yes: bool) -> None:
    from engines.whisper_api import estimate

    pending = [a for a in audios.values() if not engine.is_cached(a)]
    if not pending:
        return
    n, minutes, usd = estimate(pending)
    print(f"{engine.name}: 캐시에 없는 호출 {n}회, 오디오 {minutes:.1f}분, 예상 ${usd:.3f} (OpenAI 공개 단가 기준)")
    if engine.offline:
        sys.exit("--offline 이라 보내지 않는다")
    if not yes and input("보낼까요? [y/N] ").strip().lower() != "y":
        sys.exit("취소")


def evaluate_stt(case: Case, hyp: str, replace: dict, terms: dict) -> dict:
    ref = case.text
    return {
        "cer": asdict(cer(ref, hyp, replace)),
        "terms": asdict(term_recall(ref, hyp, terms, replace)),
        "numbers": asdict(number_accuracy(ref, hyp, replace)),
        "identifiers": asdict(identifier_accuracy(case.identifiers, hyp, replace)),
    }


def run_stt(a) -> Path:
    data = Path(a.data)
    cases = select_cases(data, a.cases)
    terms = load_terms(data / "terms.yaml")
    run_dir = Path(a.out) / f"{datetime.now():%Y%m%d-%H%M%S}-stt"
    audios = {c.id: audio.load(audio_path(data, c.id)) for c in cases}

    rows = []
    for name in a.engines.split(","):
        engine = make_transcriber(name, terms, run_dir, offline=a.offline, num_threads=a.threads)
        if name.startswith("whisper-1"):
            confirm_whisper(engine, audios, a.yes)
        out_dir = run_dir / "results" / engine.name
        out_dir.mkdir(parents=True, exist_ok=True)
        for c in cases:
            t = time.perf_counter()
            segs = engine.transcribe(audios[c.id])
            elapsed = time.perf_counter() - t
            hyp = " ".join(s.text for s in segs)
            row = {
                "engine": engine.name, "case": c.id, "mode": c.mode.value, **c.meta,
                "audio_sec": audio.duration(audios[c.id]), "elapsed_sec": elapsed,
                "load_sec": getattr(engine, "load_sec", None), "model_mb": getattr(engine, "model_mb", None),
                "timing": getattr(engine, "timing", {}),
                **evaluate_stt(c, hyp, terms.replace, terms.terms),
            }
            rows.append(row)
            (out_dir / f"{c.id}.json").write_text(json.dumps(
                {"text": hyp, "segments": [asdict(s) for s in segs], **row}, ensure_ascii=False, indent=1,
            ), encoding="utf-8")
            print(f"{engine.name:24} {c.id:10} CER {row['cer']['hit'] / max(1, row['cer']['total']):.3f}"
                  f"  {elapsed:.1f}s", flush=True)

    (run_dir / "metrics.json").write_text(json.dumps(rows, ensure_ascii=False, indent=1), encoding="utf-8")
    (run_dir / "report.md").write_text(stt_report(rows), encoding="utf-8")
    print(f"→ {run_dir / 'report.md'}")
    return run_dir


def make_diarizer(embedding: str, threshold: float | None, kind: str = "pyannote"):
    """pyannote: pyannote + 임베딩 군집(embedding, threshold). nemotron: Nemotron 3 Diarization (둘 다 안 씀)."""
    if kind == "nemotron":
        from engines import nemotron_diarizer

        return nemotron_diarizer()
    from engines.sherpa_diarization import SherpaDiarizer

    return SherpaDiarizer(embedding=embedding, threshold=threshold)


def make_embedder(name: str):
    from engines.sherpa_diarization import SherpaEmbedder

    return SherpaEmbedder(name)


def _cluster_owner(case: Case, segs: list) -> dict:
    """클러스터 → 글자 정렬로 가장 많이 겹친 정답 화자 ID. 등록 유사도 분포를 '진짜 간호사 클러스터'와 나머지로 나눌 때 쓴다."""
    counts = align_speakers([(u.speaker_id, u.text) for u in case.references], [(s.cluster, s.text) for s in segs])
    by_cluster = {}
    for u, c in zip(case.references, counts):
        for cl, n in c.items():
            by_cluster.setdefault(cl, Counter())[u.speaker_id] += n
    return {cl: cnt.most_common(1)[0][0] for cl, cnt in by_cluster.items()}


def run_dialogue(a) -> Path:
    """DIALOGUE 케이스의 화자 분리·역할 배정 (M3). STT × 임베딩 모델 × 군집 임계값 × (휴리스틱 | 등록 임계값)."""
    data = Path(a.data)
    cases = [c for c in select_cases(data, a.cases) if c.mode is Mode.DIALOGUE]
    if not cases:
        sys.exit("DIALOGUE 케이스가 없다")
    terms = load_terms(data / "terms.yaml")
    run_dir = Path(a.out) / f"{datetime.now():%Y%m%d-%H%M%S}-dialogue"
    audios = {c.id: audio.load(audio_path(data, c.id)) for c in cases}
    enroll_thresholds = [float(x) for x in a.enroll_thresholds.split(",")]
    captured_at = datetime.now(timezone.utc)

    rows = []
    for stt_name in a.stt.split(","):
        engine = make_transcriber(stt_name, terms, run_dir, offline=a.offline, num_threads=a.threads)
        if stt_name.startswith("whisper-1"):
            confirm_whisper(engine, audios, a.yes)
        stt = {c.id: engine.transcribe(audios[c.id]) for c in cases}
        for emb_name in a.embeddings.split(","):
            embedder = make_embedder(emb_name)
            nurse = {}
            for c in cases:
                hits = sorted((data / "speakers").glob(f"{c.nurse}.*")) if c.nurse else []
                if hits:
                    nurse[c.id] = embedder.embed(audio.load(hits[0]))
            kind = getattr(a, "diarizer", "pyannote")
            # Nemotron 은 군집을 하지 않아 임계값마다 돌릴 필요가 없다
            thresholds = [None] if kind == "nemotron" else [float(x) for x in a.cluster_thresholds.split(",")]
            for cth in thresholds:
                diarizer = make_diarizer(emb_name, cth, kind)
                cth_label = "-" if cth is None else str(cth)
                for c in cases:
                    t = time.perf_counter()
                    diar = diarizer.diarize(audios[c.id])
                    diar_sec = time.perf_counter() - t
                    segs = attach_clusters(stt[c.id], diar)
                    owner = _cluster_owner(c, segs)
                    nurse_ids = {u.speaker_id for u in c.references if u.role is Speaker.NURSE}
                    embs = cluster_embeddings(audios[c.id], diar, embedder) if c.id in nurse else {}
                    variants = [("heuristic", None, 0.0)]
                    variants += [(f"enrolled@{th}", nurse[c.id], th) for th in enroll_thresholds if c.id in nurse]
                    for label, nurse_emb, th in variants:
                        role = assign_roles(segs, Mode.DIALOGUE, embs, nurse_emb, th)
                        try:
                            result = to_capture(segs, role, captured_at)
                        except NoSpeechDetected:
                            result = CaptureResult(captured_at, [])
                        refs = [(u.role, u.text) for u in c.references]
                        rs = role_scores([u.role for u in c.references],
                                         align_speakers(refs, [(u.speaker, u.text) for u in result.utterances]))
                        rows.append({
                            "case": c.id, **c.meta, "stt": engine.name, "diarizer": kind, "embedding": emb_name,
                            "cluster_threshold": cth, "variant": label, "method": role.method,
                            "ref_speakers": len({u.speaker_id for u in c.references}),
                            "clusters": len({d.cluster for d in diar}), "diar_sec": diar_sec,
                            "diarization": asdict(diarization_accuracy(
                                [u.speaker_id for u in c.references],
                                align_speakers([(u.speaker_id, u.text) for u in c.references],
                                               [(s.cluster, s.text) for s in segs]))),
                            "role": asdict(rs.accuracy), "patient_missed": asdict(rs.patient_missed),
                            "patient_to_other": rs.patient_to_other, "patient_to_nurse": rs.patient_to_nurse,
                            "low_confidence": bool(result.low_confidence_speaker_indexes),
                            "nurse_sim": [role.nurse_similarity[cl] for cl in role.nurse_similarity
                                          if owner.get(cl) in nurse_ids],
                            "other_sim": [role.nurse_similarity[cl] for cl in role.nurse_similarity
                                          if owner.get(cl) not in nurse_ids],
                            "utterances": [asdict(u) | {"speaker": u.speaker.value} for u in result.utterances],
                        })
                    print(f"{engine.name:20} {kind:9} {emb_name:9} {cth_label:<4} {c.id:10} 클러스터 {rows[-1]['clusters']}"
                          f"/{rows[-1]['ref_speakers']}", flush=True)

    run_dir.mkdir(parents=True, exist_ok=True)
    (run_dir / "metrics.json").write_text(json.dumps(rows, ensure_ascii=False, indent=1), encoding="utf-8")
    (run_dir / "report.md").write_text(dialogue_report(rows), encoding="utf-8")
    print(f"→ {run_dir / 'report.md'}")
    return run_dir


def main(argv: list[str] | None = None) -> None:
    load_dotenv(ROOT / ".env")
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("stt", help="후보 STT 정확도 (M2)")
    s.add_argument("--engines", required=True, help="쉼표 구분. 예: sense-voice,zipformer-ko+hotwords,whisper-1")
    s.add_argument("--cases", help="쉼표 구분 케이스 ID. 없으면 전부")
    s.add_argument("--data", default=str(ROOT / "eval_data"))
    s.add_argument("--out", default=str(ROOT / "runs"))
    s.add_argument("--threads", type=int, default=4)
    s.add_argument("--offline", action="store_true", help="whisper-1 캐시만 사용")
    s.add_argument("--yes", action="store_true", help="whisper-1 호출 확인 생략")
    d = sub.add_parser("dialogue", help="화자 분리·역할 배정 (M3). DIALOGUE 케이스만")
    d.add_argument("--stt", default="sense-voice", help="쉼표 구분 STT 엔진")
    d.add_argument("--diarizer", default="pyannote", choices=["pyannote", "nemotron"],
                   help="화자 분리. nemotron 은 군집 임계값을 쓰지 않는다 (임베딩은 간호사 등록 대조에만)")
    d.add_argument("--embeddings", default="campplus", help="쉼표 구분. campplus, resnet34")
    d.add_argument("--cluster-thresholds", default="0.5", help="화자 분리 군집 임계값. 쉼표 구분")
    d.add_argument("--enroll-thresholds", default="0.3,0.4,0.5,0.6", help="등록 음성 유사도 임계값. 쉼표 구분")
    for arg, kw in [("--cases", {}), ("--data", {"default": str(ROOT / "eval_data")}),
                    ("--out", {"default": str(ROOT / "runs")}), ("--threads", {"type": int, "default": 4}),
                    ("--offline", {"action": "store_true"}), ("--yes", {"action": "store_true"})]:
        d.add_argument(arg, **kw)
    a = p.parse_args(argv)
    {"stt": run_stt, "dialogue": run_dialogue}[a.cmd](a)


if __name__ == "__main__":
    main()
