package com.nightingale.staff.data

import com.google.gson.JsonElement

/*
 * 서버와 주고받는 데이터 모양. 웹 대시보드 frontend/src/api/types.ts, realtime/envelope.ts와 같다
 * (backend/README.md: "이름·payload는 웹 대시보드 … 와 노션 API 명세서가 같다").
 * 시각은 모두 UTC ISO-8601 문자열. Gson으로 변환하므로 필드 이름을 JSON 키와 똑같이 둔다.
 */

/** WebSocket 봉투 {type, seq, ts, payload}. payload는 type에 따라 다르므로 JsonElement로 받아 나중에 변환한다 */
data class Envelope(val type: String, val seq: Long, val ts: String, val payload: JsonElement?)

// ---- 도면 ----
data class Zone(val id: String, val kind: String, val label: String, val polygon: List<List<Double>>)
data class Anchor(val id: String, val x: Double, val y: Double)
data class Bed(val id: String, val zoneId: String, val label: String, val x: Double, val y: Double, val radiusM: Double)
data class WardLayout(
    val configVersion: String,
    val unit: String,
    val bounds: List<Double>,
    val zones: List<Zone> = emptyList(),
    val anchors: List<Anchor> = emptyList(),
    val beds: List<Bed> = emptyList(),
)

// ---- 사람·장치 ----
data class Nurse(val id: String, val name: String)
data class Patient(
    val emrPatientId: String,
    val name: String,
    val zoneId: String?,
    val roomLabel: String,
    val bedLabel: String,
    val fallHighRisk: Boolean,
    val tagId: String?,                // 서버 장치 코드(patient-tag-01). 방문·접수에 보내는 값
    val tagUwbAddress: String? = null, // 그 태그의 UWB 주소("33:33"). 폰 근접 측거에 쓰는 값
)
data class DeviceStatus(
    val deviceId: String, val kind: String, val label: String,
    val online: Boolean, val battery: Int?, val lastSeenAt: String?,
)

// ---- 위치 (UWB 계획서 6.2). 서버가 계산한 결과만 받는다 ----
data class Position(
    val targetId: String,
    val targetKind: String,          // patient_tag / nurse_phone
    val emrPatientId: String?,
    val x: Double?,                  // m. 위치 미상이면 null
    val y: Double?,
    val zoneId: String?,
    val state: String,               // valid / degraded / stale / unknown
    val measuredAt: String,
    val replay: Boolean = false,
)

// ---- 경보·방문 ----
data class SafetyEvent(
    val id: String,
    val kind: String,                // fall / fall_suspected / exit_approach / pattern_change
    val status: String = "open",     // open / confirmed / closed
    val result: String? = null,      // FALL / NOT_FALL / CHECKED (ALM-04와 같은 대문자. CHECKED는 위험 구역 접근). 현장 확인 전이면 null
    val emrPatientId: String,
    val occurredAt: String,
    val zoneId: String?,
    val roomLabel: String?,
    val bedLabel: String?,
    val evidence: String,
    val receivedCount: Int = 0,
    val deliveryFailed: Boolean = false,
    val arrivedBy: String?,
    val arrivedAt: String?,
    val closedAt: String?,
    val draftId: String?,
    /** 경보를 낸 환자 태그 코드(patient-tag-01). 환자 미확인 경보를 방문 태그로 맞출 때 쓴다. 태그 없는 경보(이상행동)는 null */
    val tagId: String? = null,
    /**
     * 현장 확인 시각. 현장 확인 응답(ALM-04)·경보 목록에서 채운다. 실시간 메시지(safety.event.*)에는 없어 받은 값을 지우지 않는다(WardStore.putEvent).
     * 낙상 맞음(FALL)은 웹에서 초안을 확정할 때까지 closedAt 이 없어, 확인한 카드의 시각은 이 값을 쓴다
     */
    val confirmedAt: String? = null,
)

/**
 * 서버 safety.event.* payload(backend SafetyEventPayload). 앱 모델과 거의 같지만 bedNo가 숫자고 evidence·emrPatientId가 null일 수 있어
 * 한 번 받아서 SafetyEvent로 바꾼다. 가짜 서버가 보내는 SafetyEvent JSON도 그대로 읽힌다.
 */
