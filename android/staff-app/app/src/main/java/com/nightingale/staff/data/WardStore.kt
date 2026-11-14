package com.nightingale.staff.data

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 화면이 보는 병동 상태 한 묶음. 스냅샷 + WebSocket 메시지를 합쳐 만든다 */
data class WardState(
    val connection: String = "연결 안 됨",
    val error: String? = null,
    val wardName: String = "",
    val lastSeq: Long = 0,
    val layout: WardLayout? = null,
    val patients: List<Patient> = emptyList(),
    val positions: Map<String, Position> = emptyMap(),      // targetId → 최신 위치
    val openEvents: List<SafetyEvent> = emptyList(),
    val history: List<SafetyEvent> = emptyList(),            // 닫힌 경보(경보 내역). 앱이 켜진 뒤 받은 것만, 최근 50건
    val visits: List<Visit> = emptyList(),                   // 오늘 본 방문(스냅샷 + visit.changed + 앱이 직접 연 방문)
    val drafts: Map<String, Draft> = emptyMap(),             // draftId → 초안
    val pending: List<PendingItem> = emptyList(),
    /**
     * 열린 경보 목록을 이번 연결에서 서버 목록(GET /api/alerts)으로 받아 믿을 수 있는지. 연결을 다시 시작하면 false,
     * 목록을 정상으로 받으면 true, 목록 조회가 실패하면 false(화면 목록은 그대로 둠). false 면 구술을 경보에 붙이지 않고 미룬다
     */
    val alertsFresh: Boolean = false,
) {
    fun patient(emrPatientId: String?): Patient? = patients.firstOrNull { it.emrPatientId == emrPatientId }
    fun zoneLabel(zoneId: String?): String? = layout?.zones?.firstOrNull { it.id == zoneId }?.label

    /**
     * UWB 주소("33:33")를 서버 장치 코드("patient-tag-01")로. 서버 장치 목록에 그 주소가 등록돼 있으면 그 장치,
     * 없으면 fallback(설정의 태그 장치 코드). 가짜 서버는 주소를 그대로 태그 ID로 쓴다
     */
    fun tagCodeFor(uwbAddress: String, fallback: String = uwbAddress): String {
        val want = normalizeAddr(uwbAddress)
        return patients.firstOrNull { p -> p.tagUwbAddress != null && normalizeAddr(p.tagUwbAddress) == want }?.tagId ?: fallback
    }
    fun patientByTagAddress(uwbAddress: String, tagCode: String = uwbAddress): Patient? {
        val want = normalizeAddr(uwbAddress)
        return patients.firstOrNull { p -> (p.tagUwbAddress != null && normalizeAddr(p.tagUwbAddress) == want) || p.tagId == uwbAddress || p.tagId == tagCode }
    }

    private fun normalizeAddr(a: String) = a.replace(":", "").replace("-", "").trim().uppercase()
}

/**
 * 병동 상태 저장소. 웹 대시보드 realtime/reducer.ts와 같은 역할.
 *   1) 스냅샷을 받고 2) WebSocket 메시지를 순서대로 적용한다.
 *   seq가 건너뛰면(놓친 메시지) 스냅샷을 다시 받는다. 끊기면 3초 뒤 재연결, 4401이면 재로그인 필요.
 */
class WardStore(private val scope: CoroutineScope, private val apiProvider: () -> NightingaleApi) {
    private val _state = MutableStateFlow(WardState())
    val state: StateFlow<WardState> = _state.asStateFlow()

    /** 새 경보가 올 때마다 흘려보낸다. 소리·진동·배너용 */
    private val _newEvents = MutableSharedFlow<SafetyEvent>(extraBufferCapacity = 16)
    val newEvents: SharedFlow<SafetyEvent> = _newEvents.asSharedFlow()

    /** 경보 상태가 바뀔 때마다 흘려보낸다. 다른 폰·웹의 NOT_FALL을 녹음 큐에도 반영하는 용도다. */
    private val eventUpdateChannel = Channel<SafetyEvent>(Channel.UNLIMITED)
    val eventUpdates: Flow<SafetyEvent> = eventUpdateChannel.receiveAsFlow()

    private var job: Job? = null
    private var wardId: String = ""
    val api: NightingaleApi get() = apiProvider()

