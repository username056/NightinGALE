package com.nightingale.staff.record

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.media.MediaRecorder
import android.util.Log
import com.nightingale.speech.CaptureOutcome
import com.nightingale.speech.Mode
import com.nightingale.speech.ModelMissingException
import com.nightingale.speech.NurseVoiceStore
import com.nightingale.speech.SpeechConfig
import com.nightingale.speech.SpeechProcessor
import com.nightingale.speech.Utterance
import com.nightingale.staff.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

enum class CaptureStatus(val label: String) {
    WAITING("대기"), PROCESSING("처리 중"), DONE("완료"), NO_SPEECH("말소리 없음"), MODEL_MISSING("모델 없음"), FAILED("실패"),
}

/** 방문 녹음 한 건의 음성 처리 상태. 기록 탭에 보여 준다. 메모리에만 있어 앱을 끄면 사라진다 */
data class VisitCapture(
    val id: String,
    val emrPatientId: String,
    val startedAt: String,
    val status: CaptureStatus = CaptureStatus.WAITING,
    val utterances: List<Utterance> = emptyList(),
    val lowConfidence: Boolean = false,
    val message: String = "",
)

/**
 * 끝난 방문 녹음을 한 번에 한 건씩 폰에서 처리한다 (STT + 화자 분리 + 역할 배정, speech-core).
 * - 녹음이 연달아 끝나도(환자가 바뀜) 엔진을 동시에 쓰지 않게 큐로 받는다
 * - 원본 음성은 speech-core 가 처리 후 지운다. 개발용 설정(Settings.keepRecordings)을 켜면 files/recordings 에 남긴다. 서버 전송은 아직 없다
 * - 모델은 처음 처리할 때 올리고, 앱이 백그라운드로 가면 메모리를 비운다 (Fold5 PSS 약 700MB)
 */