data class SafetyEventDto(
    val id: String,
    val kind: String? = null,
    val status: String? = null,
    val result: String? = null,
    val emrPatientId: String? = null,
    val occurredAt: String? = null,
    val zoneId: String? = null,
    val roomLabel: String? = null,
    val bedLabel: String? = null,
    val bedNo: Int? = null,
    val evidence: String? = null,
    val receivedCount: Int? = null,
    val deliveryFailed: Boolean? = null,
    val arrivedBy: String? = null,
    val arrivedAt: String? = null,
    val closedAt: String? = null,
    val draftId: String? = null,
    val tagId: String? = null,
) {
    fun toEvent() = SafetyEvent(
        id = id, kind = kind ?: "fall_suspected", status = status ?: "open", result = result,
        emrPatientId = emrPatientId ?: "", occurredAt = occurredAt ?: "", zoneId = zoneId, roomLabel = roomLabel,
        bedLabel = bedLabel ?: bedNo?.let { "${it}번 침상" }, evidence = evidence ?: "",
        receivedCount = receivedCount ?: 0, deliveryFailed = deliveryFailed ?: false,
        arrivedBy = arrivedBy, arrivedAt = arrivedAt, closedAt = closedAt, draftId = draftId, tagId = tagId,
    )
}
data class Visit(
    val id: String,
    val emrPatientId: String,
    val nurseName: String,
    val startedAt: String,
    val endedAt: String?,
    val method: String,              // uwb / manual / replay
)

// ---- 스냅샷 ----
data class WardSnapshot(
    val wardId: String,
    val wardName: String,
    val seq: Long,
    val layout: WardLayout?,
    val nurses: List<Nurse> = emptyList(),
    val patients: List<Patient> = emptyList(),
    val positions: List<Position> = emptyList(),
    val openEvents: List<SafetyEvent> = emptyList(),
    val lastVisits: List<Visit> = emptyList(),
    val devices: List<DeviceStatus> = emptyList(),
)

// ---- 초안 ----
data class DraftSource(val kind: String, val id: String)   // kind: capture(구술 접수 ID). 실서버·가짜 서버 모두 접수에서 초안이 나온다
data class Draft(
    val id: String,
    val version: Int,                // 동시 수정 감지용. PUT에 그대로 돌려보낸다
    val status: String,              // draft / confirmed / copied
    val source: DraftSource,
    val emrPatientId: String,
    val focus: String,
    val data: String,
    val action: String,
    val response: String,
    val dictation: String,
    val generatedBy: String,         // llm / fallback
    val confirmedBy: String?,
    val confirmedAt: String?,
    val copiedAt: String?,
    val generationState: String? = null,   // 서버 AI 정리 상태: READY / WAITING_PATIENT / GENERATING / FAILED (실서버만)
    val capturedAt: String? = null,        // 구술(녹음) 시각. 목록 응답에만 있어 상세로만 받으면 비어 있다(WardStore.putDraft 가 합친다)
    val templateType: String? = null,      // ROUNDING / FALL_FOLLOWUP (서버 DraftReviewResponse.templateType)
    val alertId: String? = null,           // FALL_FOLLOWUP 이면 대상 낙상 경보 ID (서버 DraftReviewResponse.alertId)
)
data class DraftUpdate(val version: Int, val focus: String, val data: String, val action: String, val response: String)
/** 초안 확정. 확정자는 로그인 간호사(서버는 토큰). 낙상 확인 결과 입력은 없다(낙상 여부는 경보 현장 확인·후속 초안 확정으로 정해진다) */
data class DraftConfirm(
    val version: Int,
    val confirmedBy: String,
)

// ---- 미처리 ----
data class BindingCandidate(val emrPatientId: String, val name: String? = null, val roomLabel: String? = null, val bedLabel: String? = null)
data class PendingItem(
    val kind: String,                // unconfirmed_event / binding_needed / draft_review / uncopied_record
    val id: String,
    val eventId: String? = null,
    val eventKind: String? = null,
    val emrPatientId: String? = null,
    val draftId: String? = null,
    val occurredAt: String? = null,
    val dictationId: String? = null,
    val text: String? = null,
    val nurseName: String? = null,
    val candidates: List<BindingCandidate>? = null,
    val createdAt: String? = null,
    val confirmedAt: String? = null,
)
data class PendingList(val items: List<PendingItem> = emptyList())

// ---- 로그인 (API-01·02) ----
data class AuthNurse(val staffId: String, val name: String, val role: String, val wardId: String, val shift: String, val phoneDeviceId: String?)
data class LoginRequest(val loginId: String, val password: String, val shift: String? = null)
data class LoginResponse(val accessToken: String, val tokenType: String, val expiresAt: String, val nurse: AuthNurse)

