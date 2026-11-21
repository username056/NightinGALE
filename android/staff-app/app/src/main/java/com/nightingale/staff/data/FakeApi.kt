package com.nightingale.staff.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlin.random.Random

/*
 * 앱 안의 가짜 서버. DB·백엔드가 아직 없어서 화면·흐름을 먼저 만들려고 둔다.
 * 실서버와 같은 NightingaleApi 모양이라 설정에서 바꾸면 코드 수정 없이 실서버로 간다.
 *
 * 시연 공간: SSAFY 2층 일부(assets/map_ward.json)를 병동으로 가정. 좌표는 m, 원점은 지도 왼쪽 위.
 *   221호(대강의실-1) 침상 2개, 222호(LAB실) 침상 1개, 223호(강사실) 침상 1개
 *
 * 낙상 후속 기록(FALL_FOLLOWUP)은 실서버와 같은 상태 전이를 따른다(S15P31C101-722).
 *   접수(CaptureWriteService) → 초안 생성(DraftGenerationWriter) → 초안 확정 시 경보 FALL/CLOSED(DraftConfirmWriter),
 *   현장 확인 NOT_FALL 이면 그 경보의 미확정 후속 기록 정리(FollowupDismissListener). 방문 종료는 초안을 만들지 않는다.
 */
