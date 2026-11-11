package com.nightingale.staff.data

import com.google.gson.JsonElement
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
 */
class FakeApi(private val scope: CoroutineScope) : NightingaleApi {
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
    // 좌표계: 221호 왼쪽 아래 꼭짓점이 원점(0, 0), x 오른쪽, y 위로, 단위 m. 지도 map_ward.json의 originUnit·yUp과 같다
    private val layout = WardLayout(
        configVersion = "ssafy-2f-01", unit = "m", bounds = listOf(-7.6, -16.0, 20.0, 10.6),
        zones = listOf(
            Zone("room-221", "room", "221호", listOf(listOf(0.0, 0.0), listOf(20.0, 0.0), listOf(20.0, 10.6), listOf(0.0, 10.6))),
            Zone("room-222", "room", "222호", listOf(listOf(3.2, -8.8), listOf(10.4, -8.8), listOf(10.4, -3.2), listOf(3.2, -3.2))),
            Zone("room-223", "room", "223호", listOf(listOf(3.2, -16.0), listOf(10.4, -16.0), listOf(10.4, -8.8), listOf(3.2, -8.8))),
            Zone("corridor", "corridor", "복도", listOf(listOf(-7.6, -3.2), listOf(20.0, -3.2), listOf(20.0, 0.0), listOf(-7.6, 0.0))),
        ),
        anchors = listOf(Anchor("anchor-A", 0.4, 10.2), Anchor("anchor-B", 19.6, 10.2), Anchor("anchor-C", 10.0, 0.4)),
        beds = listOf(
            Bed("bed-221-1", "room-221", "1번 침상", 4.4, 6.6, 1.0),
            Bed("bed-221-2", "room-221", "2번 침상", 14.4, 6.6, 1.0),
            Bed("bed-222-1", "room-222", "1번 침상", 6.4, -5.9, 1.0),
            Bed("bed-223-1", "room-223", "1번 침상", 6.4, -12.4, 1.0),
        ),
    )
    private val positions = mutableMapOf(
        "33:33" to doubleArrayOf(4.4, 6.1),
        "33:34" to doubleArrayOf(14.4, 5.6),
        "33:35" to doubleArrayOf(6.4, -6.4),
        "nurse1" to doubleArrayOf(-4.6, -1.4),
    )
    private val events = mutableListOf<SafetyEvent>()
    private val alertConfirmations = mutableMapOf<String, AlertConfirmResponse>()
    private val visits = mutableListOf<Visit>()
    private val drafts = mutableMapOf<String, Draft>()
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
                    xy[0] = (xy[0] + Random.nextDouble(-0.3, 0.3)).coerceIn(-7.1, 19.5)
                    xy[1] = (xy[1] + Random.nextDouble(-0.3, 0.3)).coerceIn(-15.5, 10.1)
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

