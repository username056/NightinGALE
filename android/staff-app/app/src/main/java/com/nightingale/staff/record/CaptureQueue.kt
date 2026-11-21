package com.nightingale.staff.record

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.util.Log
import com.nightingale.speech.CaptureOutcome
import com.nightingale.speech.Mode
import com.nightingale.speech.ModelMissingException
import com.nightingale.speech.NurseVoiceStore
import com.nightingale.speech.SpeechConfig
import com.nightingale.speech.Segment
import com.nightingale.speech.SpeechProcessor
import com.nightingale.speech.SttSource
import com.nightingale.speech.Token
import com.nightingale.speech.Utterance
import com.nightingale.staff.data.ApiException
import com.nightingale.staff.data.AudioUploadCompleteRequest
import com.nightingale.staff.data.AudioUploadCreateRequest
import com.nightingale.staff.data.NightingaleApi
import com.nightingale.staff.data.Settings
import com.nightingale.staff.data.SpeechMode
import com.nightingale.staff.data.TranscriptionResponse
import com.nightingale.staff.data.gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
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
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

enum class CaptureStatus(val label: String) {
    WAITING("대기"), PROCESSING("처리 중"), DONE("완료"), SENDING("전송 중"), SENT("접수됨"), SEND_FAILED("전송 실패"),
    CANCELLED("취소됨"), NO_SPEECH("말소리 없음"), MODEL_MISSING("모델 없음"), FAILED("실패"),
}

/** 방문 녹음 한 건의 음성 처리 상태. 대화 기록 탭 카드. 폰(captures.json)에 저장해 앱을 껐다 켜도 남는다 */
data class VisitCapture(
    val id: String,
    val emrPatientId: String,
    val startedAt: String,
    val status: CaptureStatus = CaptureStatus.WAITING,
    val utterances: List<Utterance> = emptyList(),
    val lowConfidence: Boolean = false,
    val message: String = "",
    val captureId: String? = null,     // 서버 접수 ID (전송 뒤)
    val draftId: String? = null,       // 서버가 만든 기록 ID (폴링으로 찾은 뒤). 같은 카드에 서버 정리 내용을 붙인다
)

/**
 * 끝난 방문 녹음을 한 번에 한 건씩 폰에서 처리한다 (STT + 화자 분리 + 역할 배정, speech-core).
 * - 녹음이 연달아 끝나도(환자가 바뀜) 엔진을 동시에 쓰지 않게 큐로 받는다
 * - 처리가 끝나면 원본 음성을 올리고 발화를 /api/captures 로 접수한다. 원본은 접수 뒤 지운다
 * - 전송이 실패하면 원본과 결과를 남겨 두고 대화 기록 탭에서 다시 보낸다. 재시도해도 같은 ID 를 써 중복 접수되지 않는다
 * - 카드 목록은 noBackupFilesDir/captures.json 에 저장해 앱을 껐다 켜도 같은 카드가 남는다(대화 내용이 들어 있어 기기 백업 제외).
 *   처리 중이던 건은 이어 할 수 없어 실패로 표시한다. 접수된 건은 다시 연결될 때 서버 기록을 다시 받아 붙인다(resumeServerSync)
 * - 처리는 끝났는데 접수 못 한 건은 원본을 noBackupFilesDir/pending-captures 로 옮기고 멱등 키·경보 연결과 함께
 *   pending-sends.json 에 남긴다. 앱을 다시 켜고 서버에 연결되면 같은 clientUploadId·clientCaptureId 로 이어 보낸다(S15P31C101-721)
 * - 개발용 설정(Settings.keepRecordings)을 켜면 원본을 지우지 않고 files/recordings 에 남긴다
 * - 모델은 처음 처리할 때 올리고, 앱이 백그라운드로 가면 메모리를 비운다 (Fold5 PSS 약 700MB)
 */