// ---- 앱 전용 (임시 — 백엔드와 확정 필요) ----
/** 방문 시작. 앱이 UWB 근접으로 판단했을 때 보낸다. 서버는 tagId → 환자 매핑, 열린 경보의 도착 기록을 한다 */
data class VisitStartRequest(val tagId: String, val source: String = "AUTO", val startedAt: String)
/** 방문 종료. endType: out_of_range(1 m 밖 1초) / other_patient(다른 환자 방문 시작) / timeout(30분) / manual */
data class VisitEndRequest(val endType: String, val endedAt: String)

// ---- 음성 업로드·접수 (CHT-01). 서버 charting/dto 와 같은 필드 ----
data class AudioUploadCreateRequest(val clientUploadId: String, val mimeType: String, val sizeBytes: Long, val checksum: String)
data class AudioUploadCreateResponse(
    val audioAssetId: String,
    val status: String,                  // UPLOAD_PENDING / READY
    val uploadUrl: String? = null,       // READY 면 null
    val uploadHeaders: Map<String, String>? = null,
)
data class AudioUploadCompleteRequest(val checksum: String, val durationMs: Long)
data class AudioAssetResponse(val audioAssetId: String, val status: String, val durationMs: Long)
data class CaptureCreateResponse(val captureId: String)
/** 서버 STT 결과. 시각은 녹음 시작 기준 초. 화자는 없다(기기 화자 분리를 붙인다) */
data class TranscriptionResponse(val model: String?, val durationSec: Double?, val segments: List<TranscriptionSegment> = emptyList())
data class TranscriptionSegment(val start: Double, val end: Double, val text: String, val words: List<TranscriptionWord>? = null)
data class TranscriptionWord(val start: Double, val end: Double, val word: String)
/** 서버 처리 접수(B) 작업. status: PROCESSING / ACCEPTED / NO_SPEECH / FAILED */
data class ServerCaptureJob(
    val jobId: String,
    val status: String,
    val captureId: String? = null,
    val errorCode: String? = null,
    val message: String? = null,
    val utterances: List<com.nightingale.speech.Utterance>? = null,
    val lowConfidence: Boolean = false,
)
/** GET /api/captures/{id}/draft. 초안이 아직 없으면 draftId=null (1초 간격, 30초까지 다시 묻는다) */
data class CaptureDraftResponse(val captureId: String, val draftId: String?)

// ---- 실서버 응답 모양 (backend dto). RemoteApi가 받아서 위의 앱 모델로 바꾼다 ----
/** GET /api/wards/{wardId}/devices 한 건 */
data class DeviceDto(
    val deviceId: String, val kind: String, val board: String?, val uwbAddress: String?,
    val wardId: String?, val staffId: String?, val emrPatientId: String?,
    val online: Boolean = false, val battery: Int? = null, val lastSeenAt: String? = null,
)
/** GET /api/patients/{id} */
data class PatientDetailDto(
    val emrPatientId: String, val name: String, val roomName: String?, val bedNo: Int?,
    val fallHighRisk: Boolean = false, val diagnosis: String? = null, val status: String? = null, val tagId: String?,
    val emrStale: Boolean = false,
)
/** GET /api/drafts?emrPatientId=&date= 한 건 (목록용). 필드 현재 값만 있고 발화·근거는 없다 */
data class DraftSummaryDto(
    val draftId: String, val captureId: String, val version: Int, val status: String, val templateType: String?,
    val capturedAt: String?, val confirmedAt: String?, val fields: List<DraftFieldValue> = emptyList(),
    val generationState: String? = null, val aiFields: List<DraftFieldValue> = emptyList(), val generationRevision: Int = 0,
)
data class DraftFieldValue(val fieldKey: String, val value: String?)
/** GET /api/drafts/{id} (검토용 상세) 중 앱이 쓰는 부분 */
data class DraftReviewDto(
    val draftId: String, val captureId: String, val version: Int, val status: String, val templateType: String?,
    val confirmedAt: String?, val confirmedBy: String?, val copiedAt: String?,
    val patientMatch: PatientMatchDto?, val utterances: List<UtteranceDto> = emptyList(), val fields: List<DraftFieldValue> = emptyList(),
    val generationState: String? = null, val aiFields: List<DraftFieldValue> = emptyList(), val generationRevision: Int = 0,
    val alertId: String? = null,
)
data class PatientMatchDto(val status: String?, val method: String?, val patientId: String?, val reason: String?, val candidates: List<PatientCandidateDto> = emptyList())
data class PatientCandidateDto(val tagId: String?, val patientId: String?, val displayName: String?, val roomName: String?, val bedNo: Int?)
data class UtteranceDto(val sequence: Int, val speaker: String?, val text: String?, val startMs: Long?, val endMs: Long?)
/** PATCH /api/drafts/{id}/fields */
data class DraftFieldsUpdateRequest(val version: Int, val fields: List<DraftFieldValue>)
data class DraftUpdateResponse(val draftId: String, val version: Int, val status: String, val updatedAt: String?)
/** GET /api/alerts?emrPatientId=&page=&size= (S15P31C101-605). 토큰의 병동, 발생 시각 최신순, OPEN·CONFIRMED·CLOSED 모두 */
data class AlertPageDto(val items: List<AlertSummaryDto> = emptyList(), val page: Int = 0, val size: Int = 0, val totalElements: Long = 0, val totalPages: Int = 0)
data class AlertSummaryDto(
    val alertId: String, val type: String?, val status: String?, val result: String?, val emrPatientId: String?,
    val tagId: String? = null,
    val roomName: String?, val bedNo: Int?, val fallHighRisk: Boolean?, val source: String?,
    val occurredAt: String?, val arrivedAt: String?, val arrivedBy: String?, val confirmedAt: String?, val confirmedBy: String?, val closedAt: String?,
) {
    fun toEvent() = SafetyEvent(
        id = alertId,
        kind = when (type) { "FALL" -> "fall"; "FALL_SUSPECT" -> "fall_suspected"; else -> type?.lowercase() ?: "fall_suspected" },
        status = status?.lowercase() ?: "open", result = result,
        emrPatientId = emrPatientId ?: "", occurredAt = occurredAt ?: "", zoneId = null, roomLabel = roomName,
        bedLabel = bedNo?.let { "${it}번 침상" }, evidence = "",
        arrivedBy = arrivedBy, arrivedAt = arrivedAt, closedAt = closedAt, draftId = null, tagId = tagId, confirmedAt = confirmedAt,
    )
}
/** POST /api/alerts/{id}/confirm. result: 낙상 계열은 FALL / NOT_FALL, 위험 구역 접근은 CHECKED (다르면 409) */
data class AlertConfirmRequest(val result: String)
/** status: FALL 은 CONFIRMED, NOT_FALL·CHECKED 는 CLOSED. closedAt: NOT_FALL·CHECKED 이면 확인 시각, FALL 은 후처리 초안 확정 전까지 null */
data class AlertConfirmResponse(
    val alertId: String, val status: String, val result: String?, val confirmedAt: String?, val confirmedBy: String?,
    val closedAt: String? = null,
)

