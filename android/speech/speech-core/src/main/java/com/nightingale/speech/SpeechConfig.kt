package com.nightingale.speech

import java.io.File

/**
 * 후보 STT 모델. 폴더·파일 이름은 sherpa-onnx 릴리스 압축을 푼 그대로다 (ai/stt-eval/download_models.py 와 같은 목록).
 * 최종 선정(M6) 전까지 벤치마크 앱이 모두 고를 수 있게 둔다.
 */
enum class SttModel(val folder: String, val hasTokenTimes: Boolean) {
    SENSE_VOICE("sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17", true),
    ZIPFORMER_KO("sherpa-onnx-zipformer-korean-2024-06-24", true),
    MOONSHINE_TINY_KO("sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27", false),
    WHISPER_SMALL("sherpa-onnx-whisper-small", false),
    WHISPER_TURBO("sherpa-onnx-whisper-turbo", false),
    DOLPHIN_SMALL("sherpa-onnx-dolphin-small-ctc-multi-lang-int8-2025-04-02", true),
    QWEN3_ASR("sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25", false),
}

/** 화자 임베딩 모델. 화자 분리와 간호사 음성 등록에 같은 모델을 쓴다. */
enum class EmbeddingModel(val file: String) {
    CAMPPLUS("3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"),
    RESNET34("wespeaker_en_voxceleb_resnet34_LM.onnx"),
}

/** 화자 분리 엔진. pyannote 는 Nemotron 이 처리하지 못하는 긴 녹음과 비교용으로 둔다. */
enum class DiarizerModel { NEMOTRON, PYANNOTE }

/** Silero VAD. Whisper 입력 한도(30초)보다 짧게 구간을 자른다. */
data class VadParams(
    val threshold: Float = 0.5f,
    val minSilenceSec: Float = 0.3f,
    val minSpeechSec: Float = 0.25f,
    val maxSpeechSec: Float = 20f,
)

/**
 * @property modelsDir 모델 폴더들이 있는 곳. 예: context.getExternalFilesDir("models") (README 모델 배포)
 * @property hotwordsFile 문맥 편향 용어 파일(한 줄에 하나). ZIPFORMER_KO 만 지원
 * @property diarizer 화자 분리 엔진. 구간은 Silero VAD 로 STT 하고 화자만 붙인다 (swap, android/speech README 5절)
 * @property clusterThreshold pyannote 화자 분리 군집 임계값. 클수록 화자가 적게 나온다
 * @property diarizationWindowShift pyannote 분할 창을 창 길이의 몇 배씩 미는지. 클수록 빠르다. case01 에서 0.25 는 0.1 과 정확도가 같고 2.4배 빠름, 0.5 는 역할이 뒤바뀜
 * @property enrollThreshold 간호사 등록 음성 유사도 임계값 (PC 평가 M3 에서 정함)
 * @property keepTraceText ProcessingTrace 에 전사 원문을 남길지. 실데이터에서는 끈다
 */
data class SpeechConfig(
    val modelsDir: File,
    val stt: SttModel = SttModel.SENSE_VOICE,
    val embedding: EmbeddingModel = EmbeddingModel.RESNET34, // case01 실녹음에서 CAM++ 는 2명을 4~6명으로 쪼갬
    val numThreads: Int = 4,
    val vad: VadParams = VadParams(),
    val hotwordsFile: File? = null,
    val diarizer: DiarizerModel = DiarizerModel.NEMOTRON,
    val clusterThreshold: Float = 0.5f,
    val diarizationWindowShift: Float = 0.25f,
    val enrollThreshold: Double = RoleAssign.DEFAULT_THRESHOLD,
    val keepTraceText: Boolean = false,
) {
    val vadModel: File get() = File(modelsDir, "silero_vad.onnx")
    val segmentationModel: File get() = File(modelsDir, "sherpa-onnx-pyannote-segmentation-3-0/model.onnx")
    val embeddingModel: File get() = File(modelsDir, embedding.file)
    val sttDir: File get() = File(modelsDir, stt.folder)
    val nemotronModel: File get() = File(modelsDir, "Nemotron-3-Diarization.q8_0.gguf")
}