class CaptureQueue(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: Settings,
    private val api: () -> NightingaleApi,
    /** UWB 주소 → 서버 장치 코드(patient-tag-01). 접수 candidateTagIds 에 들어간다 */
    private val tagCode: (String) -> String = { it },
    /**
     * 녹음을 붙일 열린 낙상 경보 (환자 ID, 방문 태그 코드, 녹음 종료 시각) → 경보 ID. 없으면 일반 라운딩 구술로 보낸다.
     * 경보당 후속 기록은 하나뿐이라, 이미 붙은 경보면 서버가 라운딩으로 저장한다.
     */
    /** (환자, 태그, 녹음 시작, 녹음 끝) → 붙일 낙상 경보 ID */
    private val followupAlertId: (String, String?, String, String) -> String? = { _, _, _, _ -> null },
    /** 경보 목록을 서버에서 받아 둔 상태인지. 연결이 끊겨 있으면 붙일 경보를 모르니 보낼 때까지 미룬다 */
    private val alertsReady: () -> Boolean = { true },
) : ComponentCallbacks2 {
    /** 접수 뒤 서버가 초안을 만들면 (captureId, draftId) 로 알린다 */
    var onDraftReady: ((String, String) -> Unit)? = null
    private val voices = NurseVoiceStore(context)
    private val modelsDir = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
    private val processor = SpeechProcessor(SpeechConfig(modelsDir), voices)
    private val engineLock = Mutex()
    /**
     * 큐에 넣은 녹음. 방문 태그와 붙일 경보는 녹음이 끝날 때 고정한다(처리 도중 목록이 바뀌어도 다른 경보에 붙지 않게).
     * targetResolved=false: 그때 경보 목록이 없어(연결 끊김) 아직 못 정함. 보낼 때 정한다
     */
    private data class QueuedRecording(
        val recording: RecordingResult,
        val tagCode: String?,
        val alertId: String?,
        val targetResolved: Boolean,
    )
    private val queue = Channel<QueuedRecording>(Channel.UNLIMITED)

    /** 접수하지 못한 녹음. 다시 보낼 때(앱을 다시 켠 뒤에도) 같은 ID 를 쓴다 */
    private class PendingSend(
        val recording: RecordingResult,
        /** CaptureResult.toJson() 그대로. 접수 본문의 바탕 */
        val resultJson: String,
        val audioDurationMs: Long,
        val summary: String,
        val tagCode: String?,
        @Volatile var alertId: String?,
        @Volatile var targetResolved: Boolean,
        @Volatile var clientUploadId: String = UUID.randomUUID().toString(),
        val clientCaptureId: String = UUID.randomUUID().toString(),
        /** 서버 처리 접수(B). /api/captures/server-jobs 로 보내고 작업 상태를 기다린다 */
        val serverPipeline: Boolean = false,
    ) {
        fun toRecord(id: String) = PendingSendRecord(
            id = id, visitId = recording.visitId, emrPatientId = recording.emrPatientId, audioPath = recording.file.path,
            startedAt = recording.startedAt, endedAt = recording.endedAt, durationSec = recording.durationSec, reason = recording.reason,
            resultJson = resultJson, audioDurationMs = audioDurationMs, summary = summary, tagCode = tagCode,
            alertId = alertId, targetResolved = targetResolved, clientUploadId = clientUploadId, clientCaptureId = clientCaptureId,
            serverPipeline = serverPipeline,
        )

        companion object {
            fun from(r: PendingSendRecord) = PendingSend(
                RecordingResult(r.visitId, r.emrPatientId, File(r.audioPath), r.startedAt, r.endedAt, r.durationSec, r.reason),
                r.resultJson, r.audioDurationMs, r.summary, r.tagCode, r.alertId, r.targetResolved, r.clientUploadId, r.clientCaptureId,
                r.serverPipeline,
            )
        }
    }
    private val pending = ConcurrentHashMap<String, PendingSend>()
    private val sending = InFlightGuard()

    /** 미전송 녹음 원본 폴더. 녹음기 폴더(recordings)는 앱 시작 때 비워지므로 접수 전까지 여기로 옮겨 둔다 */
    private val pendingAudioDir = File(context.noBackupFilesDir, "pending-captures")
    private val pendingStore = PendingSendStore(File(context.noBackupFilesDir, "pending-sends.json"))
    private val pendingLock = Mutex()
    /** 앱을 다시 켜 복구한 미전송 녹음. 서버에 연결되면(resumeServerSync) 한 번 이어 보낸다 */
    private val resumeOnConnect = ConcurrentHashMap.newKeySet<String>()

    /**
     * 이 폰에서 "낙상 아님"을 누른 경보 ID → 누른 시각(ms). 그 경보에 붙을 예정이던 녹음을 처리 전·후, 접수 직전에 버린다.
     * 녹음은 길어야 30분이라 1시간 지난 항목은 지운다
     */
    private val cancelledFollowups = ConcurrentHashMap<String, Long>()

    private val _state = MutableStateFlow<List<VisitCapture>>(emptyList())
    val state: StateFlow<List<VisitCapture>> = _state.asStateFlow()

    private val storeFile = File(context.noBackupFilesDir, "captures.json")
    private val saveLock = Mutex()

    private var enrollRecorder: MediaRecorder? = null
    private var enrollFile: File? = null

    init {
        _state.value = restore()
        restorePending()
        context.registerComponentCallbacks(this)
        scope.launch { for (queued in queue) handle(queued) }
    }

    fun submit(r: RecordingResult) {
        _state.update { (listOf(VisitCapture(r.file.name, r.emrPatientId, r.startedAt)) + it).take(MAX_ITEMS) }
        persist()
        // 지금은 태그를 한 번에 하나만 감시한다
        val tag = settings.proximityTagAddress.takeIf { it.isNotBlank() }?.let(tagCode)
        val ready = alertsReady()
        val alertId = if (ready) followupAlertId(r.emrPatientId, tag, r.startedAt, r.endedAt) else null
        queue.trySend(QueuedRecording(r, tag, alertId, targetResolved = ready))
    }

    /** NOT_FALL 처리된 경보의 아직 접수되지 않은 녹음·원본을 버리고 화면에는 취소 사유를 남긴다. */
    fun cancelFollowup(alertId: String) {
        val now = System.currentTimeMillis()
        cancelledFollowups.entries.removeIf { now - it.value > CANCELLED_TTL_MS }
        cancelledFollowups[alertId] = now
        pending.entries.filter { it.value.alertId == alertId }.forEach { (id, send) ->
            dropPending(id)
            scope.launch { discardOriginal(send.recording) }
            set(id) { it.copy(status = CaptureStatus.CANCELLED, message = "${send.summary} · 낙상 아님으로 취소됨") }
        }
    }

    /** 경보 목록을 다시 받았을 때 부른다. 붙일 경보를 못 정해 미뤄 둔 녹음을 다시 보낸다 */
    fun onAlertsReady() {
        pending.filter { !it.value.targetResolved }.forEach { (id, p) -> scope.launch { send(id, p) } }
    }

    private fun cancelled(alertId: String?): Boolean = alertId != null && cancelledFollowups.containsKey(alertId)

    /** 저장해 둔 카드를 읽는다. 상태 보정(이어 보낼 건·실패 처리)은 restorePending 에서 미전송 목록과 맞춰 한다 */
    private fun restore(): List<VisitCapture> = try {
        if (!storeFile.exists()) emptyList() else {
            val type = object : TypeToken<List<VisitCapture>>() {}.type
            val list: List<VisitCapture> = gson.fromJson(storeFile.readText(), type) ?: emptyList()
            list.take(MAX_ITEMS)
        }
    } catch (e: Exception) { Log.w(TAG, "captures.json 읽기 실패", e); emptyList() }

    /**
     * 미전송 목록을 읽어 카드와 맞춘다. 이어 보낼 건은 저장한 멱등 키·경보 연결 그대로 pending 에 되살리고,
     * 서버에 연결되면 resumeServerSync 가 보낸다. 쓸모없어진 원본과 목록에 없는 원본은 지운다
     */
    private fun restorePending() {
        val plan = try {
            CaptureRestore.plan(_state.value, pendingStore.load()) { File(it).isFile }
        } catch (e: Exception) {
            Log.w(TAG, "pending-sends.json 복구 실패", e)
            CaptureRestore.plan(_state.value, emptyList()) { false }
        }
        _state.value = plan.cards
        plan.resume.forEach { r ->
            pending[r.id] = PendingSend.from(r)
            resumeOnConnect += r.id
        }
        plan.discardAudio.forEach { File(it).delete() }
        val keep = plan.resume.map { File(it.audioPath).name }.toSet()
        pendingAudioDir.listFiles()?.filter { it.isFile && it.name !in keep }?.forEach { it.delete() }
        if (plan.resume.isNotEmpty()) Log.i(TAG, "미전송 ${plan.resume.size}건 복구")
        persist()
        persistPending()
    }

    /** 미전송 목록을 파일에 쓴다. 쓰는 순간의 pending 을 그대로 써 늦게 쓴 쪽이 최신이다 */
    private fun persistPending() {
        scope.launch {
            try {
                persistPendingNow()
            } catch (_: Exception) {
                // 다음 상태 변경 때 다시 저장한다. root launch 밖으로 예외를 보내 앱을 종료하지 않는다.
            }
        }
    }

    /** 업로드 ID 교체는 다음 네트워크 요청 전에 디스크에도 확정해야 앱 종료 뒤 삭제된 ID로 돌아가지 않는다. */
    private suspend fun persistPendingNow() = withContext(Dispatchers.IO) {
        pendingLock.withLock {
            try {
                pendingStore.save(pending.entries.map { (id, p) -> p.toRecord(id) })
            } catch (e: Exception) {
                Log.w(TAG, "pending-sends.json 저장 실패", e)
                throw e
            }
        }
    }

    private fun addPending(id: String, p: PendingSend) {
        pending[id] = p
        persistPending()
    }

    private fun dropPending(id: String) {
        pending.remove(id)
        resumeOnConnect.remove(id)
        persistPending()
    }

    /** 원본을 녹음기 폴더에서 미전송 폴더로 옮긴다. 녹음기가 앱 시작 때 자기 폴더를 비워도 남게 */
    private fun moveToPendingDir(r: RecordingResult): RecordingResult {
        if (r.file.parentFile == pendingAudioDir) return r
        return try {
            pendingAudioDir.mkdirs()
            val target = File(pendingAudioDir, r.file.name)
            if (!r.file.renameTo(target)) { r.file.copyTo(target, overwrite = true); r.file.delete() }
            r.copy(file = target)
        } catch (e: Exception) {
            Log.w(TAG, "원본 옮기기 실패 ${r.file.name}", e)
            r
        }
    }

    /** 지금 목록을 파일에 쓴다. 임시 파일에 쓴 뒤 바꿔 끼워 쓰다 꺼져도 깨지지 않는다 */
    private fun persist() {
        scope.launch(Dispatchers.IO) {
            saveLock.withLock {
                try {
                    val tmp = File(storeFile.path + ".tmp")
                    tmp.writeText(gson.toJson(_state.value))
                    if (!tmp.renameTo(storeFile)) { storeFile.delete(); tmp.renameTo(storeFile) }
                } catch (e: Exception) { Log.w(TAG, "captures.json 저장 실패", e) }
            }
        }
    }

    /**
     * 앱을 다시 켠 뒤 서버에 연결되면 한 번 부른다. 기록 ID가 있는 건은 서버 기록을 다시 받아 카드에 붙이고,
     * 접수는 됐는데 기록 ID를 못 받은 건(폴링 중에 꺼짐)은 다시 묻는다
     */
    suspend fun resumeServerSync(fetchDraft: suspend (String) -> Unit) {
        // 앱을 다시 켜 복구한 미전송 녹음을 같은 멱등 키로 이어 보낸다
        resumeOnConnect.toList().forEach { id ->
            resumeOnConnect.remove(id)
            pending[id]?.let { p -> scope.launch { send(id, p) } }
        }
        for (v in _state.value) {
            val captureId = v.captureId ?: continue
            if (v.draftId != null) fetchDraft(v.draftId)
            else if (v.status == CaptureStatus.SENT) scope.launch { pollDraft(v.id, captureId, v.message.substringBefore(" · ")) }
        }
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

    private suspend fun handle(queued: QueuedRecording) {
        val r = queued.recording
        val id = r.file.name
        if (cancelled(queued.alertId)) {
            set(id) { it.copy(status = CaptureStatus.CANCELLED, message = "낙상 아님으로 취소됨") }
            discardOriginal(r)
            return
        }
        set(id) { it.copy(status = CaptureStatus.PROCESSING) }
        if (speechMode() == SpeechMode.SERVER_PIPELINE && r.file.extension.equals("m4a", ignoreCase = true)) {
            handleServerPipeline(queued)
            return
        }
        val t = System.currentTimeMillis()
        val clientUploadId = UUID.randomUUID().toString()
        val remote = startServerStt(r, clientUploadId)
        val done: (VisitCapture) -> VisitCapture = try {
            val nurseId = settings.staffId.takeIf { it in voices.enrolledIds() }
            val outcome = try {
                engineLock.withLock {
                    withContext(Dispatchers.Default) {
                        processor.process(
                            r.file, Mode.DIALOGUE, Instant.parse(r.startedAt), nurseId, deleteAudio = false, // 접수 뒤 지운다
                            remoteStt = remote?.let { job -> { audioSec: Double -> runBlocking { job.result.await() }.toSegments(audioSec, job.durationMs) } },
                        )
                    }
                }
            } finally {
                remote?.result?.cancel()
            }
            Log.i(
                TAG,
                "$id ${outcome.javaClass.simpleName} timing=${outcome.trace.timingMs} diarizer=${outcome.trace.diarizer} " +
                    "stt=${outcome.trace.sttSource} ${outcome.trace.remoteSttError.orEmpty()}",
            )
            when (outcome) {
                is CaptureOutcome.Success -> {
                    if (cancelled(queued.alertId)) {
                        set(id) { it.copy(status = CaptureStatus.CANCELLED, message = "낙상 아님으로 취소됨") }
                        discardOriginal(r)
                        return
                    }
                    val where = when (outcome.trace.sttSource) {
                        SttSource.REMOTE -> " (서버 STT)"
                        SttSource.LOCAL_FALLBACK -> " (서버 STT 실패, 폰 STT)"
                        SttSource.LOCAL -> ""
                    }
                    val summary = "%.1f초 녹음을 %.1f초에 처리%s".format(outcome.trace.audioSec, (System.currentTimeMillis() - t) / 1000.0, where)
                    set(id) {
                        it.copy(
                            status = CaptureStatus.DONE, utterances = outcome.result.utterances,
                            lowConfidence = outcome.result.lowConfidenceSpeakerIndexes.isNotEmpty(), message = summary,
                        )
                    }
                    // 서버 STT 로 미리 올렸으면 그때 알린 길이·업로드 ID 를 그대로 써 같은 음성 자산을 접수에 쓴다
                    val p = PendingSend(
                        moveToPendingDir(r), outcome.result.toJson().toString(),
                        remote?.durationMs ?: audioDurationMs(outcome.trace.audioSec, outcome.result.utterances), summary,
                        queued.tagCode, queued.alertId, queued.targetResolved, clientUploadId = clientUploadId,
                    )
                    addPending(id, p)
                    send(id, p)
                    return
                }
                is CaptureOutcome.NoSpeech -> { c -> c.copy(status = CaptureStatus.NO_SPEECH, message = "말소리를 인식하지 못했습니다") }
                is CaptureOutcome.Failed -> failure(outcome.error)
            }
        } catch (e: Exception) {
            failure(e)
        }
        set(id, done)
        discardOriginal(r)
    }

    /** 지금 설정의 처리 방식. Fake API 는 음성을 받지 않아 늘 폰에서 처리한다 */
    private fun speechMode(): SpeechMode = if (settings.useFake) SpeechMode.LOCAL else settings.speechMode

    /**
     * 서버 처리 접수(B). 폰은 화자 분리(+ 등록 음성 유사도)만 하고, 업로드·접수는 sendOnce 가 /api/captures/server-jobs 로 한다.
     * m4a 가 아니면(서버가 받지 않음) 폰에서 전부 처리한다
     */
    private suspend fun handleServerPipeline(queued: QueuedRecording) {
        val r = queued.recording
        val id = r.file.name
        val t = System.currentTimeMillis()
        try {
            val nurseId = settings.staffId.takeIf { it in voices.enrolledIds() }
            val d = engineLock.withLock { withContext(Dispatchers.Default) { processor.diarizeOnly(r.file, nurseId) } }
            Log.i(TAG, "$id 서버 처리용 화자 분리 timing=${d.trace.timingMs} diarizer=${d.trace.diarizer} clusters=${d.trace.clusters}")
            if (cancelled(queued.alertId)) {
                set(id) { it.copy(status = CaptureStatus.CANCELLED, message = "낙상 아님으로 취소됨") }
                discardOriginal(r)
                return
            }
            val body = com.google.gson.JsonObject().apply {
                addProperty("capturedAt", Instant.parse(r.startedAt).toString())
                add("speakerTurns", com.google.gson.JsonArray().apply {
                    d.turns.forEach { s ->
                        add(com.google.gson.JsonObject().apply {
                            addProperty("start", s.start); addProperty("end", s.end); addProperty("cluster", s.cluster ?: 0)
                        })
                    }
                })
                add("nurseSimilarity", com.google.gson.JsonObject().apply { d.nurseSimilarity.forEach { (c, v) -> addProperty(c.toString(), v) } })
            }
            val summary = "%.1f초 녹음 · 화자 구분 %.1f초 · 서버 처리(B)".format(d.audioSec, (System.currentTimeMillis() - t) / 1000.0)
            set(id) { it.copy(status = CaptureStatus.DONE, message = summary) }
            val p = PendingSend(
                moveToPendingDir(r), body.toString(), maxOf(ceil(d.audioSec * 1000).toLong(), 1L), summary,
                queued.tagCode, queued.alertId, queued.targetResolved, serverPipeline = true,
            )
            addPending(id, p)
            send(id, p)
        } catch (e: Exception) {
            set(id, failure(e))
            discardOriginal(r)
        } catch (e: LinkageError) {
            set(id, failure(IllegalStateException("네이티브 라이브러리를 읽지 못함", e)))
            discardOriginal(r)
        }
    }

    /** B 접수 결과. captureId 가 null 이면 말소리 없음 */
    private class ServerAccepted(val captureId: String?, val utterances: List<Utterance>, val lowConfidence: Boolean)

    /**
     * B 접수를 보내고 끝날 때까지 2초마다 묻는다(최대 [SERVER_JOB_WAIT_MS]). FAILED 는 서버 오류 코드 그대로 ApiException 으로 던져
     * /api/captures 와 같은 실패 규칙(captureFailureAction)을 탄다. 오래 걸리면 전송 실패로 두고, 다시 보내면 서버가 같은 작업을 돌려준다
     */
    private suspend fun submitServerPipeline(server: NightingaleApi, body: String): ServerAccepted {
        var job = server.submitServerCapture(body)
        val deadline = System.currentTimeMillis() + SERVER_JOB_WAIT_MS
        while (job.status == "PROCESSING") {
            if (System.currentTimeMillis() > deadline) throw ApiException(-1, "서버 처리가 오래 걸립니다. 다시 보내면 이어서 확인합니다")
            kotlinx.coroutines.delay(2000)
            job = try {
                server.serverCaptureJob(job.jobId)
            } catch (e: ApiException) {
                // 서버가 다시 켜져 작업이 사라졌으면 같은 본문으로 다시 낸다(같은 clientCaptureId)
                if (e.errorCode == "CHARTING_SERVER_JOB_NOT_FOUND") server.submitServerCapture(body) else throw e
            }
        }
        return when (job.status) {
            "ACCEPTED" -> ServerAccepted(job.captureId!!, job.utterances.orEmpty(), job.lowConfidence)
            "NO_SPEECH" -> ServerAccepted(null, emptyList(), false)
            else -> throw ApiException(409, job.errorCode, job.message ?: "서버 처리 실패 (${job.errorCode})")
        }
    }

    /** 서버 STT 진행. durationMs 는 업로드 완료 때 서버에 알린 음성 길이 */
    private class ServerStt(val durationMs: Long, val result: Deferred<TranscriptionResponse>)

    /**
     * 서버 STT 를 쓸 수 있으면 원본 업로드 → 전사를 바로 시작한다. 폰은 그동안 화자 분리를 한다.
     * 업로드는 접수 때와 같은 clientUploadId 라 접수 단계(sendOnce)는 READY 자산을 다시 쓰고 파일을 다시 올리지 않는다.
     * 쓸 수 없으면(설정 끔·Fake·m4a 아님·길이를 모름) null → 폰 STT
     */
    private fun startServerStt(r: RecordingResult, clientUploadId: String): ServerStt? {
        if (speechMode() != SpeechMode.SERVER_STT || !r.file.extension.equals("m4a", ignoreCase = true)) return null
        val durationMs = mediaDurationMs(r.file) ?: return null
        val server = api()
        // 실패를 Deferred 에만 담는다. 큐 scope 로 올라가 다른 녹음 처리를 멈추지 않게 따로 SupervisorJob 아래 둔다
        val job = scope.async(Dispatchers.IO + SupervisorJob()) {
            val checksum = sha256Base64(r.file)
            val asset = server.createAudioUpload(AudioUploadCreateRequest(clientUploadId, "audio/mp4", r.file.length(), checksum))
            if (asset.status != "READY") {
                server.uploadAudio(asset.uploadUrl!!, asset.uploadHeaders.orEmpty(), r.file)
                server.completeAudioUpload(asset.audioAssetId, AudioUploadCompleteRequest(checksum, durationMs))
            }
            server.transcribeAudio(asset.audioAssetId)
        }
        return ServerStt(durationMs, job)
    }

    private fun mediaDurationMs(file: File): Long? = try {
        MediaMetadataRetriever().run {
            try {
                setDataSource(file.path)
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
            } finally {
                release()
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "녹음 길이 읽기 실패 ${file.name}", e)
        null
    }

    /** 전송에 실패한 녹음을 다시 보낸다 */
    fun resend(id: String) {
        val p = pending[id] ?: return
        scope.launch { send(id, p) }
    }

    /** 같은 녹음을 동시에 두 번 보내지 않는다(수동 재전송·경보 목록 수신·앱 시작 재전송이 겹칠 때) */
    private suspend fun send(id: String, p: PendingSend) {
        if (!sending.tryEnter(id)) return
        try {
            if (pending[id] !== p) return   // 그사이 접수·취소됨
            sendOnce(id, p)
        } finally {
            sending.exit(id)
        }
    }

    private suspend fun sendOnce(id: String, p: PendingSend) {
        val r = p.recording
        if (!p.targetResolved) {
            // 경보 목록 없이 보내면 후속 기록이어야 할 구술이 라운딩으로 나간다. 연결되면 onAlertsReady 가 다시 부른다
            if (!alertsReady()) {
                set(id) { it.copy(status = CaptureStatus.SEND_FAILED, message = "${p.summary} · 경보 목록을 받으면 자동으로 보냅니다") }
                return
            }
            p.alertId = followupAlertId(r.emrPatientId, p.tagCode, r.startedAt, r.endedAt)
            p.targetResolved = true
            persistPending()   // 정한 경보를 남겨 앱을 다시 켜도 같은 경보로 보낸다
        }
        // 업로드 전에 확인해 쓰이지 않을 음성을 올리지 않는다. 업로드 도중 취소된 음성은 서버가 하루 뒤 지운다
        if (cancelled(p.alertId)) {
            discardCancelled(id, p)
            return
        }
        // 서버 업로드 허용 형식이 아니면 처리 결과만 남긴다 (시연용 wav)
        val mime = if (r.file.extension.equals("m4a", ignoreCase = true)) "audio/mp4" else null
        if (mime == null) {
            dropPending(id)
            set(id) { it.copy(message = "${p.summary} · ${r.file.extension} 은 전송하지 않음") }
            discardOriginal(r)
            return
        }
        set(id) { it.copy(status = CaptureStatus.SENDING, message = p.summary) }
        val server = api()
        var audioIdReset = false
        var changedToRounding = false
        while (true) {
            try {
                val captureId: String? = withContext(Dispatchers.IO) {
                    val checksum = sha256Base64(r.file)
                    val durationMs = p.audioDurationMs
                    val asset = server.createAudioUpload(AudioUploadCreateRequest(p.clientUploadId, mime, r.file.length(), checksum))
                    if (asset.status != "READY") {
                        server.uploadAudio(asset.uploadUrl!!, asset.uploadHeaders.orEmpty(), r.file)
                        server.completeAudioUpload(asset.audioAssetId, AudioUploadCompleteRequest(checksum, durationMs))
                    }
                    if (cancelled(p.alertId)) return@withContext null
                    if (p.serverPipeline) {
                        val accepted = submitServerPipeline(server, captureBody(p, asset.audioAssetId))
                        if (accepted.captureId == null) return@withContext NO_SPEECH_MARK
                        set(id) { it.copy(utterances = accepted.utterances, lowConfidence = accepted.lowConfidence) }
                        accepted.captureId
                    } else {
                        server.submitCapture(captureBody(p, asset.audioAssetId)).captureId
                    }
                }
                if (captureId == null) {
                    discardCancelled(id, p)
                    return
                }
                if (captureId == NO_SPEECH_MARK) {
                    dropPending(id)
                    set(id) { it.copy(status = CaptureStatus.NO_SPEECH, message = "${p.summary} · 서버가 말소리를 인식하지 못했습니다") }
                    discardOriginal(r)
                    return
                }
                Log.i(TAG, "$id 접수 captureId=$captureId")
                // 카드를 접수됨으로 먼저 남긴다. 그 사이 꺼지면 다음 시작 때 카드를 보고 미전송 기록·원본만 지운다
                set(id) { it.copy(status = CaptureStatus.SENT, captureId = captureId, message = "${p.summary} · 접수됨") }
                dropPending(id)
                scope.launch { pollDraft(id, captureId, p.summary) }
                discardOriginal(r)
                return
            } catch (e: Exception) {
                Log.w(TAG, "$id 전송 실패", e)
                when (captureFailureAction(e)) {
                    CaptureFailureAction.CANCEL -> {
                        discardCancelled(id, p)
                        return
                    }
                    CaptureFailureAction.RESET_AUDIO -> {
                        // 원격 NOT_FALL 신호가 먼저 pending을 지웠다면 새 음성을 만들지 않는다.
                        if (pending[id] !== p || cancelled(p.alertId)) {
                            discardCancelled(id, p)
                            return
                        }
                        if (!audioIdReset) {
                            audioIdReset = true
                            p.clientUploadId = UUID.randomUUID().toString()
                            try {
                                persistPendingNow()
                            } catch (saveError: Exception) {
                                set(id) {
                                    it.copy(
                                        status = CaptureStatus.SEND_FAILED,
                                        message = "${p.summary} · 새 업로드 ID 저장 실패: ${saveError.message.orEmpty()}",
                                    )
                                }
                                return
                            }
                            Log.i(TAG, "$id 삭제/실패 음성 자산을 새 clientUploadId로 재업로드")
                            continue
                        }
                    }
                    CaptureFailureAction.ROUNDING -> {
                        if (!changedToRounding && p.alertId != null) {
                            changedToRounding = true
                            p.alertId = null
                            p.targetResolved = true
                            try {
                                persistPendingNow()
                            } catch (saveError: Exception) {
                                set(id) {
                                    it.copy(
                                        status = CaptureStatus.SEND_FAILED,
                                        message = "${p.summary} · 라운딩 전환 저장 실패: ${saveError.message.orEmpty()}",
                                    )
                                }
                                return
                            }
                            Log.i(TAG, "$id 경보 연결 불일치로 일반 라운딩 기록으로 전환")
                            continue
                        }
                    }
                    CaptureFailureAction.TERMINAL -> {
                        dropPending(id)
                        val why = e.message.orEmpty()
                        set(id) { it.copy(status = CaptureStatus.FAILED, message = "${p.summary} · $why") }
                        discardOriginal(r)
                        return
                    }
                    CaptureFailureAction.RETRY -> Unit
                }
                val why = if (e is ApiException && e.code == 401) "로그인이 필요합니다" else e.message.orEmpty()
                set(id) { it.copy(status = CaptureStatus.SEND_FAILED, message = "${p.summary} · $why") }
                return
            }
        }
    }

    private suspend fun discardCancelled(id: String, p: PendingSend) {
        dropPending(id)
        set(id) { it.copy(status = CaptureStatus.CANCELLED, message = "${p.summary} · 서버에서 취소·폐기됨") }
        discardOriginal(p.recording)
    }

    /** 접수 뒤 초안은 서버가 비동기로 만든다(알림 없음). 1초마다 최대 30번 물어 draftId 가 오면 알린다 */
    private suspend fun pollDraft(id: String, captureId: String, summary: String) {
        repeat(30) {
            kotlinx.coroutines.delay(1000)
            val draftId = try { api().captureDraft(captureId) } catch (e: Exception) { null }
            if (draftId != null) {
                set(id) { it.copy(draftId = draftId, message = "$summary · 서버가 정리 중") }
                onDraftReady?.invoke(captureId, draftId)
                return
            }
        }
        set(id) { it.copy(message = "$summary · 접수됨. 서버 기록은 아직 정리 중") }
    }

    /** /api/captures 본문. 모듈이 채운 capturedAt·utterances 에 앱이 아는 값을 더한다 */
    private fun captureBody(p: PendingSend, audioAssetId: String): String =
        CaptureRestore.captureBody(p.resultJson, p.clientCaptureId, p.alertId, p.tagCode, audioAssetId, p.recording.visitId)

    private fun sha256Base64(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return Base64.getEncoder().encodeToString(digest.digest())
    }

    /** 서버는 발화 끝이 음성 길이를 넘으면 거절한다. 디코딩 길이를 올림하고, 혹시 넘는 발화가 있으면 거기에 맞춘다 */
    private fun audioDurationMs(audioSec: Double, utterances: List<Utterance>): Long =
        maxOf(ceil(audioSec * 1000).toLong(), utterances.maxOfOrNull { it.endMs } ?: 0L, 1L)

    /** 원본을 지운다. 개발용 보관을 켰으면 옮긴다 */
    private suspend fun discardOriginal(r: RecordingResult) {
        if (settings.keepRecordings && r.visitId != TEST_VISIT) keepOriginal(r.file) else r.file.delete()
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

    private fun set(id: String, f: (VisitCapture) -> VisitCapture) {
        _state.update { list -> list.map { if (it.id == id) f(it) else it } }
        persist()
    }

    private fun remove(id: String) {
        _state.update { list -> list.filterNot { it.id == id } }
        persist()
    }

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
        const val CANCELLED_TTL_MS = 60 * 60 * 1000L
        const val TEST_VISIT = "test"
        const val SERVER_JOB_WAIT_MS = 180_000L
        /** sendOnce 안에서 B 의 말소리 없음을 알리는 표시(접수 ID 자리) */
        const val NO_SPEECH_MARK = "no-speech"
    }
}

/**
 * 서버 STT 구간 → speech-core 구간. 단어는 토큰("▁" + 단어, Merge.join 이 공백으로 바꾼다)이 되어
 * 화자가 바뀌는 곳에서 구간을 나누는 데 쓰인다.
 * 서버는 발화 끝이 업로드 때 알린 음성 길이를 넘으면 거절하므로 디코딩 길이와 알린 길이 중 짧은 쪽으로 자른다
 */
internal fun TranscriptionResponse.toSegments(audioSec: Double, declaredMs: Long): List<Segment> {
    val limit = minOf(audioSec, declaredMs / 1000.0) - 0.001
    return segments.mapNotNull { s ->
        val start = s.start.coerceIn(0.0, limit)
        val end = s.end.coerceIn(start, limit)
        if (s.text.isBlank() || s.start >= limit) return@mapNotNull null
        val tokens = s.words.orEmpty().filter { it.word.isNotBlank() }
            .map { Token(it.start.coerceIn(start, end), "▁" + it.word.trim()) }
        Segment(start, end, s.text.trim(), tokens = tokens)
    }
}

internal enum class CaptureFailureAction { CANCEL, RESET_AUDIO, ROUNDING, TERMINAL, RETRY }

/** HTTP 409 하나로 뭉개지 않고 서버 업무 코드에 따라 재시도 수명을 결정한다. */
internal fun captureFailureAction(error: Exception): CaptureFailureAction {
    if (error !is ApiException) return CaptureFailureAction.RETRY
    return when (error.errorCode) {
        "CHARTING_ALERT_NOT_FALL", "CHARTING_AUDIO_DELETED" -> CaptureFailureAction.CANCEL
        "CHARTING_AUDIO_EXPIRED", "CHARTING_AUDIO_FAILED", "CHARTING_AUDIO_UPLOAD_ID_REUSED" -> CaptureFailureAction.RESET_AUDIO
        "CHARTING_ALERT_NOT_FALL_TYPE", "CHARTING_ALERT_TAG_MISMATCH" -> CaptureFailureAction.ROUNDING
        "CHARTING_AUDIO_NOT_FOUND",
        "CHARTING_AUDIO_NOT_OWNED",
        "CHARTING_AUDIO_ALREADY_USED",
        "CHARTING_AUDIO_UPLOAD_MISMATCH",
        "CHARTING_UTTERANCE_OUT_OF_AUDIO" -> CaptureFailureAction.TERMINAL
        else -> CaptureFailureAction.RETRY
    }
}
