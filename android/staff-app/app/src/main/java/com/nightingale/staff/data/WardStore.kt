package com.nightingale.staff.data

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val visits: List<Visit> = emptyList(),                   // 오늘 본 방문(스냅샷 + visit.changed)
    val drafts: Map<String, Draft> = emptyMap(),             // draftId → 초안 (charting.draft.ready로 받은 것)
    val pending: List<PendingItem> = emptyList(),
) {
    fun patient(emrPatientId: String?): Patient? = patients.firstOrNull { it.emrPatientId == emrPatientId }
    fun zoneLabel(zoneId: String?): String? = layout?.zones?.firstOrNull { it.id == zoneId }?.label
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

    private var job: Job? = null
    private var wardId: String = ""
    val api: NightingaleApi get() = apiProvider()

    fun connect(wardId: String) {
        this.wardId = wardId
        job?.cancel()
        job = scope.launch {
            while (true) {
                try {
                    _state.update { it.copy(connection = "스냅샷 받는 중", error = null) }
                    loadSnapshot()
                    loadPending()
                    _state.update { it.copy(connection = "실시간 연결됨") }
                    api.messages(wardId).collect { apply(it) }
                    _state.update { it.copy(connection = "연결 끊김") }
                } catch (e: SocketClosedException) {
                    if (e.code == 4401) {
                        _state.update { it.copy(connection = "토큰 만료 — 다시 로그인", error = e.message) }
                        return@launch
                    }
                    _state.update { it.copy(connection = "연결 끊김 (${e.code})", error = e.message) }
                } catch (e: Exception) {
                    Log.w(TAG, "connect", e)
                    _state.update { it.copy(connection = "오류", error = e.message) }
                }
                delay(3000)   // 재연결 대기
            }
        }
    }

    fun disconnect() {
        job?.cancel(); job = null
        _state.update { it.copy(connection = "연결 안 됨") }
    }

    private suspend fun loadSnapshot() {
        val s = api.snapshot(wardId)
        _state.update {
            it.copy(
                wardName = s.wardName, lastSeq = s.seq, layout = s.layout, patients = s.patients,
                positions = s.positions.associateBy { p -> p.targetId },
                openEvents = s.openEvents, visits = mergeVisits(it.visits, s.lastVisits),
            )
        }
    }

    suspend fun loadPending() {
        try {
            val p = api.pending(wardId)
            _state.update { it.copy(pending = p.items) }
            // 검토 대기 초안은 미리 받아 둔다
            for (item in p.items) if (item.kind == "draft_review" && item.draftId != null && item.draftId !in _state.value.drafts) {
                try { putDraft(api.draft(item.draftId)) } catch (_: Exception) {}
            }
        } catch (e: Exception) { Log.w(TAG, "pending", e) }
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
                val e = gson.fromJson(p, SafetyEvent::class.java)
                _state.update { it.copy(openEvents = upsert(it.openEvents, e) { x -> x.id }) }
                _newEvents.tryEmit(e)
            }
            "safety.event.updated" -> {
                val e = gson.fromJson(p, SafetyEvent::class.java)
                _state.update { s ->
                    val list = if (e.closedAt != null) s.openEvents.filter { it.id != e.id } else upsert(s.openEvents, e) { x -> x.id }
                    s.copy(openEvents = list)
                }
            }
            "visit.changed" -> {
                val v = gson.fromJson(p, Visit::class.java)
                _state.update { it.copy(visits = upsert(it.visits, v) { x -> x.id }) }
            }
            "charting.draft.ready" -> {
                val id = p.asJsonObject.get("draftId")?.asString ?: return
                try { putDraft(api.draft(id)) } catch (e: Exception) { Log.w(TAG, "draft $id", e) }
                loadPending()
            }
            "pending.changed" -> loadPending()
            "patient.changed" -> loadSnapshot()
            else -> {}   // device.status, monitoring.changed 등은 아직 화면이 없다
        }
    }

    fun putDraft(d: Draft) = _state.update { it.copy(drafts = it.drafts + (d.id to d)) }

    private fun <T> upsert(list: List<T>, item: T, key: (T) -> String): List<T> {
        val k = key(item)
        return if (list.any { key(it) == k }) list.map { if (key(it) == k) item else it } else list + item
    }
    private fun mergeVisits(old: List<Visit>, new: List<Visit>): List<Visit> {
        val m = old.associateBy { it.id }.toMutableMap()
        new.forEach { m[it.id] = it }
        return m.values.sortedBy { it.startedAt }
    }

    private companion object { const val TAG = "WardStore" }
}