/** 간호사 작성본(fields)이 비어 있으면 AI 참고본(aiFields)을 보여 준다(앱은 읽기 전용) */
private fun mergeFields(fields: List<DraftFieldValue>, aiFields: List<DraftFieldValue>): Map<String, String> {
    val ai = aiFields.associate { it.fieldKey to (it.value ?: "") }
    val nurse = fields.associate { it.fieldKey to (it.value ?: "") }
    return (ai.keys + nurse.keys).associateWith { k -> nurse[k]?.takeIf { it.isNotBlank() } ?: ai[k] ?: "" }
}

/** 서버 초안 → 앱 Draft. status는 앱에서 소문자, 환자는 매칭된 환자(없으면 빈 문자열), 구술 원문은 발화를 이어 붙인다 */
fun DraftReviewDto.toDraft(): Draft {
    val f = mergeFields(fields, aiFields)
    val dictation = utterances.sortedBy { it.sequence }.joinToString("\n") { u ->
        val who = when (u.speaker) { "NURSE" -> "간호사"; "PATIENT" -> "환자"; "OTHER" -> "기타"; else -> "미상" }
        "$who: ${u.text.orEmpty()}"
    }
    return Draft(
        id = draftId, version = version, status = status.lowercase(), source = DraftSource("capture", captureId),
        emrPatientId = patientMatch?.patientId ?: "",
        focus = f["focus"] ?: "", data = f["data"] ?: "", action = f["action"] ?: "", response = f["response"] ?: "",
        dictation = dictation, generatedBy = "llm",
        confirmedBy = confirmedBy, confirmedAt = confirmedAt, copiedAt = copiedAt, generationState = generationState,
        templateType = templateType, alertId = alertId,
    )
}

fun DraftSummaryDto.toDraft(emrPatientId: String): Draft {
    val f = mergeFields(fields, aiFields)
    return Draft(
        id = draftId, version = version, status = status.lowercase(), source = DraftSource("capture", captureId),
        emrPatientId = emrPatientId,
        focus = f["focus"] ?: "", data = f["data"] ?: "", action = f["action"] ?: "", response = f["response"] ?: "",
        dictation = "", generatedBy = "llm",
        confirmedBy = null, confirmedAt = confirmedAt, copiedAt = null, generationState = generationState, capturedAt = capturedAt,
        templateType = templateType,
    )
}
