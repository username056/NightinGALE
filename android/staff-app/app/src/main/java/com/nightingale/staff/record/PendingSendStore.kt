package com.nightingale.staff.record

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.UUID

/**
 * 처리는 끝났지만 접수하지 못한 녹음 한 건. 앱을 다시 켜도 같은 ID 로 이어 보내려고 폰에 남긴다.
 * - clientUploadId·clientCaptureId 는 처음 만든 값을 그대로 쓴다(서버 멱등 키). 다시 만들면 중복 접수된다
 * - alertId·targetResolved: 녹음이 끝날 때(또는 미뤘다가 보낼 때) 정한 낙상 경보. 정했으면 그대로 보내고, 못 정했으면 다시 연결된 뒤 정한다
 * - resultJson: speech-core CaptureResult.toJson() 그대로(capturedAt·utterances). B 는 capturedAt·speakerTurns·nurseSimilarity. 접수 본문의 바탕
 * - audioPath: CaptureQueue 가 녹음기 폴더에서 옮겨 둔 원본. 녹음기는 앱 시작 때 자기 폴더를 비운다
 */
data class PendingSendRecord(
    val id: String,
    val visitId: String,
    val emrPatientId: String,
    val audioPath: String,
    val startedAt: String,
    val endedAt: String,
    val durationSec: Long,
    val reason: String,
    val resultJson: String,
    val audioDurationMs: Long,
    val summary: String,
    val tagCode: String?,
    val alertId: String?,
    val targetResolved: Boolean,
    val clientUploadId: String,
    val clientCaptureId: String,
    /** 서버 처리 접수(B). resultJson 은 capturedAt·speakerTurns·nurseSimilarity. 예전 파일에는 없어 false */
    val serverPipeline: Boolean = false,
) {
    /** Gson 은 빠진 필드를 null 로 채운다. 멱등 키나 원본 경로가 비면 이어 보낼 수 없다 */
    @Suppress("SENSELESS_COMPARISON")
    fun isUsable(): Boolean =
        id != null && visitId != null && emrPatientId != null && audioPath != null && startedAt != null &&
            endedAt != null && reason != null && resultJson != null && summary != null &&
            clientUploadId != null && clientCaptureId != null &&
            id.isNotBlank() && audioPath.isNotBlank() && clientUploadId.isNotBlank() && clientCaptureId.isNotBlank()
}

/**
 * 미전송 녹음 목록 파일(noBackupFilesDir/pending-sends.json). 안드로이드 API 없이 java.io·Gson 만 써 JVM 테스트에서 그대로 돈다.
 * 임시 파일에 쓴 뒤 바꿔 끼워 쓰다 꺼져도 이전 내용이 남는다.
 */
class PendingSendStore(private val file: File) {
    private val gson = Gson()

    fun load(): List<PendingSendRecord> = try {
        if (!file.exists()) emptyList() else {
            val type = object : TypeToken<List<PendingSendRecord?>>() {}.type
            val list: List<PendingSendRecord?> = gson.fromJson(file.readText(), type) ?: emptyList()
            list.filterNotNull().filter { it.isUsable() }.distinctBy { it.id }
        }
    } catch (e: Exception) { emptyList() }

    /** 목록 전체를 쓴다. 비면 파일을 지운다 */
    fun save(records: List<PendingSendRecord>) {
        if (records.isEmpty()) { file.delete(); File(file.path + ".tmp").delete(); return }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(gson.toJson(records))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}

/** 앱 시작 때 카드 목록과 미전송 목록을 맞춘 결과 */
data class RestorePlan(
    /** 화면에 띄울 카드. 이어 보낼 건은 전송 실패(자동 재전송 대기), 이어 할 수 없는 건은 실패 */
    val cards: List<VisitCapture>,
    /** 다시 연결되면 같은 ID 로 보낼 녹음 */
    val resume: List<PendingSendRecord>,
    /** 더 쓸 일이 없어 지울 원본 경로(이미 접수됨·카드 없음) */
    val discardAudio: List<String>,
)

object CaptureRestore {
    const val MSG_PROCESS_INTERRUPTED = "처리 중에 앱이 꺼졌어요. 다시 녹음해 주세요"
    const val MSG_SEND_INTERRUPTED = "전송 전에 앱이 꺼졌어요. 다시 녹음해 주세요"
    const val MSG_AUDIO_MISSING = "원본 음성이 없어 다시 보낼 수 없어요. 다시 녹음해 주세요"
    const val RESUME_SUFFIX = "앱을 다시 켜 연결되면 이어 보냅니다"