class FakeApi(
    private val scope: CoroutineScope,
    /** 접수 뒤 초안이 만들어지기까지 걸리는 시간(실서버는 AI 정리). 0 이하면 접수 안에서 바로 만든다(테스트용) */
    private val draftDelayMs: Long = 2000,
) : NightingaleApi {
    private val wardId = "ward-3"
    private var seq = 0L
    private val flow = MutableSharedFlow<Envelope>(extraBufferCapacity = 64)

    // ---- 시드 ----
    // 태그 ID = 태그의 UWB 짧은 주소("33:33"). 실서버도 환자 ↔ 태그 매핑 키로 UWB 주소를 쓰기로 함(백엔드 확인 필요)
    private val patients = listOf(
        Patient("P-0001", "김영희", "room-221", "221호", "1번 침상", true, "33:33"),
        Patient("P-0002", "박철수", "room-221", "221호", "2번 침상", false, "33:34"),
        Patient("P-0003", "이말순", "room-222", "222호", "1번 침상", true, "33:35"),
        Patient("P-0004", "최용갑", "room-223", "223호", "1번 침상", false, null),
    )
    // 좌표계: 앱 2병동 지도(assets/lab-layout.json, 공통 도면)와 같다. 단위 m, x 오른쪽, y 위로.
    // 221호 = 도면 오른쪽 병실(room-101 자리), 222호 = 왼쪽 병실(room-303 자리). 223호는 지도에 없는 방이라 좌표가 지도 밖이다
    private val layout = WardLayout(
        configVersion = "lab-2026-11-09-v4", unit = "m", bounds = listOf(-4.9, 0.0, 19.5, 13.6),
        zones = listOf(
            Zone("room-221", "room", "221호", listOf(listOf(7.3, 0.0), listOf(14.6, 0.0), listOf(14.6, 8.1), listOf(7.3, 8.1))),
            Zone("room-222", "room", "222호", listOf(listOf(0.0, 0.0), listOf(7.3, 0.0), listOf(7.3, 8.1), listOf(0.0, 8.1))),
            Zone("room-223", "room", "223호", listOf(listOf(3.2, -16.0), listOf(10.4, -16.0), listOf(10.4, -8.8), listOf(3.2, -8.8))),
            Zone("corridor", "corridor", "복도", listOf(listOf(0.0, 8.1), listOf(19.5, 8.1), listOf(19.5, 10.6), listOf(0.0, 10.6))),
        ),
        // 공통 도면 앵커 실측값을 mapTransform(tx 14.3, ty 7.75, 180°)으로 옮긴 자리
        anchors = listOf(Anchor("anchor-A", 14.3, 7.75), Anchor("anchor-B", 10.2, 8.09), Anchor("anchor-C", 11.5, 0.0)),
        beds = listOf(
            Bed("bed-221-1", "room-221", "1번 침상", 9.2, 4.0, 1.0),
            Bed("bed-221-2", "room-221", "2번 침상", 12.7, 4.0, 1.0),
            Bed("bed-222-1", "room-222", "1번 침상", 3.6, 4.0, 1.0),
            Bed("bed-223-1", "room-223", "1번 침상", 6.4, -12.4, 1.0),
        ),
    )
    private val positions = mutableMapOf(
        "33:33" to doubleArrayOf(9.2, 4.6),
        "33:34" to doubleArrayOf(12.7, 4.6),
        "33:35" to doubleArrayOf(3.6, 4.6),
        "nurse1" to doubleArrayOf(4.0, 9.35),
    )
    /** 위치가 흔들려도 벗어나지 않는 상자 [minX, minY, maxX, maxY](m). 환자는 자기 병실(벽에서 0.6m 안쪽), 간호사는 복도 */
    private val roam = mapOf(
        "33:33" to doubleArrayOf(7.9, 0.6, 14.0, 7.5),
        "33:34" to doubleArrayOf(7.9, 0.6, 14.0, 7.5),
        "33:35" to doubleArrayOf(0.6, 0.6, 6.7, 7.5),
        "nurse1" to doubleArrayOf(0.5, 8.6, 19.0, 10.1),
    )
    private val events = mutableListOf<SafetyEvent>()
    /** 경보 확인자·확인 시각(staffId to ISO 시각). 앱 SafetyEvent 에는 없는 값이라 따로 둔다 */
    private val alertConfirmers = mutableMapOf<String, Pair<String, String>>()
    private val visits = mutableListOf<Visit>()
    private val drafts = mutableMapOf<String, Draft>()
    /** 서버 capture 행. 초안은 source = ("capture", 접수 ID) 로 이 접수를 가리킨다 */
    private val captures = mutableMapOf<String, FakeCapture>()
    /** 음성 자산 상태(READY / DELETED). 같은 clientUploadId 는 같은 자산 */
    private val audioAssets = mutableMapOf<String, String>()
    private val audioByClientUploadId = mutableMapOf<String, String>()
    private var ticker: Job? = null

    private fun now(): String = Instant.now().toString()
    private fun emit(type: String, payload: Any?) {
        val p: JsonElement? = payload?.let { gson.toJsonTree(it) }
        flow.tryEmit(Envelope(type, ++seq, now(), p))
    }
    private fun patientOfTag(tagId: String) = patients.firstOrNull { it.tagId == tagId }

    /** 위치를 1초마다 조금씩 움직여서 보낸다. 서버가 UWB로 계산해 보내는 것과 같은 모양 */
    fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (true) {
                delay(1000)
                for ((id, xy) in positions) {
                    val box = roam.getValue(id)
                    xy[0] = (xy[0] + Random.nextDouble(-0.3, 0.3)).coerceIn(box[0], box[2])
                    xy[1] = (xy[1] + Random.nextDouble(-0.3, 0.3)).coerceIn(box[1], box[3])
                    val isNurse = id == "nurse1"
                    emit(
                        "position.updated",
                        Position(
                            targetId = id, targetKind = if (isNurse) "nurse_phone" else "patient_tag",
                            emrPatientId = if (isNurse) null else patientOfTag(id)?.emrPatientId,
                            x = xy[0], y = xy[1], zoneId = zoneOf(xy[0], xy[1]), state = "valid",
                            measuredAt = now(), replay = true,
                        ),
                    )
                }
            }
        }
    }

    private fun zoneOf(x: Double, y: Double): String? = layout.zones.firstOrNull { z ->
        val xs = z.polygon.map { it[0] }; val ys = z.polygon.map { it[1] }
        x >= xs.min() && x <= xs.max() && y >= ys.min() && y <= ys.max()
    }?.id

    /**
     * 시연: 낙상 의심 경보 발생. kind 를 바꾸면 이탈 접근(exit_approach)·패턴 변화(pattern_change) 경보도 낸다.
     * 근거는 종류에 맞춘다. 위험 구역 접근은 서버 ApproachAlertWriter.summaryOf 와 같은 모양("… 출입문 2.1 m 접근")
     */
    fun triggerEvent(emrPatientId: String, kind: String = "fall_suspected"): SafetyEvent {
        val p = patients.first { it.emrPatientId == emrPatientId }
        val evidence = when (kind) {
            "exit_approach" -> "관계자 외 출입 금지 출입문 2.1 m 접근"
            else -> "가속도 급변 후 저움직임"
        }
        val e = SafetyEvent(
            id = "evt-" + UUID.randomUUID().toString().take(8), kind = kind, emrPatientId = p.emrPatientId,
            occurredAt = now(), zoneId = p.zoneId, roomLabel = p.roomLabel, bedLabel = p.bedLabel,
            evidence = evidence, receivedCount = 1, deliveryFailed = false,
            arrivedBy = null, arrivedAt = null, closedAt = null, draftId = null, tagId = p.tagId,
        )
        events += e
        emit("safety.event.created", e)
        return e
    }

    /** 시연: 환자 미확인 경보(태그만 앎). 서버는 이 경보의 후속 기록을 태그로만 맞춘다 */
    fun triggerTagEvent(tagId: String, kind: String = "fall_suspected"): SafetyEvent {
        val e = SafetyEvent(
            id = "evt-" + UUID.randomUUID().toString().take(8), kind = kind, emrPatientId = "",
            occurredAt = now(), zoneId = null, roomLabel = null, bedLabel = null,
            evidence = "가속도 급변 후 저움직임 (환자 미확인)", receivedCount = 1, deliveryFailed = false,
            arrivedBy = null, arrivedAt = null, closedAt = null, draftId = null, tagId = tagId,
        )
        events += e
        emit("safety.event.created", e)
        return e
    }

    // ---- NightingaleApi ----
    override suspend fun login(req: LoginRequest): LoginResponse {
        delay(300)
        return LoginResponse("fake-token", "Bearer", now(), AuthNurse("N-001", "홍길동", "NURSE", wardId, "DAY", "nurse1"))
    }

    override suspend fun snapshot(wardId: String): WardSnapshot {
        delay(200)
        return WardSnapshot(
            wardId = this.wardId, wardName = "SSAFY 2층 시험 병동", seq = seq, layout = layout,
            nurses = listOf(Nurse("N-001", "홍길동")), patients = patients,
            positions = positions.map { (id, xy) ->
                val isNurse = id == "nurse1"
                Position(id, if (isNurse) "nurse_phone" else "patient_tag", if (isNurse) null else patientOfTag(id)?.emrPatientId,
                    xy[0], xy[1], zoneOf(xy[0], xy[1]), "valid", now(), true)
            },
            openEvents = events.filter { it.closedAt == null },
            lastVisits = visits.takeLast(10),
            devices = emptyList(),
        )
    }

    override suspend fun pending(wardId: String): PendingList = PendingList(
        drafts.values.filter { it.status == "draft" }.map {
            // 환자를 못 맞춘 초안은 환자 지정 대기(binding_needed)
            val kind = if (it.emrPatientId.isBlank()) "binding_needed" else "draft_review"
            PendingItem(kind = kind, id = "pend-${it.id}", draftId = it.id, emrPatientId = it.emrPatientId.ifBlank { null }, createdAt = now())
        },
    )

    override suspend fun draft(draftId: String): Draft = drafts[draftId] ?: throw ApiException(404, "초안 없음")

    override suspend fun updateDraft(draftId: String, body: DraftUpdate): Draft {
        val d = draft(draftId)
        if (d.version != body.version) throw ApiException(409, "다른 곳에서 먼저 수정됨")
        if (d.status != "draft") throw ApiException(409, "확정된 초안은 수정 불가")
        val n = d.copy(version = d.version + 1, focus = body.focus, data = body.data, action = body.action, response = body.response)
        drafts[draftId] = n
        return n
    }

    /**
     * 초안 확정(실서버는 대시보드가 한다: DraftConfirmService·DraftConfirmWriter). 낙상 후속 기록이면 연결 경보를 FALL/CLOSED 로 닫는다.
     * 검사를 모두 마친 뒤 바꾼다(서버는 한 트랜잭션이라 경보 종료가 막히면 초안 확정도 되돌린다). 확정자는 초안에만 남는다
     */
    override suspend fun confirmDraft(draftId: String, body: DraftConfirm): Draft {
        val d = draft(draftId)
        if (d.status != "draft") throw ApiException(409, "확정된 초안은 수정 불가 (CHARTING_DRAFT_NOT_EDITABLE)")
        if (d.version != body.version) throw ApiException(409, "다른 곳에서 먼저 수정됨")
        if (d.emrPatientId.isBlank()) throw ApiException(409, "환자 미지정 초안 (CHARTING_PATIENT_NOT_ASSIGNED)")
        if (d.focus.isBlank()) throw ApiException(409, "Focus 필수 (CHARTING_FOCUS_REQUIRED)")
        val c = captures[d.source.id]
        val alertIndex = c?.alertId?.let { checkFollowupAlert(it, d.emrPatientId) }
        val t = now()
        val n = d.copy(version = d.version + 1, status = "confirmed", confirmedBy = body.confirmedBy, confirmedAt = t)
        drafts[draftId] = n
        if (c != null && alertIndex != null) closeForFollowup(alertIndex, c, n.id, t)
        emit("pending.changed", emptyMap<String, String>())
        return n
    }

    /** 후속 초안 확정 전 경보 검사(DraftConfirmService.validateAlert + closeForFollowup 판정). 닫을 수 있으면 경보 위치 */
    private fun checkFollowupAlert(alertId: String, draftPatientId: String): Int {
        val i = events.indexOfFirst { it.id == alertId }
        if (i < 0) throw ApiException(404, "경보 없음 (ALERT_NOT_FOUND)")
        val e = events[i]
        if (!isFallKind(e.kind)) throw ApiException(409, "낙상 경보가 아님 (CHARTING_ALERT_NOT_FALL_TYPE)")
        if (e.emrPatientId.isNotBlank() && e.emrPatientId != draftPatientId) throw ApiException(409, "경보 환자와 초안 환자가 다름 (CHARTING_ALERT_PATIENT_MISMATCH)")
        if (e.result == NOT_FALL) throw ApiException(409, "낙상 아님으로 닫힌 경보 (CHARTING_ALERT_NOT_FALL)")
        val closable = (e.status == "open" && e.result == null) || (e.status == "confirmed" && e.result == FALL)
        val alreadyClosed = e.status == "closed" && e.result == FALL
        if (!closable && !alreadyClosed) throw ApiException(409, "닫을 수 없는 경보 (CHARTING_ALERT_NOT_CONFIRMED)")
        return i
    }

    /**
     * 경보를 FALL/CLOSED 로 닫는다(AlertRepository.closeForFollowup). 확인자·확인 시각이 비어 있으면 구술 간호사·구술 시각,
     * 구술이 발생보다 앞서면 발생 시각. 현장에서 먼저 FALL 로 확인했으면 그 기록을 그대로 둔다. 이미 닫혔으면 그대로
     */
    private fun closeForFollowup(i: Int, c: FakeCapture, draftId: String, t: String) {
        val e = events[i]
        if (e.status == "closed") return
        if (alertConfirmers[e.id] == null) alertConfirmers[e.id] = c.staffId to laterOf(c.capturedAt, e.occurredAt)
        events[i] = e.copy(status = "closed", result = FALL, closedAt = t, draftId = draftId)
        emit("safety.event.updated", events[i])
    }

    override suspend fun startVisit(body: VisitStartRequest): Visit {
        val p = patientOfTag(body.tagId) ?: throw ApiException(404, "태그에 연결된 환자 없음: ${body.tagId}")
        val v = Visit("visit-" + UUID.randomUUID().toString().take(8), p.emrPatientId, "홍길동", body.startedAt, null, "uwb")
        visits += v
        emit("visit.changed", v)
        // 열린 경보의 첫 도착 기록
        events.forEachIndexed { i, e ->
            if (e.emrPatientId == p.emrPatientId && e.closedAt == null && e.arrivedAt == null) {
                events[i] = e.copy(arrivedAt = body.startedAt, arrivedBy = "홍길동")
                emit("safety.event.updated", events[i])
            }
        }
        return v
    }

    override suspend fun endVisit(visitId: String, body: VisitEndRequest): Visit {
        val i = visits.indexOfFirst { it.id == visitId }
        if (i < 0) throw ApiException(404, "방문 없음")
        val v = visits[i].copy(endedAt = body.endedAt)
        visits[i] = v
        emit("visit.changed", v)
        // 서버와 같다: 방문 종료는 방문만 닫는다. 초안은 구술 접수(submitCapture)로만 만들어진다
        return v
    }

    // 음성은 어디에도 보내지 않는다. READY 로 답해 앱이 파일 올리기를 건너뛴다. 같은 clientUploadId 는 같은 자산(AudioAssetService)
    override suspend fun createAudioUpload(body: AudioUploadCreateRequest): AudioUploadCreateResponse {
        audioByClientUploadId[body.clientUploadId]?.let { id ->
            if (audioAssets[id] == DELETED) throw ApiException(409, "CHARTING_AUDIO_DELETED", "삭제된 음성 (CHARTING_AUDIO_DELETED)")
            return AudioUploadCreateResponse(id, READY)
        }
        val id = UUID.randomUUID().toString()
        audioAssets[id] = READY
        audioByClientUploadId[body.clientUploadId] = id
        return AudioUploadCreateResponse(id, READY)
    }
    override suspend fun uploadAudio(url: String, headers: Map<String, String>, file: File) {}
    /** Fake 는 음성을 받지 않아 전사할 수 없다. 앱은 기기 STT 로 처리한다 */
    override suspend fun submitServerCapture(body: String): ServerCaptureJob =
        throw ApiException(501, "Fake API 는 서버 처리 접수를 지원하지 않습니다")
    override suspend fun serverCaptureJob(jobId: String): ServerCaptureJob =
        throw ApiException(501, "Fake API 는 서버 처리 접수를 지원하지 않습니다")
    override suspend fun transcribeAudio(audioAssetId: String): TranscriptionResponse =
        throw ApiException(501, "Fake API 는 서버 STT 를 지원하지 않습니다")
    override suspend fun completeAudioUpload(audioAssetId: String, body: AudioUploadCompleteRequest) =
        AudioAssetResponse(audioAssetId, "READY", body.durationMs)

    /**
     * POST /api/captures. 서버(CaptureService·CaptureWriteService)와 같은 순서로 판정한다
     * - 같은 clientCaptureId 재전송은 처음 접수 ID(내용이 달라도)
     * - FALL_FOLLOWUP 은 alertId 필수, ROUNDING 은 alertId 없음(400)
     * - 지운 음성·다른 접수에 쓴 음성은 409
     * - 경보: 없으면 404, 낙상 계열이 아니면 409, NOT_FALL 이면 409, 환자 미확인 경보는 후보 태그에 경보 태그가 있어야 한다(409)
     * - 경보당 후속 기록은 하나. 이미 붙었으면 이번 구술은 ROUNDING(alertId 없음)으로 저장한다
     */
    override suspend fun submitCapture(body: String): CaptureCreateResponse {
        val o = JsonParser.parseString(body).asJsonObject
        val clientCaptureId = o.str("clientCaptureId") ?: throw ApiException(400, "clientCaptureId 없음")
        captures.values.firstOrNull { it.clientCaptureId == clientCaptureId }?.let { return CaptureCreateResponse(it.id) }
        val template = o.str("templateType")
        val alertId = o.str("alertId")
        if (template != ROUNDING && template != FALL_FOLLOWUP) throw ApiException(400, "templateType 은 ROUNDING 또는 FALL_FOLLOWUP")
        if ((template == FALL_FOLLOWUP) != (alertId != null)) {
            throw ApiException(400, "FALL_FOLLOWUP은 alertId가 필요하고, ROUNDING은 alertId를 보내지 않습니다.")
        }
        val tags = o.get("candidateTagIds")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.takeUnless { j -> j.isJsonNull }?.asString }.orEmpty()
        val audioAssetId = o.get("audio")?.takeIf { it.isJsonObject }?.asJsonObject?.str("audioAssetId")
        if (audioAssetId != null) {
            // 가짜 서버는 앱을 다시 켜면 비어서 처음 보는 음성 ID 는 받아 준다(실서버는 404)
            if (audioAssets[audioAssetId] == DELETED) throw ApiException(409, "CHARTING_AUDIO_DELETED", "삭제된 음성 (CHARTING_AUDIO_DELETED)")
            if (captures.values.any { it.audioAssetId == audioAssetId }) throw ApiException(409, "CHARTING_AUDIO_ALREADY_USED", "이미 접수에 쓴 음성 (CHARTING_AUDIO_ALREADY_USED)")
        }
        val followup = alertId != null && attachFollowup(alertId, tags)
        val c = FakeCapture(
            id = UUID.randomUUID().toString(), staffId = STAFF_ID, clientCaptureId = clientCaptureId, audioAssetId = audioAssetId,
            templateType = if (followup) FALL_FOLLOWUP else ROUNDING, alertId = if (followup) alertId else null,
            capturedAt = o.str("capturedAt") ?: now(), candidateTagIds = tags, dictation = dictationOf(o),
        )
        captures[c.id] = c
        if (draftDelayMs <= 0) generateDraft(c.id) else scope.launch { delay(draftDelayMs); generateDraft(c.id) }
        return CaptureCreateResponse(c.id)
    }

    /** 낙상 후속 기록 대상 경보 검사(CaptureWriteService.attachFollowup). 이 접수를 후속 기록으로 붙일지 */
    private fun attachFollowup(alertId: String, candidateTagIds: List<String>): Boolean {
        val e = events.firstOrNull { it.id == alertId } ?: throw ApiException(404, "경보 없음 (ALERT_NOT_FOUND)")
        if (!isFallKind(e.kind)) throw ApiException(409, "CHARTING_ALERT_NOT_FALL_TYPE", "낙상 경보가 아님 (CHARTING_ALERT_NOT_FALL_TYPE)")
        if (e.result == NOT_FALL) throw ApiException(409, "CHARTING_ALERT_NOT_FALL", "낙상 아님으로 확인된 경보 (CHARTING_ALERT_NOT_FALL)")
        if (e.emrPatientId.isBlank() && (e.tagId == null || e.tagId !in candidateTagIds)) {
            throw ApiException(409, "CHARTING_ALERT_TAG_MISMATCH", "경보 태그가 후보 태그에 없음 (CHARTING_ALERT_TAG_MISMATCH)")
        }
        return captures.values.none { it.alertId == alertId && it.templateType == FALL_FOLLOWUP }
    }

    /**
     * 접수 → 초안(실서버는 AI 정리 후 DraftGenerationWriter). 환자는 후보 태그로 맞춘다(TAG_PROXIMITY), 못 맞추면 환자 지정 대기.
     * 그 사이 경보가 낙상 아님으로 닫혔으면 초안 대신 접수를 지운다
     */
    private fun generateDraft(captureId: String) {
        val c = captures[captureId] ?: return   // 낙상 아님 정리로 이미 지워짐
        if (drafts.values.any { it.source.id == captureId }) return
        if (c.alertId != null && events.firstOrNull { it.id == c.alertId }?.result == NOT_FALL) { removeCapture(c); return }
        val patient = c.candidateTagIds.firstNotNullOfOrNull { patientOfTag(it) }
        val followup = c.templateType == FALL_FOLLOWUP
        val d = Draft(
            id = "draft-" + UUID.randomUUID().toString().take(8), version = 1, status = "draft",
            source = DraftSource("capture", c.id), emrPatientId = patient?.emrPatientId ?: "",
            focus = if (followup) "낙상" else "라운딩",
            data = if (followup) "환자 침상 옆 바닥에 앉아 있음. 통증 호소 없음. 의식 명료." else "활력징후 측정. 특이 호소 없음.",
            action = if (followup) "침상으로 부축, 활력징후 측정, 낙상 예방 교육" else "환경 정리, 낙상 예방 교육",
            response = "안정, 추가 이상 없음",
            dictation = c.dictation, generatedBy = "fallback",
            confirmedBy = null, confirmedAt = null, copiedAt = null,
            generationState = if (patient != null) "READY" else "WAITING_PATIENT", capturedAt = c.capturedAt,
            templateType = c.templateType, alertId = c.alertId,
        )
        drafts[d.id] = d
        emit(if (patient != null) "charting.draft.ready" else "charting.binding.needed", mapOf("draftId" to d.id, "emrPatientId" to d.emrPatientId))
        emit("pending.changed", emptyMap<String, String>())
    }

    /** 접수와 음성을 지운다(음성은 DELETED 로 남아 다시 접수할 수 없다) */
    private fun removeCapture(c: FakeCapture) {
        captures.remove(c.id)
        c.audioAssetId?.let { audioAssets[it] = DELETED }
    }

    /**
     * 낙상 아님으로 닫힌 경보의 후속 기록 정리(FollowupDismissListener → DraftDiscardService.discardFollowupsOf).
     * 미확정 초안과 그 접수, 아직 초안이 없는 접수를 지운다. 확정된 초안은 남긴다
     */
    private fun discardFollowupsOf(alertId: String): Int {
        var removed = 0
        for (c in captures.values.filter { it.alertId == alertId && it.templateType == FALL_FOLLOWUP }) {
            val d = drafts.values.firstOrNull { it.source.id == c.id }
            if (d != null && d.status != "draft") continue
            d?.let { drafts.remove(it.id) }
            removeCapture(c)
            removed++
        }
        if (removed > 0) emit("pending.changed", emptyMap<String, String>())
        return removed
    }

    override suspend fun alerts(): List<SafetyEvent> = events.toList()

    /** GET /api/captures/{id}/draft. 지워졌거나 없는 접수면 404, 초안 전이면 null */
    override suspend fun captureDraft(captureId: String): String? {
        if (captureId !in captures) throw ApiException(404, "접수 없음 (CHARTING_CAPTURE_NOT_FOUND)")
        return drafts.values.firstOrNull { it.source.id == captureId }?.id
    }

    /**
     * 경보 현장 확인(AlertServiceImpl.confirm). 먼저 경보 종류가 받는 결과인지 본다(AlertType.accepts):
     * 낙상 계열은 FALL·NOT_FALL, 그 밖(위험 구역 접근·예전 패턴 변화)은 CHECKED 만. 아니면 409.
     * OPEN 만 바꾼다: FALL → CONFIRMED, NOT_FALL·CHECKED → CLOSED 와 함께 그 경보의 미확정 후속 기록 정리.
     * OPEN 이 아니면 같은 결과일 때(CONFIRMED·CLOSED 무관) 현재 기록 그대로, 다른 결과·결과 없이 닫힌 경보면 409
     */
    override suspend fun confirmAlert(alertId: String, result: String): AlertConfirmResponse {
        if (result != FALL && result != NOT_FALL && result != CHECKED) throw ApiException(400, "result 는 FALL·NOT_FALL·CHECKED 중 하나")
        val i = events.indexOfFirst { it.id == alertId }
        if (i < 0) throw ApiException(404, "경보 없음")
        val e = events[i]
        val accepted = if (isFallKind(e.kind)) result == FALL || result == NOT_FALL else result == CHECKED
        if (!accepted) throw ApiException(409, "이 경보 종류에는 쓸 수 없는 확인 결과 (ALERT_RESULT_NOT_ALLOWED)")
        if (e.status == "open") {
            val t = now()
            val closes = result != FALL
            alertConfirmers[alertId] = STAFF_ID to t
            events[i] = e.copy(status = if (closes) "closed" else "confirmed", result = result, closedAt = if (closes) t else null)
            if (closes) discardFollowupsOf(alertId)
            emit("safety.event.updated", events[i])
            return confirmationOf(events[i])
        }
        if (e.result == result) return confirmationOf(e)
        throw ApiException(409, "이미 처리된 경보 (ALERT_NOT_OPEN)")
    }

    private fun confirmationOf(e: SafetyEvent): AlertConfirmResponse {
        val by = alertConfirmers[e.id]
        return AlertConfirmResponse(e.id, e.status.uppercase(), e.result, by?.second, by?.first, closedAt = e.closedAt)
    }

    override suspend fun todayVisits(emrPatientId: String): List<Visit> = visits.filter { it.emrPatientId == emrPatientId }
    override suspend fun todayDrafts(emrPatientId: String): List<Draft> = drafts.values.filter { it.emrPatientId == emrPatientId }

    override fun messages(wardId: String): Flow<Envelope> = flow.asSharedFlow()

    private fun isFallKind(kind: String) = kind == "fall" || kind == "fall_suspected"

    private fun JsonObject.str(key: String): String? = get(key)?.takeUnless { it.isJsonNull }?.asString

    /** 발화를 "화자: 문장" 줄로 이어 붙인다(RemoteApi 의 DraftReviewDto.toDraft 와 같은 모양) */
    private fun dictationOf(o: JsonObject): String =
        o.get("utterances")?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty()
            .mapNotNull { it.takeIf { j -> j.isJsonObject }?.asJsonObject }
            .joinToString("\n") { u ->
                val who = when (u.str("speaker")) { "NURSE" -> "간호사"; "PATIENT" -> "환자"; "OTHER" -> "기타"; else -> "미상" }
                "$who: ${u.str("text").orEmpty()}"
            }

    /** 둘 중 늦은 시각. 읽을 수 없으면 앞의 값 */
    private fun laterOf(a: String, b: String): String {
        val x = runCatching { Instant.parse(a) }.getOrNull() ?: return a
        val y = runCatching { Instant.parse(b) }.getOrNull() ?: return a
        return if (x.isBefore(y)) b else a
    }

    private data class FakeCapture(
        val id: String,
        val staffId: String,
        val clientCaptureId: String,
        val audioAssetId: String?,
        val templateType: String,        // ROUNDING / FALL_FOLLOWUP
        val alertId: String?,            // FALL_FOLLOWUP 일 때만
        val capturedAt: String,
        val candidateTagIds: List<String>,
        val dictation: String,
    )

    private companion object {
        const val ROUNDING = "ROUNDING"
        const val FALL_FOLLOWUP = "FALL_FOLLOWUP"
        const val FALL = "FALL"
        const val NOT_FALL = "NOT_FALL"
        const val CHECKED = "CHECKED"
        const val READY = "READY"
        const val DELETED = "DELETED"
        /** 가짜 로그인 간호사(login 응답 staffId). 구술·현장 확인 간호사로 쓴다 */
        const val STAFF_ID = "N-001"
    }
}
