package com.nightingale.staff.data

import com.google.gson.JsonElement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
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
    private val patients = listOf(
        Patient("P-0001", "김영희", "room-221", "221호", "1번 침상", true, "patient-tag-01"),
        Patient("P-0002", "박철수", "room-221", "221호", "2번 침상", false, "patient-tag-02"),
        Patient("P-0003", "이말순", "room-222", "222호", "1번 침상", true, "patient-tag-03"),
        Patient("P-0004", "최용갑", "room-223", "223호", "1번 침상", false, null),
    )
    private val layout = WardLayout(
        configVersion = "ssafy-2f-01", unit = "m", bounds = listOf(0.0, 0.0, 27.6, 26.6),
        zones = listOf(
            Zone("room-221", "room", "221호", listOf(listOf(7.6, 0.0), listOf(27.6, 0.0), listOf(27.6, 10.6), listOf(7.6, 10.6))),
            Zone("room-222", "room", "222호", listOf(listOf(10.8, 13.8), listOf(18.0, 13.8), listOf(18.0, 19.4), listOf(10.8, 19.4))),
            Zone("room-223", "room", "223호", listOf(listOf(10.8, 19.4), listOf(18.0, 19.4), listOf(18.0, 26.6), listOf(10.8, 26.6))),
            Zone("corridor", "corridor", "복도", listOf(listOf(0.0, 10.6), listOf(27.6, 10.6), listOf(27.6, 13.8), listOf(0.0, 13.8))),
        ),
        anchors = listOf(Anchor("anchor-A", 0.4, 11.6), Anchor("anchor-B", 27.2, 11.6), Anchor("anchor-C", 14.0, 26.0)),
        beds = listOf(
            Bed("bed-221-1", "room-221", "1번 침상", 12.0, 4.0, 1.0),
            Bed("bed-221-2", "room-221", "2번 침상", 22.0, 4.0, 1.0),
            Bed("bed-222-1", "room-222", "1번 침상", 14.0, 16.5, 1.0),
            Bed("bed-223-1", "room-223", "1번 침상", 14.0, 23.0, 1.0),
        ),
    )
    private val positions = mutableMapOf(
        "patient-tag-01" to doubleArrayOf(12.0, 4.5),
        "patient-tag-02" to doubleArrayOf(22.0, 5.0),
        "patient-tag-03" to doubleArrayOf(14.0, 17.0),
        "nurse1" to doubleArrayOf(3.0, 12.0),
    )
    private val events = mutableListOf<SafetyEvent>()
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
                    xy[0] = (xy[0] + Random.nextDouble(-0.3, 0.3)).coerceIn(0.5, 27.0)
                    xy[1] = (xy[1] + Random.nextDouble(-0.3, 0.3)).coerceIn(0.5, 26.0)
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
            arrivedBy = null, arrivedAt = null, closedAt = null, draftId = null,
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
            if (i >= 0) { events[i] = events[i].copy(closedAt = now(), draftId = d.id); emit("safety.event.updated", events[i]) }
        }
        emit("pending.changed", emptyMap<String, String>())
        return n
    }

    override suspend fun startVisit(body: VisitStartRequest): Visit {
        val p = patientOfTag(body.tagId) ?: throw ApiException(404, "태그에 연결된 환자 없음: ${body.tagId}")
        val v = Visit("visit-" + UUID.randomUUID().toString().take(8), p.emrPatientId, "홍길동", body.startedAt, null, body.method)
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

    override suspend fun todayVisits(emrPatientId: String): List<Visit> = visits.filter { it.emrPatientId == emrPatientId }
    override suspend fun todayDrafts(emrPatientId: String): List<Draft> = drafts.values.filter { it.emrPatientId == emrPatientId }

    override fun messages(wardId: String): Flow<Envelope> = flow.asSharedFlow()
}
