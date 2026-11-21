package com.nightingale.speech

import android.os.SystemClock
import com.nightingale.speech.nemotron.NemotronDiarizer
import java.io.File
import java.time.Instant

/**
 * 녹음 파일 + 모드 → [CaptureOutcome]. ai/stt-eval/pipeline.py 와 같은 순서다.
 *
 * 16kHz 모노 변환 → VAD·STT → (DIALOGUE) 화자 분리 → 병합 → 역할 배정 → 변환 규칙 → 원본 삭제
 *
 * - 모듈 자체는 네트워크를 쓰지 않는다. 앱이 remoteStt 로 서버 STT 결과를 넘기면 폰 STT 대신 그것을 쓴다
 * - 원본 음성은 성공·실패 모두 처리 후 지운다. 업로드하는 앱은 deleteAudio = false 로 부르고 직접 지운다
 * - 무거운 작업이라 메인 스레드에서 부르지 않는다. 엔진은 처음 쓸 때 만들고 [close] 까지 재사용한다
 */
class SpeechProcessor(
    val config: SpeechConfig,
    private val nurseVoices: NurseVoiceStore,
) : AutoCloseable {
    private var stt: SttEngine? = null
    private var pyannote: DiarizationEngine? = null
    private var nemotron: NemotronDiarizer? = null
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
    private fun pyannote() = pyannote ?: timed("pyannote") { DiarizationEngine(config) }.also { pyannote = it }
    private fun nemotron() = nemotron ?: timed("nemotron") {
        val model = config.nemotronModel
        if (!model.exists()) throw ModelMissingException(model)
        NemotronDiarizer(model.absolutePath)
    }.also { nemotron = it }

    /** Nemotron 은 약 20분이 넘는 녹음을 처리하지 못해(방문은 최대 30분) pyannote 로 넘긴다. */
    private fun diarize(samples: FloatArray): Pair<List<Segment>, DiarizerModel> {
        if (config.diarizer == DiarizerModel.NEMOTRON) {
            try {
                return nemotron().diarize(samples) to DiarizerModel.NEMOTRON
            } catch (_: IllegalStateException) {
            }
        }
        return pyannote().diarize(samples) to DiarizerModel.PYANNOTE
    }
    private fun embedder() = embedder ?: timed("embedding") { EmbeddingEngine(config) }.also { embedder = it }

    /** 모델을 미리 올려 첫 처리 지연을 줄인다. 녹음 화면에 들어갈 때 부르면 된다. */
    fun warmUp(mode: Mode, remoteStt: Boolean = false) {
        if (!remoteStt) stt()
        if (mode == Mode.DIALOGUE) {
            if (config.diarizer == DiarizerModel.NEMOTRON) nemotron() else pyannote()
            embedder()
        }
    }

    /**
     * @param capturedAt 녹음 시작 시각(UTC). 서버 capturedAt 으로 그대로 간다
     * @param nurseId 등록 음성을 쓸 간호사. 없거나 등록이 없으면 휴리스틱으로 역할을 정하고 낮은 신뢰로 표시
     */
    /**
     * @param remoteStt 서버 STT. 주면 폰 STT 모델을 올리지 않고 이 결과를 쓴다. 화자 분리 뒤에 부르므로
     *   앱은 업로드·전사를 미리 시작해 두고 여기서 기다리면 화자 분리와 겹쳐 돈다. 실패하면 예외를 던져
     *   [remoteSttFallback] 이 켜져 있으면 폰 STT 로 처리한다. 입력은 디코딩한 녹음 길이(초)
     */
    fun process(
        audio: File,
        mode: Mode,
        capturedAt: Instant,
        nurseId: String? = null,
        deleteAudio: Boolean = true,
        remoteStt: ((audioSec: Double) -> List<Segment>)? = null,
        remoteSttFallback: Boolean = true,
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

            val audioSec = samples.size.toDouble() / AudioDecoder.SAMPLE_RATE
            var embeddings = emptyMap<Int, FloatArray>()
            val nurse = nurseId?.let { nurseVoices.load(it, config.embedding) }
            // 서버 STT 를 쓰면 화자 분리를 먼저 해 업로드·전사와 겹치게 한다
            val diarized = if (mode == Mode.DIALOGUE) step("diarization") { diarize(samples) } else null
            var segs = if (remoteStt == null) {
                step("stt") { stt().transcribe(samples) }
            } else {
                try {
                    step("stt_remote") { remoteStt(audioSec) }.also { trace = trace.copy(sttSource = SttSource.REMOTE) }
                } catch (e: Exception) {
                    if (!remoteSttFallback) throw e
                    trace = trace.copy(sttSource = SttSource.LOCAL_FALLBACK, remoteSttError = e.message ?: e.javaClass.simpleName)
                    step("stt") { stt().transcribe(samples) }
                }
            }
            if (diarized != null) {
                val (diar, used) = diarized
                trace = trace.copy(clusters = diar.map { it.cluster }.distinct().size, diarizer = used)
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
        } catch (e: LinkageError) { // Nemotron .so 를 못 읽음 (arm64 가 아닌 기기 등)
            if (deleteAudio) audio.delete()
            return CaptureOutcome.Failed(IllegalStateException("네이티브 라이브러리를 읽지 못함", e), trace, deleteAudio && !audio.exists())
        } catch (e: OutOfMemoryError) { // 앱을 죽이지 않고 이 녹음만 실패로 돌린다
            if (deleteAudio) audio.delete()
            return CaptureOutcome.Failed(IllegalStateException("메모리 부족", e), trace, deleteAudio && !audio.exists())
        }
    }

    /**
     * 화자 분리만 한다 (서버 처리 접수 B). STT·역할 배정은 서버가 한다.
     * 원본은 지우지 않는다(앱이 올린 뒤 지운다). 실패하면 예외를 던진다.
     *
     * @return 화자 구간과, 등록 음성이 있으면 클러스터별 유사도. 역할 판정(임계값)은 서버가 같은 규칙으로 한다
     */
    fun diarizeOnly(audio: File, nurseId: String? = null): DiarizationOutcome {
        val timing = linkedMapOf<String, Long>()
        fun <T> step(name: String, block: () -> T): T {
            val t = SystemClock.elapsedRealtime()
            return block().also { timing[name] = SystemClock.elapsedRealtime() - t }
        }
        val samples = step("decode") { AudioDecoder.decode(audio) }
        val audioSec = samples.size.toDouble() / AudioDecoder.SAMPLE_RATE
        val (diar, used) = step("diarization") { diarize(samples) }
        val nurse = nurseId?.let { nurseVoices.load(it, config.embedding) }
        val sims = if (nurse != null && diar.isNotEmpty()) {
            step("embedding") { embedder().clusterEmbeddings(samples, diar) }
                .mapValues { (_, e) -> RoleAssign.cosine(e, nurse) }
        } else {
            emptyMap()
        }
        val trace = ProcessingTrace(
            config.stt, if (nurse != null) config.embedding else null, timing, audioSec,
            clusters = diar.map { it.cluster }.distinct().size, diarizer = used, nurseSimilarity = sims,
            sttSource = SttSource.REMOTE,
        )
        return DiarizationOutcome(diar, audioSec, sims, trace)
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
        pyannote?.close()
        nemotron?.close()
        embedder?.close()
        stt = null
        pyannote = null
        nemotron = null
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
    val diarizer: DiarizerModel? = null,
    val method: RoleAssign.Method? = null,
    val nurseSimilarity: Map<Int, Double> = emptyMap(),
    val segments: List<Segment> = emptyList(),
    val sttSource: SttSource = SttSource.LOCAL,
    /** 서버 STT 가 실패해 폰 STT 로 처리했을 때 그 이유 */
    val remoteSttError: String? = null,
)

/** [SpeechProcessor.diarizeOnly] 결과. turns 의 cluster 는 화자 분리 익명 라벨 */
data class DiarizationOutcome(
    val turns: List<Segment>,
    val audioSec: Double,
    val nurseSimilarity: Map<Int, Double>,
    val trace: ProcessingTrace,
)

/** 전사를 어디서 했는지 */
enum class SttSource { LOCAL, REMOTE, LOCAL_FALLBACK }
