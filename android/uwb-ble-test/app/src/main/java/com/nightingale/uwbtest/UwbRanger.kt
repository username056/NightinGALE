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

/*
 * ============================================================================
 * UwbRanger.kt — Jetpack UWB로 실제 거리를 재는 부분
 * ============================================================================
 *
 * [UWB 측거 3단계]
 *   1) 세션 스코프 열기: controllerSessionScope() 또는 controleeSessionScope()
 *        → 이 순간 내 UWB 짧은 주소(2바이트)가 정해진다.
 *   2) OOB 교환: 내 주소를 상대에게 알려주고, 상대 주소와 세션 값을 받는다 (BLE로. 이 파일 밖의 일).
 *   3) prepareSession(params).collect { }: 측거 시작. 결과가 Flow로 계속 흘러 들어온다.
 *
 * 중요한 점: 1)에서 연 "같은 스코프 객체"로 3)을 해야 한다.
 * 스코프를 새로 열면 주소가 바뀌어서, 상대에게 알려준 주소와 달라지고 측거가 안 된다.
 *
 * [컨트롤러 vs 컨트롤리]
 *   컨트롤러(controller): 세션을 주도. 채널·프리앰블을 정하고 측거를 개시한다. (보드 쪽)
 *   컨트롤리(controlee):  컨트롤러를 따라간다. 컨트롤리는 컨트롤러 하나에만 붙을 수 있다. (간호사 폰 쪽)
 *
 * [DS-TWR]
 *   Double-Sided Two-Way Ranging. 두 기기가 신호를 세 번 주고받으며 왕복 시간을 재서 거리를 계산한다.
 *   양쪽 시계 오차를 서로 상쇄하므로 정확하다. 거리 값 자체를 보내는 게 아니라 각 칩이 계산한다.
 */

/**
 * 측거 카드(화면)에 보여 줄 상태 한 묶음.
 * data class = equals/copy/toString을 자동으로 만들어 주는 "값 보관용" 클래스.
 * 모든 필드에 기본값이 있어서 RangingUi()만으로도 "대기" 상태를 만들 수 있다.
 */
data class RangingUi(
    val status: String = "대기",
    val role: String = "-",            // "controller" / "controlee"
    val localAddress: String = "-",    // 내 UWB 주소 (예: "A9:DB")
    val peerAddress: String = "-",     // 상대 UWB 주소
    val sessionId: Int = 0,
    val channel: Int = 0,
    val preamble: Int = 0,
    val count: Int = 0,                // 지금까지 받은 거리 결과 수
    val distance: Float? = null,       // 미터 단위. 아직 결과가 없으면 null
    val azimuth: Float? = null,        // 방위각(도). 폰이 지원하지 않으면 null (S26 Ultra 미지원, 폴드5 지원)
    val elevation: Float? = null,      // 고도각(도). 방위각과 같이 지원 여부에 따라 null
    val rateHz: Float = 0f,            // 초당 결과 수 (갱신 속도)
    val lastUpdateMs: Long = 0L,
    val error: String? = null,
)

/**
 * Jetpack UWB(androidx.core.uwb) 세션 하나를 감싼다.
 * 세션 스코프를 먼저 열어 내 주소를 얻고(OOB로 교환), 같은 스코프로 prepareSession을 수집해야 한다.
 *
 * @param scope 측거 Flow를 수집할 코루틴 공간 (AppController의 scope)
 * @param tag   로그 이름표 ("UWB-A" / "UWB-B")
 */
class UwbRanger(context: Context, private val scope: CoroutineScope, private val tag: String) {
    // UWB 기능의 출발점. 앱 Context로 하나 만들어 두고 계속 쓴다.
    private val manager = UwbManager.createInstance(context.applicationContext)
    private val _ui = MutableStateFlow(RangingUi())
    val ui: StateFlow<RangingUi> = _ui.asStateFlow()

    // 지금 열려 있는 세션 스코프. 컨트롤러/컨트롤리 둘 다 UwbClientSessionScope를 상속한다.
    private var session: UwbClientSessionScope? = null
    // 측거 Flow를 수집하는 코루틴. cancel()하면 측거가 멈춘다.
    private var job: Job? = null
    // 최근 결과 도착 시각 10개. 갱신 속도(Hz) 계산용. ArrayDeque = 앞뒤로 넣고 빼기 쉬운 큐.
    private val stamps = ArrayDeque<Long>()

    /** 내 UWB 주소. 세션을 열기 전이면 null */
    val localAddress: UwbAddress? get() = session?.localAddress

    // as? = 안전한 형변환. 타입이 다르면 예외 대신 null을 돌려준다.
    fun controllerScope(): UwbControllerSessionScope? = session as? UwbControllerSessionScope
    fun controleeScope(): UwbControleeSessionScope? = session as? UwbControleeSessionScope

    /**
     * 1단계(컨트롤리): 세션 스코프를 열고 내 주소를 만든다. 간호사 폰(폰 B)이 쓴다.
     * suspend 함수: 칩과 통신하느라 시간이 걸려서 코루틴 안에서 기다렸다가 결과를 받는다.
     */
    suspend fun openControlee(): UwbControleeSessionScope {
        stop()   // 이전 측거가 돌고 있으면 먼저 멈춘다
        val s = manager.controleeSessionScope()
        session = s
        val addr = s.localAddress.address.hex()
        _ui.value = RangingUi(status = "컨트롤리 준비됨", role = "controlee", localAddress = addr)
        AppLog.i(tag, "컨트롤리 세션 준비, 내 주소=$addr")
        return s
    }

