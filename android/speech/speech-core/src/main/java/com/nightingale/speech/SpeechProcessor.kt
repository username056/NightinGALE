package com.nightingale.speech

import android.os.SystemClock
import java.io.File
import java.time.Instant

/**
 * 녹음 파일 + 모드 → [CaptureOutcome]. ai/stt-eval/pipeline.py 와 같은 순서다.
 *
 * 16kHz 모노 변환 → VAD·STT → (DIALOGUE) 화자 분리 → 병합 → 역할 배정 → 변환 규칙 → 원본 삭제
 *
 * - 네트워크를 쓰지 않는다
 * - 원본 음성은 성공·실패 모두 처리 후 지운다 (deleteAudio = false 는 벤치마크 전용)
 * - 무거운 작업이라 메인 스레드에서 부르지 않는다. 엔진은 처음 쓸 때 만들고 [close] 까지 재사용한다
 */
class SpeechProcessor(
    val config: SpeechConfig,
    private val nurseVoices: NurseVoiceStore,
) : AutoCloseable {
    private var stt: SttEngine? = null
    private var diarizer: DiarizationEngine? = null
    private var embedder: EmbeddingEngine? = null

    /** 엔진 로딩 시간(ms). 처음 만든 엔진만 기록 */
    val loadMs = linkedMapOf<String, Long>()

    /** 불러온 STT 모델 파일 크기. 아직 안 불렀으면 null */
    val sttModelBytes: Long? get() = stt?.modelBytes

    private fun <T> timed(name: String, block: () -> T): T {
        val t = SystemClock.elapsedRealtime()
        return block().also { loadMs[name] = SystemClock.elapsedRealtime() - t }
    }

    private fun stt() = stt ?: timed("stt") { SttEngine(config) }.also { stt = it }
    private fun diarizer() = diarizer ?: timed("diarization") { DiarizationEngine(config) }.also { diarizer = it }
    private fun embedder() = embedder ?: timed("embedding") { EmbeddingEngine(config) }.also { embedder = it }

    /** 모델을 미리 올려 첫 처리 지연을 줄인다. 녹음 화면에 들어갈 때 부르면 된다. */
    fun warmUp(mode: Mode) {
        stt()
        if (mode == Mode.DIALOGUE) {
            diarizer()
            embedder()
        }
    }

    /**
     * @param capturedAt 녹음 시작 시각(UTC). 서버 capturedAt 으로 그대로 간다
     * @param nurseId 등록 음성을 쓸 간호사. 없거나 등록이 없으면 휴리스틱으로 역할을 정하고 낮은 신뢰로 표시
     */
    fun process(
        audio: File,
        mode: Mode,
        capturedAt: Instant,
        nurseId: String? = null,
        deleteAudio: Boolean = true,
    ): CaptureOutcome {
        val timing = linkedMapOf<String, Long>()
        fun <T> step(name: String, block: () -> T): T {
            val t = SystemClock.elapsedRealtime()
            return block().also { timing[name] = SystemClock.elapsedRealtime() - t }
        }

        var trace = ProcessingTrace(config.stt, if (mode == Mode.DIALOGUE) config.embedding else null, timing)
        try {
            val samples = step("decode") { AudioDecoder.decode(audio) }
            trace = trace.copy(audioSec = samples.size.toDouble() / AudioDecoder.SAMPLE_RATE)
            // 디코딩이 끝나면 원본 파일은 더 필요 없다. 이후 단계가 실패해도 남지 않게 바로 지운다
            val discarded = deleteAudio && (audio.delete() || !audio.exists())

            var segs = step("stt") { stt().transcribe(samples) }
            var embeddings = emptyMap<Int, FloatArray>()
            val nurse = nurseId?.let { nurseVoices.load(it, config.embedding) }
            if (mode == Mode.DIALOGUE) {
                val diar = step("diarization") { diarizer().diarize(samples) }
                trace = trace.copy(clusters = diar.map { it.cluster }.distinct().size)
                segs = Merge.attachClusters(segs, diar)
                if (nurse != null) embeddings = step("embedding") { embedder().clusterEmbeddings(samples, diar) }
            }
            val role = RoleAssign.assign(segs, mode, embeddings, nurse, config.enrollThreshold)
            trace = trace.copy(
                method = role.method,
                nurseSimilarity = role.nurseSimilarity,
                segments = if (config.keepTraceText) segs else segs.map { Segment(it.start, it.end, "", it.cluster) },
            )
            return try {
                CaptureOutcome.Success(ToCapture.convert(segs, role, capturedAt, discarded), trace)
            } catch (e: NoSpeechDetectedException) {
                CaptureOutcome.NoSpeech(trace, discarded)
            }
        } catch (e: Exception) {
            if (deleteAudio) audio.delete()
            return CaptureOutcome.Failed(e, trace, deleteAudio && !audio.exists())
        }
    }

    /** 간호사 음성 등록: 등록 음성 → 임베딩 → 기기 내부 저장. 원본은 지운다. 실패하면 false. */
    fun enrollNurse(nurseId: String, audio: File): Boolean = try {
        val samples = AudioDecoder.decode(audio)
        embedder().embed(samples)?.also { nurseVoices.save(nurseId, config.embedding, it) } != null
    } finally {
        audio.delete()
    }

    override fun close() {
        stt?.close()
        diarizer?.close()
        embedder?.close()
        stt = null
        diarizer = null
        embedder = null
    }
}

/** 처리 결과. 앱은 Success 일 때만 서버로 보낸다. */
sealed interface CaptureOutcome {
    val trace: ProcessingTrace
    val audioDiscarded: Boolean

    data class Success(val result: CaptureResult, override val trace: ProcessingTrace) : CaptureOutcome {
        override val audioDiscarded get() = result.audioDiscarded
    }

    /** 말소리가 없음 (기획서 5장 NoSpeechDetected). 서버로 보내지 않는다. */
    data class NoSpeech(override val trace: ProcessingTrace, override val audioDiscarded: Boolean) : CaptureOutcome

    /** 모델 없음([ModelMissingException]), 디코딩 실패 등. */
    data class Failed(val error: Exception, override val trace: ProcessingTrace, override val audioDiscarded: Boolean) :
        CaptureOutcome
}

/**
 * 기기 내부·평가용 추적 정보. 서버로 보내지 않는다.
 * segments 의 텍스트는 [SpeechConfig.keepTraceText] 가 켜져 있을 때만 남는다.
 */
data class ProcessingTrace(
    val stt: SttModel,
    val embedding: EmbeddingModel?,
    val timingMs: Map<String, Long>,
    val audioSec: Double = 0.0,
    val clusters: Int = 0,
    val method: RoleAssign.Method? = null,
    val nurseSimilarity: Map<Int, Double> = emptyMap(),
    val segments: List<Segment> = emptyList(),
)