    /** 시연: 낙상 의심 경보 발생 */
    fun triggerEvent(emrPatientId: String, kind: String = "fall_suspected") {
        val p = patients.first { it.emrPatientId == emrPatientId }
        val e = SafetyEvent(
            id = "evt-" + UUID.randomUUID().toString().take(8), kind = kind, emrPatientId = p.emrPatientId,
            occurredAt = now(), zoneId = p.zoneId, roomLabel = p.roomLabel, bedLabel = p.bedLabel,
            evidence = "가속도 급변 후 저움직임 (score 0.91)", receivedCount = 1, deliveryFailed = false,
            arrivedBy = null, arrivedAt = null, closedAt = null, draftId = null, tagId = p.tagId,
        )
        events += e
        emit("safety.event.created", e)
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
            PendingItem(kind = "draft_review", id = "pend-${it.id}", draftId = it.id, emrPatientId = it.emrPatientId, createdAt = now())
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

    override suspend fun confirmDraft(draftId: String, body: DraftConfirm): Draft {
        val d = draft(draftId)
        if (d.version != body.version) throw ApiException(409, "다른 곳에서 먼저 수정됨")
        val n = d.copy(version = d.version + 1, status = "confirmed", confirmedBy = body.confirmedBy, confirmedAt = now(),
            fallCheckResult = body.fallCheckResult ?: d.fallCheckResult)
        drafts[draftId] = n
        // 경보 기록이면 경보를 닫는다(차팅 계획서: 확정하면 경보 종료)
        if (d.source.kind == "event") {
            val i = events.indexOfFirst { it.id == d.source.id }
            if (i >= 0) { events[i] = events[i].copy(status = "closed", closedAt = now(), draftId = d.id); emit("safety.event.updated", events[i]) }
        }
        emit("pending.changed", emptyMap<String, String>())
        return n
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
        // 방문이 끝나면 3초 뒤 초안이 만들어진 것처럼 알린다(실제는 구술 → LLM)
        scope.launch {
            delay(3000)
            val openEvent = events.firstOrNull { it.emrPatientId == v.emrPatientId && it.closedAt == null }
            val d = Draft(
                id = "draft-" + UUID.randomUUID().toString().take(8), version = 1, status = "draft",
                source = if (openEvent != null) DraftSource("event", openEvent.id) else DraftSource("visit", v.id),
                emrPatientId = v.emrPatientId,
                focus = if (openEvent != null) "낙상 의심" else "라운딩",
                data = "환자 침상 옆 바닥에 앉아 있음. 통증 호소 없음. 의식 명료.",
                action = "침상으로 부축, 활력징후 측정, 낙상 예방 교육",
                response = "안정, 추가 이상 없음",
                dictation = "(구술 원문) 환자분 바닥에 앉아 계셔서 부축해서 올려드렸고 아픈 데 없다고 하셨어요",
                generatedBy = "fallback", fallCheckResult = if (openEvent != null) "sat_down" else null,
                confirmedBy = null, confirmedAt = null, copiedAt = null,
            )
            drafts[d.id] = d
            emit("charting.draft.ready", mapOf("draftId" to d.id, "emrPatientId" to d.emrPatientId))
            emit("pending.changed", emptyMap<String, String>())
        }
        return v
    }

    // 음성은 어디에도 보내지 않는다. READY 로 답해 앱이 파일 올리기를 건너뛴다
    override suspend fun createAudioUpload(body: AudioUploadCreateRequest) =
        AudioUploadCreateResponse(UUID.randomUUID().toString(), "READY")
    override suspend fun uploadAudio(url: String, headers: Map<String, String>, file: File) {}
    override suspend fun completeAudioUpload(audioAssetId: String, body: AudioUploadCompleteRequest) =
        AudioAssetResponse(audioAssetId, "READY", body.durationMs)
    override suspend fun submitCapture(body: String) = CaptureCreateResponse(UUID.randomUUID().toString())
    override suspend fun alerts(): List<SafetyEvent> = events.toList()
    override suspend fun captureDraft(captureId: String): String? = null   // 가짜 서버는 방문 종료 3초 뒤 charting.draft.ready로 알린다
    override suspend fun confirmAlert(alertId: String, result: String): AlertConfirmResponse {
        val i = events.indexOfFirst { it.id == alertId }
        if (i < 0) throw ApiException(404, "경보 없음")
        // 서버와 같다: 같은 결과면 상태(confirmed·closed)와 상관없이 처음 기록 + 현재 상태, 다른 결과면 409
        alertConfirmations[alertId]?.let { first ->
            if (first.result != result) throw ApiException(409, "이미 다른 결과로 확인된 경보")
            return first.copy(status = events[i].status.uppercase(), closedAt = events[i].closedAt)
        }
        if (events[i].closedAt != null || events[i].result != null) throw ApiException(409, "이미 처리된 경보")
        val t = now()
        val closed = result == "NOT_FALL"
        val status = if (closed) "closed" else "confirmed"
        events[i] = events[i].copy(status = status, result = result, closedAt = if (closed) t else null)
        emit("safety.event.updated", events[i])
        return AlertConfirmResponse(alertId, status.uppercase(), result, t, "N-001", closedAt = if (closed) t else null)
            .also { alertConfirmations[alertId] = it }
    }

    override suspend fun todayVisits(emrPatientId: String): List<Visit> = visits.filter { it.emrPatientId == emrPatientId }
    override suspend fun todayDrafts(emrPatientId: String): List<Draft> = drafts.values.filter { it.emrPatientId == emrPatientId }

    override fun messages(wardId: String): Flow<Envelope> = flow.asSharedFlow()
}