    /**
     * 1단계(컨트롤러): 세션 스코프를 열고 내 주소를 만든다. 보드 흉내(폰 A)가 쓴다.
     * 컨트롤러는 폰이 기본 채널·프리앰블(uwbComplexChannel)도 정해 준다.
     */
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

    /**
     * 3단계: 측거 시작. 1단계에서 연 같은 스코프로 prepareSession을 부른다.
     * 이 함수 자체는 바로 끝나고, 실제 결과는 코루틴(job) 안에서 계속 들어온다.
     */
    fun start(params: RangingParameters) {
        val s = session
        if (s == null) {
            fail("세션이 없습니다. 먼저 준비(주소 만들기)하세요")
            return
        }
        job?.cancel()     // 이전 측거 코루틴이 있으면 취소
        stamps.clear()
        val peer = params.peerDevices.firstOrNull()?.address?.address?.hex() ?: "-"
        val ch = params.complexChannel
        // copy(...) = data class의 일부 값만 바꾼 새 객체를 만든다. 나머지 값(role, localAddress)은 유지된다.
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
                // prepareSession은 Flow<RangingResult>를 돌려준다.
                // collect { } = Flow에서 값이 나올 때마다 블록을 실행. 측거가 끝날 때까지 여기서 계속 머문다.
                s.prepareSession(params).collect { onResult(it) }
                AppLog.i(tag, "측거 flow 종료")
                _ui.update { it.copy(status = "종료됨") }
            } catch (e: CancellationException) {
                // 코루틴 취소(stop() 호출)는 정상 종료 신호다. 삼키지 말고 다시 던져야 코루틴이 제대로 끝난다.
                throw e
            } catch (e: Exception) {
                fail("측거 실패: ${e::class.simpleName}: ${e.message}")
            }
        }
    }

    /** 측거 중지. 코루틴을 취소하면 Flow 수집이 끝나고 UWB 세션도 닫힌다. */
    fun stop() {
        val j = job ?: return   // 돌고 있는 측거가 없으면 아무것도 안 한다
        job = null
        j.cancel()
        AppLog.i(tag, "측거 중지")
        _ui.update { it.copy(status = "중지됨") }
    }

    private fun fail(msg: String) {
        AppLog.e(tag, msg)
        _ui.update { it.copy(status = "오류", error = msg) }
    }

    /**
     * 측거 결과 하나를 처리한다.
     * RangingResult는 sealed class라 when으로 종류별로 나눠 처리한다.
     *   - RangingResultPosition:         거리(·각도) 측정값. 측거 중 계속 들어온다
     *   - RangingResultInitialized:      세션이 준비되었다 (결과가 오기 직전)
     *   - RangingResultPeerDisconnected: 상대가 응답하지 않는다 (멀어졌거나 꺼짐)
     *   - RangingResultFailure:          측거 실패 (파라미터 불일치 등)
     */
    private fun onResult(r: RangingResult) {
        val peer = r.device.address.address.hex()
        when (r) {
            is RangingResult.RangingResultPosition -> {
                // ---- 갱신 속도(Hz) 계산: 최근 10개 결과의 시간 간격으로 구한다 ----
                val now = System.currentTimeMillis()
                stamps.addLast(now)
                while (stamps.size > 10) stamps.removeFirst()
                // (결과 수 - 1) / 걸린 시간(초). coerceAtLeast(1)은 0으로 나누기 방지.
                val rate = if (stamps.size >= 2) {
                    (stamps.size - 1) * 1000f / (stamps.last() - stamps.first()).coerceAtLeast(1L)
                } else 0f
                // position.distance?.value = 미터 단위 Float. 측정 실패한 회차는 distance가 null일 수 있다.
                val p = r.position
                _ui.update {
                    it.copy(
                        status = "측거 중", count = it.count + 1, peerAddress = peer,
                        distance = p.distance?.value, azimuth = p.azimuth?.value, elevation = p.elevation?.value,
                        rateHz = rate, lastUpdateMs = now,
                    )
                }
                // 로그가 넘치지 않게 처음 3개와 20개마다 하나씩만 남긴다.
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

    /**
     * 실패 이유 코드 → 읽을 수 있는 이름. 디버깅할 때 가장 먼저 보는 값이다.
     *   BAD_PARAMETERS:       세션 ID·채널·프리앰블·키 중 하나가 상대와 다르거나 폰이 지원하지 않는 값
     *   FAILED_TO_START:      칩이 세션을 시작하지 못함
     *   STOPPED_BY_PEER:      상대가 측거를 멈춤
     *   STOPPED_BY_LOCAL:     내가 멈춤
     *   SYSTEM_POLICY:        시스템 정책(예: 앱이 백그라운드로 감, UWB 꺼짐)
     *   MAX_RR_RETRY_REACHED: 상대 응답이 없어 재시도 한도를 넘음
     */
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
