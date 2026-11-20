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
    val nearSinceMs: Long? = null,       // 1 m 안에 들어온 시각
    val farSinceMs: Long? = null,        // 방문 중 1 m 밖으로 나간 시각
    val visit: Visit? = null,            // 열린 방문
    val message: String = "",
)

/**
 * UWB 근접 → 방문 자동 기록 (차팅 계획서 F1 근접 규칙)
 *   시작: 환자 태그와 1 m 이내가 1초 이어지면 방문 시작 (→ 서버 방문 API, 열린 경보면 서버가 도착 기록)
 *   종료: 1 m 밖이 1초 이어지거나 다른 환자 방문이 시작되면 종료. 30분이 지나면 자동 종료
 * 측거가 끊겨 값이 안 오면(마지막 값이 5초 넘음) 거리를 모르는 것으로 보고 "밖"으로 센다.
 * onVisitStart/onVisitEnd에 VisitRecorder가 붙어 방문 동안 녹음한다. 녹음이 끝나면 CaptureQueue가 STT한다.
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
    var onVisitEnd: ((Visit, String) -> Unit)? = null   // (방문, 종료 사유)
    private var job: Job? = null
    private var params: TagRangingParams? = null
    private var lastStartMs = 0L

    fun start() {
        val addr = settings.proximityTagAddress
        val tagId = addr   // 서버 태그 ID = UWB 주소
        if (addr.isBlank()) { _state.update { it.copy(message = "태그 UWB 주소가 비어 있음") }; return }
        val p = try {
            TagRangingParams(
                myAddress = TagRanger.parseAddr(settings.myUwbAddress), peerAddress = TagRanger.parseAddr(addr),
                sessionId = TagRanger.parseSessionId(settings.uwbSessionId),
                channel = settings.uwbChannel, preamble = settings.uwbPreamble,
            )
        } catch (e: Exception) { _state.update { it.copy(message = "설정 오류: ${e.message}") }; return }
        params = p; lastStartMs = System.currentTimeMillis()
        ranger.start(p)
        _state.value = ProximityState(running = true, tagId = tagId, message = "측거 시작")
        job?.cancel()
        job = scope.launch { while (true) { delay(1000); tick() } }
    }

    /** BLE가 끊겼을 때: 측거만 멈추고 감시는 유지한다(값이 5초 넘게 안 오면 "밖"으로 세어, 그 뒤 1초, 끊긴 지 약 6초 뒤 방문이 끝난다). 재시도도 멈춘다 */
    fun pauseRanging(why: String) {
        params = null
        ranger.stop()
        _state.update { it.copy(distanceM = null, message = why) }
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
        retryIfClosed(now)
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

    /** 폰 OS는 결과가 10초 없으면 세션을 닫는다(SYSTEM_POLICY). 닫히거나 실패했으면 RETRY_S마다 다시 연다 */
    private fun retryIfClosed(now: Long) {
        val p = params ?: return
        val st = ranger.status.value
        val dead = st.startsWith("닫힘") || st.startsWith("멈춤") || st.startsWith("열기 실패") || st.startsWith("시작 실패")
        if (dead && now - lastStartMs >= RETRY_S * 1000) {
            lastStartMs = now
            Log.i(TAG, "ranging $st → restart")
            ranger.start(p)
        }
    }

    private suspend fun startVisit() {
        val addr = _state.value.tagId
        val ward = store.state.value
        // 서버에는 UWB 주소가 아니라 장치 코드(patient-tag-01)를 보낸다. 가짜 서버는 설정 코드가 비어 있으면 주소 그대로
        val tagCode = ward.tagCodeFor(addr, if (settings.useFake) addr else settings.proximityTagCode.ifBlank { addr })
        try {
            val r = store.api.startVisit(VisitStartRequest(tagId = tagCode, startedAt = Instant.now().toString()))
            // 서버 방문 저장이 아직 예시 응답이라 환자가 비어 올 수 있다. 장치 목록의 연결로 채운다
            val pid = r.emrPatientId.ifBlank { ward.patientByTagAddress(addr, tagCode)?.emrPatientId ?: "" }
            val v = r.copy(emrPatientId = pid, nurseName = r.nurseName.ifBlank { settings.staffName })
            store.putVisit(v)
            _state.update { it.copy(visit = v, nearSinceMs = null, farSinceMs = null, message = "방문 시작") }
            onVisitStart?.invoke(v)
        } catch (e: Exception) {
            Log.w(TAG, "startVisit", e)
            _state.update { it.copy(nearSinceMs = null, message = "방문 시작 실패: ${e.message}") }
        }
    }

    private suspend fun endVisit(v: Visit, endType: String) {
        // 서버 호출이 실패해도 녹음은 반드시 멈춰야 하므로 onVisitEnd는 두 경우 모두 부른다
        var ended = v
        try {
            val r = store.api.endVisit(v.id, VisitEndRequest(endType, Instant.now().toString()))
            ended = v.copy(endedAt = r.endedAt)
            store.putVisit(ended)
            _state.update { it.copy(visit = null, nearSinceMs = null, farSinceMs = null, message = "방문 종료 ($endType)") }
        } catch (e: Exception) {
            Log.w(TAG, "endVisit", e)
            _state.update { it.copy(visit = null, nearSinceMs = null, farSinceMs = null, message = "방문 종료 실패: ${e.message}") }
        }
        onVisitEnd?.invoke(ended, endType)
    }

    companion object {
        private const val TAG = "Proximity"
        const val NEAR_M = 1.0f   // 근접 기준(m). 이 안에 START_S 있으면 방문 시작, 방문 중 밖으로 END_S 나가 있으면 종료
        const val START_S = 1
        const val END_S = 1
        const val RETRY_S = 5           // 측거 세션이 닫히면 이 간격으로 다시 연다
        const val MAX_MIN = 30
    }
}
