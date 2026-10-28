package com.nightingale.uwbtest

import android.content.Context
import androidx.core.uwb.RangingParameters
import androidx.core.uwb.RangingResult
import androidx.core.uwb.UwbAddress
import androidx.core.uwb.UwbClientSessionScope
import androidx.core.uwb.UwbControleeSessionScope
import androidx.core.uwb.UwbControllerSessionScope
import androidx.core.uwb.UwbManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RangingUi(
    val status: String = "대기",
    val role: String = "-",
    val localAddress: String = "-",
    val peerAddress: String = "-",
    val sessionId: Int = 0,
    val channel: Int = 0,
    val preamble: Int = 0,
    val count: Int = 0,
    val distance: Float? = null,
    val azimuth: Float? = null,
    val elevation: Float? = null,
    val rateHz: Float = 0f,
    val lastUpdateMs: Long = 0L,
    val error: String? = null,
)

/**
 * Jetpack UWB(androidx.core.uwb) 세션 하나를 감싼다.
 * 세션 스코프를 먼저 열어 내 주소를 얻고(OOB로 교환), 같은 스코프로 prepareSession을 수집해야 한다.
 */
class UwbRanger(context: Context, private val scope: CoroutineScope, private val tag: String) {
    private val manager = UwbManager.createInstance(context.applicationContext)
    private val _ui = MutableStateFlow(RangingUi())
    val ui: StateFlow<RangingUi> = _ui.asStateFlow()

    private var session: UwbClientSessionScope? = null
    private var job: Job? = null
    private val stamps = ArrayDeque<Long>()

    val localAddress: UwbAddress? get() = session?.localAddress

    fun controllerScope(): UwbControllerSessionScope? = session as? UwbControllerSessionScope
    fun controleeScope(): UwbControleeSessionScope? = session as? UwbControleeSessionScope

    suspend fun openControlee(): UwbControleeSessionScope {
        stop()
        val s = manager.controleeSessionScope()
        session = s
        val addr = s.localAddress.address.hex()
        _ui.value = RangingUi(status = "컨트롤리 준비됨", role = "controlee", localAddress = addr)
        AppLog.i(tag, "컨트롤리 세션 준비, 내 주소=$addr")
        return s
    }

    suspend fun openController(): UwbControllerSessionScope {
        stop()
        val s = manager.controllerSessionScope()
        session = s
        val addr = s.localAddress.address.hex()
        val ch = s.uwbComplexChannel
        _ui.value = RangingUi(
            status = "컨트롤러 준비됨", role = "controller", localAddress = addr,
            channel = ch.channel, preamble = ch.preambleIndex,
        )
        AppLog.i(tag, "컨트롤러 세션 준비, 내 주소=$addr, 기본 채널=${ch.channel}/프리앰블=${ch.preambleIndex}")
        return s
    }

    fun start(params: RangingParameters) {
        val s = session
        if (s == null) {
            fail("세션이 없습니다. 먼저 준비(주소 만들기)하세요")
            return
        }
        job?.cancel()
        stamps.clear()
        val peer = params.peerDevices.firstOrNull()?.address?.address?.hex() ?: "-"
        val ch = params.complexChannel
        _ui.update {
            it.copy(
                status = "측거 시작 중", peerAddress = peer, sessionId = params.sessionId,
                channel = ch?.channel ?: 0, preamble = ch?.preambleIndex ?: 0,
                count = 0, distance = null, azimuth = null, elevation = null, rateHz = 0f, error = null,
            )
        }
        AppLog.i(
            tag,
            "prepareSession role=${_ui.value.role} session=0x${Integer.toHexString(params.sessionId)} " +
                "ch=${ch?.channel}/pre=${ch?.preambleIndex} peer=$peer config=${params.uwbConfigType} rate=${params.updateRateType}",
        )
        job = scope.launch {
            try {
                s.prepareSession(params).collect { onResult(it) }
                AppLog.i(tag, "측거 flow 종료")
                _ui.update { it.copy(status = "종료됨") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail("측거 실패: ${e::class.simpleName}: ${e.message}")
            }
        }
    }

    fun stop() {
        val j = job ?: return
        job = null
        j.cancel()
        AppLog.i(tag, "측거 중지")
        _ui.update { it.copy(status = "중지됨") }
    }

    private fun fail(msg: String) {
        AppLog.e(tag, msg)
        _ui.update { it.copy(status = "오류", error = msg) }
    }

    private fun onResult(r: RangingResult) {
        val peer = r.device.address.address.hex()
        when (r) {
            is RangingResult.RangingResultPosition -> {
                val now = System.currentTimeMillis()
                stamps.addLast(now)
                while (stamps.size > 10) stamps.removeFirst()
                val rate = if (stamps.size >= 2) {
                    (stamps.size - 1) * 1000f / (stamps.last() - stamps.first()).coerceAtLeast(1L)
                } else 0f
                val p = r.position
                _ui.update {
                    it.copy(
                        status = "측거 중", count = it.count + 1, peerAddress = peer,
                        distance = p.distance?.value, azimuth = p.azimuth?.value, elevation = p.elevation?.value,
                        rateHz = rate, lastUpdateMs = now,
                    )
                }
                val n = _ui.value.count
                if (n <= 3 || n % 20 == 0) {
                    AppLog.i(tag, "#$n d=${p.distance?.value} az=${p.azimuth?.value} el=${p.elevation?.value} peer=$peer")
                }
            }
            is RangingResult.RangingResultInitialized -> {
                AppLog.i(tag, "세션 초기화됨 peer=$peer")
                _ui.update { it.copy(status = "초기화됨, 결과 대기", peerAddress = peer) }
            }
            is RangingResult.RangingResultPeerDisconnected -> {
                AppLog.e(tag, "상대 끊김 peer=$peer reason=${reasonText(r.reason)}")
                _ui.update { it.copy(status = "상대 끊김 (${reasonText(r.reason)})") }
            }
            is RangingResult.RangingResultFailure -> {
                AppLog.e(tag, "측거 실패 peer=$peer reason=${reasonText(r.reason)}")
                _ui.update { it.copy(status = "실패 (${reasonText(r.reason)})", error = reasonText(r.reason)) }
            }
        }
    }

    private fun reasonText(reason: Int): String = when (reason) {
        RangingResult.RANGING_FAILURE_REASON_BAD_PARAMETERS -> "BAD_PARAMETERS"
        RangingResult.RANGING_FAILURE_REASON_FAILED_TO_START -> "FAILED_TO_START"
        RangingResult.RANGING_FAILURE_REASON_STOPPED_BY_PEER -> "STOPPED_BY_PEER"
        RangingResult.RANGING_FAILURE_REASON_STOPPED_BY_LOCAL -> "STOPPED_BY_LOCAL"
        RangingResult.RANGING_FAILURE_REASON_SYSTEM_POLICY -> "SYSTEM_POLICY"
        RangingResult.RANGING_FAILURE_REASON_MAX_RR_RETRY_REACHED -> "MAX_RR_RETRY_REACHED"
        else -> "UNKNOWN($reason)"
    }
}