    /**
     * - 처리 대기·처리 중이던 카드: 원본이 녹음기 폴더에 있어 이미 지워졌으므로 실패
     * - 미전송 기록 + 카드가 전송 중·전송 실패 + 원본 있음: 이어 보낸다(같은 멱등 키)
     * - 카드가 이미 접수됨(captureId 있음): 접수 직후 꺼진 것. 기록·원본만 지운다
     * - 카드가 없음(목록 상한으로 밀림 등): 기록·원본을 지운다
     * - 원본이 없음: 이어 보낼 수 없어 실패
     * - 전송 중·전송 실패인데 기록이 없음: 예전 버전에서 꺼진 것. 실패
     */
    fun plan(cards: List<VisitCapture>, records: List<PendingSendRecord>, audioExists: (String) -> Boolean): RestorePlan {
        val byId = records.filter { it.isUsable() }.distinctBy { it.id }.associateBy { it.id }
        val cardIds = cards.map { it.id }.toSet()
        val resume = mutableListOf<PendingSendRecord>()
        val discard = mutableListOf<String>()
        byId.values.filter { it.id !in cardIds }.forEach { discard += it.audioPath }
        val fixed = cards.map { v ->
            val rec = byId[v.id]
            when {
                v.status == CaptureStatus.WAITING || v.status == CaptureStatus.PROCESSING ->
                    v.copy(status = CaptureStatus.FAILED, message = MSG_PROCESS_INTERRUPTED).also { rec?.let { discard += it.audioPath } }
                rec != null && (v.captureId != null || v.status == CaptureStatus.SENT) -> { discard += rec.audioPath; v }
                rec != null && (v.status == CaptureStatus.SENDING || v.status == CaptureStatus.SEND_FAILED || v.status == CaptureStatus.DONE) ->
                    if (audioExists(rec.audioPath)) {
                        resume += rec
                        v.copy(status = CaptureStatus.SEND_FAILED, message = "${rec.summary} · $RESUME_SUFFIX")
                    } else v.copy(status = CaptureStatus.FAILED, message = MSG_AUDIO_MISSING)
                rec != null -> { discard += rec.audioPath; v }
                v.status == CaptureStatus.SENDING || v.status == CaptureStatus.SEND_FAILED ->
                    v.copy(status = CaptureStatus.FAILED, message = MSG_SEND_INTERRUPTED)
                else -> v
            }
        }
        return RestorePlan(fixed, resume, discard.distinct())
    }

    /** 서버가 발급한 방문 ID(UUID)면 그대로, 아니면 null */
    fun serverVisitId(visitId: String?): String? =
        visitId?.takeIf { runCatching { UUID.fromString(it) }.isSuccess }

    /**
     * /api/captures 본문. 모듈이 채운 capturedAt·utterances 에 앱이 아는 값을 더한다.
     * org.json 대신 Gson 트리를 써 JVM 테스트에서도 같은 본문을 확인할 수 있다
     */
    fun captureBody(
        resultJson: String, clientCaptureId: String, alertId: String?, tagCode: String?, audioAssetId: String,
        visitId: String? = null,
    ): String {
        val body = JsonParser.parseString(resultJson).asJsonObject
        body.addProperty("clientCaptureId", clientCaptureId)
        body.addProperty("templateType", if (alertId == null) "ROUNDING" else "FALL_FOLLOWUP")
        // 녹음이 끝날 때의 방문 태그. 지금은 태그를 한 번에 하나만 감시한다
        body.add("candidateTagIds", JsonArray().apply { tagCode?.let { add(it) } })
        body.add("alertId", alertId?.let { com.google.gson.JsonPrimitive(it) } ?: JsonNull.INSTANCE)
        body.add("audio", JsonObject().apply { addProperty("audioAssetId", audioAssetId) })
        // 녹음한 방문. 서버는 이 방문이 낙상에 대응한 방문일 때만 후속 기록으로 받는다. 서버 방문 ID(UUID)만 보낸다(가짜 서버·시험 녹음 ID 는 뺌)
        serverVisitId(visitId)?.let { body.addProperty("visitId", it) }
        return body.toString()
    }
}

/** 같은 녹음을 동시에 두 번 보내지 않게 막는다(수동 재전송·재연결·앱 시작 재전송이 겹칠 때) */
class InFlightGuard {
    private val ids = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun tryEnter(id: String): Boolean = ids.add(id)
    fun exit(id: String) { ids.remove(id) }
}