class CaptureQueue(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: Settings,
) : ComponentCallbacks2 {
    private val voices = NurseVoiceStore(context)
    private val modelsDir = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
    private val processor = SpeechProcessor(SpeechConfig(modelsDir), voices)
    private val engineLock = Mutex()
    private val queue = Channel<RecordingResult>(Channel.UNLIMITED)

    private val _state = MutableStateFlow<List<VisitCapture>>(emptyList())
    val state: StateFlow<List<VisitCapture>> = _state.asStateFlow()

    private var enrollRecorder: MediaRecorder? = null
    private var enrollFile: File? = null

    init {
        context.registerComponentCallbacks(this)
        scope.launch { for (r in queue) handle(r) }
    }

    fun submit(r: RecordingResult) {
        _state.update { (listOf(VisitCapture(r.file.name, r.emrPatientId, r.startedAt)) + it).take(MAX_ITEMS) }
        queue.trySend(r)
    }

    /** 시연용: 폰의 files/wavs 에 넣어 둔 파일을 방문 녹음처럼 처리한다. 원본은 복사본만 지워져 남는다 */
    fun submitTestFiles(emrPatientId: String): Int {
        val files = context.getExternalFilesDir("wavs")?.listFiles().orEmpty().filter { it.isFile }
        val now = Instant.now().toString()
        files.forEach { f ->
            val copy = File(context.cacheDir, "test-${System.nanoTime()}-${f.name}")
            f.copyTo(copy)
            submit(RecordingResult(TEST_VISIT, emrPatientId, copy, now, now, 0, "test"))
        }
        return files.size
    }

    private suspend fun handle(r: RecordingResult) {
        val id = r.file.name
        set(id) { it.copy(status = CaptureStatus.PROCESSING) }
        val t = System.currentTimeMillis()
        val keep = settings.keepRecordings && r.visitId != TEST_VISIT
        val done: (VisitCapture) -> VisitCapture = try {
            val nurseId = settings.staffId.takeIf { it in voices.enrolledIds() }
            val outcome = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    processor.process(r.file, Mode.DIALOGUE, Instant.parse(r.startedAt), nurseId, deleteAudio = !keep)
                }
            }
            Log.i(TAG, "$id ${outcome.javaClass.simpleName} timing=${outcome.trace.timingMs} diarizer=${outcome.trace.diarizer}")
            when (outcome) {
                is CaptureOutcome.Success -> { c ->
                    c.copy(
                        status = CaptureStatus.DONE, utterances = outcome.result.utterances,
                        lowConfidence = outcome.result.lowConfidenceSpeakerIndexes.isNotEmpty(),
                        message = "%.1f초 녹음을 %.1f초에 처리".format(outcome.trace.audioSec, (System.currentTimeMillis() - t) / 1000.0),
                    )
                }
                is CaptureOutcome.NoSpeech -> { c -> c.copy(status = CaptureStatus.NO_SPEECH, message = "말소리를 인식하지 못했습니다") }
                is CaptureOutcome.Failed -> failure(outcome.error)
            }
        } catch (e: Exception) {
            if (!keep) r.file.delete()
            failure(e)
        }
        set(id, done)
        if (keep) keepOriginal(r.file)
    }

    /** adb 로 꺼낼 수 있는 앱 외부 폴더로 옮긴다. noBackup 폴더는 다음 앱 시작 때 비워진다 */
    private suspend fun keepOriginal(file: File) = withContext(Dispatchers.IO) {
        try {
            val dir = context.getExternalFilesDir("recordings") ?: return@withContext
            file.copyTo(File(dir, file.name), overwrite = true)
            file.delete()
            Log.i(TAG, "원본 보관 ${file.name}")
        } catch (e: Exception) {
            Log.w(TAG, "원본 보관 실패", e)
        }
    }

    private fun failure(e: Exception): (VisitCapture) -> VisitCapture {
        Log.w(TAG, "처리 실패", e)
        return if (e is ModelMissingException) { c -> c.copy(status = CaptureStatus.MODEL_MISSING, message = "모델을 넣어 주세요: ${e.file.name}") }
        else { c -> c.copy(status = CaptureStatus.FAILED, message = e.message.orEmpty()) }
    }

    private fun set(id: String, f: (VisitCapture) -> VisitCapture) =
        _state.update { list -> list.map { if (it.id == id) f(it) else it } }

    // ---- 간호사 음성 등록 ----
    fun isEnrolled(): Boolean = settings.staffId in voices.enrolledIds()

    fun deleteEnrollment() { voices.delete(settings.staffId) }

    fun startEnrollment(): Boolean {
        if (enrollRecorder != null) return true
        val f = File(context.cacheDir, "enroll-${System.nanoTime()}.m4a")
        return try {
            enrollRecorder = prepareRecorder(context, f).also { it.start() }
            enrollFile = f
            true
        } catch (e: Exception) {
            Log.w(TAG, "enroll start", e)
            f.delete()
            false
        }
    }

    /** 녹음을 멈추고 등록한다. 결과 문구를 돌려준다 */
    suspend fun finishEnrollment(): String {
        val r = enrollRecorder ?: return "녹음 중이 아닙니다"
        val f = enrollFile!!
        enrollRecorder = null
        enrollFile = null
        try { r.stop() } catch (e: RuntimeException) {
            f.delete()
            return "녹음이 너무 짧습니다"
        } finally { runCatching { r.release() } }
        return try {
            val ok = engineLock.withLock { withContext(Dispatchers.Default) { processor.enrollNurse(settings.staffId, f) } }
            if (ok) "등록했습니다" else "녹음이 너무 짧습니다. 10초 이상 읽어 주세요"
        } catch (e: Exception) {
            Log.w(TAG, "enroll", e)
            if (e is ModelMissingException) "모델을 넣어 주세요: ${e.file.name}" else "등록 실패: ${e.message}"
        }
    }

    // ---- 메모리 ----
    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) scope.launch { engineLock.withLock { processor.close() } }
    }
    override fun onConfigurationChanged(newConfig: Configuration) {}
    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {}

    private companion object {
        const val TAG = "CaptureQueue"
        const val MAX_ITEMS = 20
        const val TEST_VISIT = "test"
    }
}
