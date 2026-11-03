package com.nightingale.staff.uwb

import android.util.Log
import com.nightingale.staff.data.Settings
import com.nightingale.staff.data.Visit
import com.nightingale.staff.data.VisitEndRequest
import com.nightingale.staff.data.VisitStartRequest
import com.nightingale.staff.data.WardStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

/** 근접 감시 상태. 화면에 그대로 보여 준다 */
data class ProximityState(
    val running: Boolean = false,
    val tagId: String = "",
    val distanceM: Float? = null,
    val nearSinceMs: Long? = null,       // 1.5m 안에 들어온 시각
    val farSinceMs: Long? = null,        // 방문 중 1.5m 밖으로 나간 시각
    val visit: Visit? = null,            // 열린 방문
    val message: String = "",
)

/**
 * UWB 근접 → 방문 자동 기록 (차팅 계획서 F1 근접 규칙)
 *   시작: 환자 태그와 1.5 m 이내가 10초 이어지면 방문 시작 (→ 서버 방문 API, 열린 경보면 서버가 도착 기록)
 *   종료: 1.5 m 밖이 30초 이어지거나 다른 환자 방문이 시작되면 종료. 30분이 지나면 자동 종료
 * 측거가 끊겨 값이 안 오면(마지막 값이 5초 넘음) 거리를 모르는 것으로 보고 "밖"으로 센다.
 * onVisitStart는 녹음(STT) 시작용 훅이다. 구술 코드가 들어오면 여기에 연결한다.
 */
class ProximityMonitor(
    private val scope: CoroutineScope,
    private val ranger: TagRanger,
    private val settings: Settings,
    private val store: WardStore,
) {
    private val _state = MutableStateFlow(ProximityState())
    val state: StateFlow<ProximityState> = _state.asStateFlow()
    var onVisitStart: ((Visit) -> Unit)? = null
    var onVisitEnd: ((Visit) -> Unit)? = null
    private var job: Job? = null

    fun start() {
        val tagId = settings.proximityTagId
        val addr = settings.tagAddress(tagId)
        if (addr.isBlank()) { _state.update { it.copy(message = "태그 $tagId 의 UWB 주소가 설정에 없음") }; return }
        try {
            ranger.start(TagRangingParams(
                myAddress = TagRanger.parseAddr(settings.myUwbAddress), peerAddress = TagRanger.parseAddr(addr),
                sessionId = TagRanger.parseSessionId(settings.uwbSessionId),
                channel = settings.uwbChannel, preamble = settings.uwbPreamble,
            ))
        } catch (e: Exception) { _state.update { it.copy(message = "설정 오류: ${e.message}") }; return }
        _state.value = ProximityState(running = true, tagId = tagId, message = "측거 시작")
        job?.cancel()
        job = scope.launch { while (true) { delay(1000); tick() } }
    }

    fun stop() {
        job?.cancel(); job = null
        ranger.stop()
        val v = _state.value.visit
        _state.update { it.copy(running = false, distanceM = null, nearSinceMs = null, farSinceMs = null, message = "중지") }
        if (v != null) scope.launch { endVisit(v, "manual") }
    }

    private suspend fun tick() {
        val now = System.currentTimeMillis()
        val s = ranger.sample.value
        val fresh = s != null && now - s.atMs <= 5000
        val d = if (fresh) s!!.distanceM else null
        val near = d != null && d <= NEAR_M
        val st = _state.value
        when {
            st.visit == null -> {
                val since = if (near) st.nearSinceMs ?: now else null
                _state.update { it.copy(distanceM = d, nearSinceMs = since, message = if (near) "근접 ${(now - since!!) / 1000}초" else "대기 (${ranger.status.value})") }
                if (since != null && now - since >= START_S * 1000) startVisit()
            }
            else -> {
                val far = if (!near) st.farSinceMs ?: now else null
                val elapsed = (now - Instant.parse(st.visit.startedAt).toEpochMilli()) / 1000
                _state.update { it.copy(distanceM = d, farSinceMs = far, message = "방문 중 ${elapsed}초" + if (far != null) " · 이탈 ${(now - far) / 1000}초" else "") }
                if (far != null && now - far >= END_S * 1000) endVisit(st.visit, "out_of_range")
                else if (elapsed >= MAX_MIN * 60) endVisit(st.visit, "timeout")
            }
        }
    }

    private suspend fun startVisit() {
        val tagId = _state.value.tagId
        try {
            val v = store.api.startVisit(VisitStartRequest(tagId = tagId, startedAt = Instant.now().toString()))
            _state.update { it.copy(visit = v, nearSinceMs = null, farSinceMs = null, message = "방문 시작") }
            onVisitStart?.invoke(v)
        } catch (e: Exception) {
            Log.w(TAG, "startVisit", e)
            _state.update { it.copy(nearSinceMs = null, message = "방문 시작 실패: ${e.message}") }
        }
    }

    private suspend fun endVisit(v: Visit, endType: String) {
        try {
            val ended = store.api.endVisit(v.id, VisitEndRequest(endType, Instant.now().toString()))
            _state.update { it.copy(visit = null, nearSinceMs = null, farSinceMs = null, message = "방문 종료 ($endType)") }
            onVisitEnd?.invoke(ended)
        } catch (e: Exception) {
            Log.w(TAG, "endVisit", e)
            _state.update { it.copy(visit = null, message = "방문 종료 실패: ${e.message}") }
        }
    }

    companion object {
        private const val TAG = "Proximity"
        const val NEAR_M = 1.5f
        const val START_S = 10
        const val END_S = 30
        const val MAX_MIN = 30
    }
}
