"""sherpa-onnx 후보 STT (S15P31C101-510). Android 와 같은 ONNX 모델을 쓴다.

처리: 16kHz 모노 → Silero VAD 로 말소리 구간 → 구간마다 인식 (Whisper 는 30초까지라 구간 최대 길이를 둔다)
- 모델 파일은 download_models.py 로 받은 폴더에서 이름 규칙으로 찾는다 (int8 우선)
- 토큰 시각이 있는 모델(SenseVoice, Zipformer, Dolphin)은 Segment 에 토큰을 남겨 화자 분리 결과로 구간을 나눌 수 있게 한다
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np
import sherpa_onnx

from contract import Segment
from engines.base import SAMPLE_RATE

MODELS_DIR = Path(__file__).parents[1] / "models"


@dataclass(frozen=True)
class SttSpec:
    kind: str                      # sherpa-onnx 팩토리 종류
    folder: str                    # models/ 아래 폴더
    hotwords: bool = False         # 문맥 편향 지원 (Zipformer transducer 만)
    text_from_tokens: bool = False # result.text 에 띄어쓰기가 빠지는 모델은 토큰을 이어 붙여 쓴다


STT_MODELS: dict[str, SttSpec] = {
    "sense-voice": SttSpec("sense_voice", "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17"),
    "zipformer-ko": SttSpec("transducer", "sherpa-onnx-zipformer-korean-2024-06-24", hotwords=True,
                            text_from_tokens=True),
    "moonshine-tiny-ko": SttSpec("moonshine_v2", "sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27"),
    "whisper-small": SttSpec("whisper", "sherpa-onnx-whisper-small"),
    "whisper-turbo": SttSpec("whisper", "sherpa-onnx-whisper-turbo"),
    "whisper-medium": SttSpec("whisper", "sherpa-onnx-whisper-medium"),
    "dolphin-small": SttSpec("dolphin_ctc", "sherpa-onnx-dolphin-small-ctc-multi-lang-int8-2025-04-02"),
    "qwen3-asr": SttSpec("qwen3_asr", "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25"),
}

VAD_MODEL = MODELS_DIR / "silero_vad.onnx"


@dataclass(frozen=True)
class VadParams:
    threshold: float = 0.5
    min_silence: float = 0.3       # 이보다 짧은 쉼은 같은 구간
    min_speech: float = 0.25
    max_speech: float = 20.0       # Whisper 입력 한도(30초)보다 짧게


def _find(folder: Path, *patterns: str) -> str:
    """패턴 순서대로 찾되 int8 을 먼저."""
    for pat in patterns:
        hits = sorted(folder.glob(pat), key=lambda p: (".int8." not in p.name, p.name))
        if hits:
            return str(hits[0])
    raise FileNotFoundError(f"{folder} 에 {patterns} 없음. download_models.py 로 받는다")


def build_recognizer(spec: SttSpec, num_threads: int = 4, hotwords_file: str | None = None,
                     hotwords_score: float = 1.5, used: list[str] | None = None) -> sherpa_onnx.OfflineRecognizer:
    """used 에 실제로 쓴 모델 파일 경로를 모은다 (모델 크기 기록용)."""
    d = MODELS_DIR / spec.folder
    if not d.exists():
        raise FileNotFoundError(f"{d} 없음. download_models.py 로 받는다")
    used = [] if used is None else used

    def f(*patterns: str) -> str:
        path = _find(d, *patterns)
        used.append(path)
        return path

    R = sherpa_onnx.OfflineRecognizer
    common = {"num_threads": num_threads}
    if spec.kind == "sense_voice":
        return R.from_sense_voice(model=f("model*.onnx"), tokens=f("tokens.txt"),
                                  language="ko", use_itn=True, **common)
    if spec.kind == "transducer":
        kw = {}
        if hotwords_file:
            kw = {"decoding_method": "modified_beam_search", "hotwords_file": hotwords_file,
                  "hotwords_score": hotwords_score, "modeling_unit": "bpe", "bpe_vocab": _bpe_vocab(d)}
        return R.from_transducer(encoder=f("encoder*.onnx"), decoder=f("decoder*.onnx"),
                                 joiner=f("joiner*.onnx"), tokens=f("tokens.txt"), **kw, **common)
    if spec.kind == "moonshine_v2":
        return R.from_moonshine_v2(encoder=f("encoder*.ort", "encoder*.onnx"),
                                   decoder=f("decoder*.ort", "decoder*.onnx"),
                                   tokens=f("tokens.txt"), **common)
    if spec.kind == "whisper":
        return R.from_whisper(encoder=f("*-encoder*.onnx"), decoder=f("*-decoder*.onnx"),
                              tokens=f("*tokens.txt"), language="ko", task="transcribe", **common)
    if spec.kind == "dolphin_ctc":
        return R.from_dolphin_ctc(model=f("model*.onnx"), tokens=f("tokens.txt"), **common)
    if spec.kind == "qwen3_asr":
        return R.from_qwen3_asr(conv_frontend=f("conv_frontend*.onnx", "*frontend*.onnx"),
                                encoder=f("encoder*.onnx"), decoder=f("decoder*.onnx"),
                                tokenizer=str(d / "tokenizer"),
                                **common)
    raise ValueError(spec.kind)


def _bpe_vocab(d: Path) -> str:
    """핫워드를 BPE 로 쪼개는 데 쓰는 bpe.vocab. 모델 폴더에 없으면 bpe.model 에서 만든다."""
    vocab = d / "bpe.vocab"
    if not vocab.exists():
        import sentencepiece as spm

        sp = spm.SentencePieceProcessor(model_file=str(d / "bpe.model"))
        vocab.write_text("".join(f"{sp.id_to_piece(i)}\t{sp.get_score(i)}\n" for i in range(sp.get_piece_size())),
                         encoding="utf-8")
    return str(vocab)


def build_vad(p: VadParams = VadParams()) -> tuple[sherpa_onnx.VadModelConfig, int]:
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = str(VAD_MODEL)
    cfg.silero_vad.threshold = p.threshold
    cfg.silero_vad.min_silence_duration = p.min_silence
    cfg.silero_vad.min_speech_duration = p.min_speech
    cfg.silero_vad.max_speech_duration = p.max_speech
    cfg.sample_rate = SAMPLE_RATE
    if not cfg.validate():
        raise FileNotFoundError(f"{VAD_MODEL} 없음. download_models.py silero-vad")
    return cfg, cfg.silero_vad.window_size


def vad_chunks(audio: np.ndarray, p: VadParams = VadParams()) -> list[tuple[float, np.ndarray]]:
    """(시작 초, 샘플) 목록."""
    cfg, window = build_vad(p)
    vad = sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=max(60, len(audio) / SAMPLE_RATE + 5))
    out = []

    def drain():
        while not vad.empty():
            seg = vad.front
            out.append((seg.start / SAMPLE_RATE, np.asarray(seg.samples, dtype=np.float32)))
            vad.pop()

    for i in range(0, len(audio), window):
        vad.accept_waveform(audio[i:i + window])
        drain()
    vad.flush()
    drain()
    return out


@dataclass
class SherpaTranscriber:
    """Transcriber 구현. 마지막 호출의 단계별 시간은 timing 에 남긴다."""
    model: str
    num_threads: int = 4
    hotwords_file: str | None = None
    vad: VadParams = field(default_factory=VadParams)
    timing: dict[str, float] = field(default_factory=dict)

    def __post_init__(self):
        spec = STT_MODELS[self.model]
        if self.hotwords_file and not spec.hotwords:
            raise ValueError(f"{self.model} 은 핫워드를 지원하지 않는다")
        self.name = self.model + ("+hotwords" if self.hotwords_file else "")
        self._spec = spec
        t = time.perf_counter()
        used: list[str] = []
        self._rec = build_recognizer(spec, self.num_threads, self.hotwords_file, used=used)
        self.load_sec = time.perf_counter() - t
        self.model_mb = sum(Path(p).stat().st_size for p in used) / 1e6

    def transcribe(self, audio: np.ndarray) -> list[Segment]:
        t0 = time.perf_counter()
        chunks = vad_chunks(audio, self.vad)
        t1 = time.perf_counter()
        out = self.transcribe_chunks(chunks)
        self.timing = {"vad": t1 - t0, "stt": time.perf_counter() - t1}
        return out

    def transcribe_chunks(self, chunks: list[tuple[float, np.ndarray]]) -> list[Segment]:
        """(시작 초, 샘플) 구간마다 인식. VAD 대신 다른 구간(화자 분리)을 쓸 때 직접 부른다."""
        streams = []
        for _, samples in chunks:
            s = self._rec.create_stream()
            s.accept_waveform(SAMPLE_RATE, samples)
            streams.append(s)
        if streams:
            self._rec.decode_streams(streams)

        out = []
        for (start, samples), s in zip(chunks, streams):
            r = s.result
            tokens = _tokens(r, start)
            text = "".join(t for _, t in tokens) if self._spec.text_from_tokens and tokens else r.text
            text = " ".join(text.replace("▁", " ").split())  # BPE 공백 기호가 남는 모델(Moonshine)
            out.append(Segment(start, start + len(samples) / SAMPLE_RATE, text, tokens=tokens))
        return out


def _tokens(r, offset: float) -> tuple[tuple[float, str], ...]:
    """바이트 단위 토큰(Moonshine 등)은 조각이 UTF-8 로 안 풀려 토큰 시각을 쓰지 않는다."""
    try:
        toks, ts = r.tokens, r.timestamps
    except UnicodeDecodeError:
        return ()
    if not toks or len(toks) != len(ts):
        return ()
    return tuple((offset + float(t), tok) for t, tok in zip(ts, toks))