    fun connect(wardId: String) {
        this.wardId = wardId
        job?.cancel()
        job = scope.launch {
            while (true) {
                try {
                    // 끊긴 사이 경보가 닫혔을 수 있어, 이번 연결에서 목록을 다시 받기 전까지 들고 있던 경보로 구술을 붙이지 않는다
                    _state.update { it.copy(connection = "스냅샷 받는 중", error = null, alertsFresh = false) }
                    loadSnapshot()
                    loadPending()
                    loadTodayDrafts()
                    _state.update { it.copy(connection = "실시간 연결됨", error = null) }
                    // 경보 목록 조회만 실패했으면 연결은 유지하고 목록만 다시 받아 본다(받을 때까지 미룬 구술은 그대로 대기)
                    val alertRetry = launch {
                        while (true) {
                            delay(ALERT_RETRY_MS)
                            if (!_state.value.alertsFresh) loadAlerts()
                        }
                    }
                    try {
                        api.messages(wardId).collect { apply(it) }
                    } finally {
                        alertRetry.cancel()
                    }
                    _state.update { it.copy(connection = "연결 끊김") }
                } catch (e: SocketClosedException) {
                    if (e.code == 4401) {
                        _state.update { it.copy(connection = "토큰 만료 — 다시 로그인", error = e.message) }
                        return@launch
                    }
                    _state.update { it.copy(connection = "연결 끊김 (${e.code})", error = e.message) }
                } catch (e: ApiException) {
                    Log.w(TAG, "connect", e)
                    if (e.code == 401 || e.code == 403) {
                        // 토큰이 없거나 틀림. 계속 두드리지 않고 로그인을 기다린다
                        _state.update { it.copy(connection = "로그인 필요", error = e.message) }
                        return@launch
                    }
                    _state.update { it.copy(connection = "오류", error = e.message) }
                } catch (e: CancellationException) {
                    // 다시 연결하려고(설정 저장·재로그인) 이 코루틴을 취소한 것. 오류가 아니므로 화면에 남기지 않는다
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "connect", e)
                    _state.update { it.copy(connection = "오류", error = e.message) }
                }
                delay(3000)   // 재연결 대기
            }
        }
    }

    fun disconnect(reason: String = "연결 안 됨") {
        job?.cancel(); job = null
        _state.update { it.copy(connection = reason, error = null, alertsFresh = false) }
    }

    private suspend fun loadSnapshot() {
        val s = api.snapshot(wardId)
        _state.update {
            it.copy(
                wardName = s.wardName, lastSeq = s.seq, layout = s.layout, patients = s.patients,
                positions = if (s.positions.isEmpty()) it.positions else s.positions.associateBy { p -> p.targetId },
                openEvents = if (s.openEvents.isEmpty()) it.openEvents else s.openEvents,
                visits = mergeVisits(it.visits, s.lastVisits),
            )
        }
        loadAlerts()
    }

    /**
     * 서버 경보 목록(S15P31C101-605)으로 열린 경보와 경보 내역을 채운다. 규칙은 [AlertListSync.reconcile].
     * 정상 응답이면 빈 목록이어도 그대로 반영해(열린 경보 없음) 믿을 수 있는 목록으로 표시하고, 조회 실패일 때만 들고 있던 목록을 둔다
     */
    suspend fun loadAlerts() {
        val all = try { api.alerts() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "alerts", e); null }
        val previous = (_state.value.openEvents + _state.value.history).associateBy { it.id }
        _state.update { s ->
            val r = AlertListSync.reconcile(AlertLists(s.openEvents, s.history), all)
            s.copy(openEvents = r.lists.open, history = r.lists.history, alertsFresh = r.fresh)
        }
        // WebSocket을 놓친 채 재연결해도 새로 확인된 NOT_FALL을 취소 신호로 보낸다.
        all.orEmpty()
            .filter { it.result == "NOT_FALL" && previous[it.id]?.result != "NOT_FALL" }
            .forEach { eventUpdateChannel.trySend(it) }
    }

    suspend fun loadPending() {
        try {
            val p = api.pending(wardId)
            _state.update { it.copy(pending = p.items) }
            // 검토 대기 초안은 미리 받아 둔다
            // 초안이 딸린 항목(검토 대기·환자 지정 필요·복사 전)은 미리 받아 둔다
            for (item in p.items) if (item.draftId != null && item.draftId !in _state.value.drafts) {
                try { putDraft(api.draft(item.draftId)) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "pending", e) }
    }

    /** 환자별 오늘 초안을 서버에서 받아 둔다(실서버는 초안 생성 알림이 없어 접수 뒤·화면 열 때 부른다) */
    suspend fun loadDrafts(emrPatientId: String): Int {
        val ds = api.todayDrafts(emrPatientId)
        ds.forEach { putDraft(it) }
        return ds.size
    }

    /** 병동 환자 전원의 오늘 기록 목록(구술 시각 포함). 앱을 다시 켜도 대화 기록 탭에 같은 카드가 나오게 연결할 때 받는다 */
    suspend fun loadTodayDrafts() {
        for (p in _state.value.patients) {
            try { loadDrafts(p.emrPatientId) } catch (e: Exception) { Log.w(TAG, "drafts ${p.emrPatientId}", e) }
        }
    }

    private suspend fun apply(env: Envelope) {
        val st = _state.value
        if (st.lastSeq > 0 && env.seq > st.lastSeq + 1) {
            Log.w(TAG, "seq 건너뜀 ${st.lastSeq} → ${env.seq}, 스냅샷 재조회")
            loadSnapshot()
        }
        _state.update { it.copy(lastSeq = env.seq) }
        val p = env.payload ?: return
        when (env.type) {
            "position.updated" -> {
                val pos = gson.fromJson(p, Position::class.java)
                _state.update { it.copy(positions = it.positions + (pos.targetId to pos)) }
            }
            "safety.event.created" -> {
                val e = gson.fromJson(p, SafetyEventDto::class.java).toEvent()
                _state.update { it.copy(openEvents = upsert(it.openEvents, e) { x -> x.id }) }
                _newEvents.tryEmit(e)
            }
            "safety.event.updated" -> putEvent(gson.fromJson(p, SafetyEventDto::class.java).toEvent())
            "visit.changed" -> {
                val v = gson.fromJson(p, Visit::class.java)
                putVisit(v)
            }
            // 서버가 초안을 만들었거나(환자 매칭됨) 환자 지정이 필요할 때(S15P31C101-593). payload는 ID만
            "charting.draft.ready", "charting.binding.needed" -> {
                val id = p.asJsonObject.get("draftId")?.asString ?: return
                try { putDraft(api.draft(id)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "draft $id", e) }
                loadPending()
            }
            "pending.changed" -> loadPending()
            "patient.changed" -> loadSnapshot()
            else -> {}   // device.status, monitoring.changed, pattern.detected, uwb.range 등은 아직 화면이 없다
        }
    }

    /** 초안 저장. 목록 응답에만 구술 시각이, 상세 응답에만 발화 원문이 있어 먼저 받은 값을 지우지 않고 합친다 */
    fun putDraft(d: Draft) = _state.update { s ->
        val old = s.drafts[d.id]
        val merged = if (old == null) d else d.copy(capturedAt = d.capturedAt ?: old.capturedAt, dictation = d.dictation.ifBlank { old.dictation })
        s.copy(drafts = s.drafts + (d.id to merged))
    }
    fun putVisit(v: Visit) = _state.update { it.copy(visits = upsert(it.visits, v) { x -> x.id }) }
    /** 경보 갱신. 현장 확인(낙상 맞음/아님)이 끝났거나 닫히면 열린 목록에서 빼고 경보 내역으로 옮긴다(하단 배지도 같이 줄어든다) */
    fun putEvent(incoming: SafetyEvent) {
        _state.update { s ->
            // 실시간 메시지에는 확인 시각이 없다. 이미 받은 확인 시각(현장 확인 응답·경보 목록)은 남긴다
            val e = incoming.confirmedAt?.let { incoming }
                ?: incoming.copy(confirmedAt = (s.openEvents + s.history).firstOrNull { it.id == incoming.id }?.confirmedAt)
            val closed = e.closedAt != null || e.status == "closed" || e.status == "confirmed" || e.result != null
            if (closed) s.copy(
                openEvents = s.openEvents.filter { it.id != e.id },
                history = upsert(s.history, e) { x -> x.id }.sortedByDescending { it.occurredAt }.take(50),
            ) else s.copy(openEvents = upsert(s.openEvents, e) { x -> x.id })
        }
        eventUpdateChannel.trySend(incoming)
    }

    private fun <T> upsert(list: List<T>, item: T, key: (T) -> String): List<T> {
        val k = key(item)
        return if (list.any { key(it) == k }) list.map { if (key(it) == k) item else it } else list + item
    }
    private fun mergeVisits(old: List<Visit>, new: List<Visit>): List<Visit> {
        val m = old.associateBy { it.id }.toMutableMap()
        new.forEach { m[it.id] = it }
        return m.values.sortedBy { it.startedAt }
    }

    private companion object {
        const val TAG = "WardStore"
        const val ALERT_RETRY_MS = 10_000L
    }
}
