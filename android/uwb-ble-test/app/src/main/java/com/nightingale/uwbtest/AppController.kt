package com.nightingale.uwbtest

import android.content.Context
import androidx.core.uwb.RangingParameters
import androidx.core.uwb.UwbAddress
import androidx.core.uwb.UwbComplexChannel
import androidx.core.uwb.UwbDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/*
 * ============================================================================
 * AppController.kt — 앱의 "두뇌". 모든 부품을 만들고 하나로 묶는다
 * ============================================================================
 *
 * 부품 구성
 *   rangerA ─┐
 *            └─ board (BoardEmulator): 폰 A = 보드 흉내. rangerA로 컨트롤러 측거
 *   rangerB ─┐
 *            └─ phone (PhoneClient):   폰 B = 간호사 폰. rangerB로 컨트롤리 측거
 *   caps:     "기능 확인" 탭에 보여 줄 기기·권한·UWB 지원 목록
 *
 * 한 폰에서 A·B를 둘 다 만들어 두지만, 실제로는 폰 한 대가 A 또는 B 중 하나만 쓴다.
 *
 * 실제 팀 앱(staff-app)에서는 이 역할을 ViewModel이나 Hilt 같은 DI(의존성 주입)로 나누게 된다.
 * 테스트 앱이라 단순하게 싱글턴 하나로 처리했다.
 */

/** 앱 전체 상태. 화면 회전이나 재생성과 무관하게 하나만 유지한다. */
// private constructor = 밖에서 AppController(...)로 직접 만들 수 없다. 반드시 AppController.get()으로 받는다.
class AppController private constructor(context: Context) {
    // applicationContext: 앱이 살아 있는 동안 유지되는 Context.
    // Activity의 Context를 오래 들고 있으면 화면이 닫혀도 메모리에서 안 지워지는 "메모리 누수"가 생기므로,
    // 오래 사는 객체는 항상 applicationContext를 쓴다.
    val appContext: Context = context.applicationContext

    /*
     * CoroutineScope = 코루틴(비동기 작업)들이 사는 "공간". 이 스코프로 launch한 작업들을 한꺼번에 관리한다.
     *   SupervisorJob(): 자식 작업 하나가 실패해도 다른 작업은 계속 돌게 한다.
     *                    (일반 Job이면 하나가 터질 때 형제 작업까지 모두 취소된다)
     *   Dispatchers.Main.immediate: 기본 실행 위치를 메인(UI) 스레드로. immediate는
     *                    이미 메인 스레드에서 부르면 줄 서지 않고 바로 실행한다.
     * UWB·BLE API의 무거운 일은 라이브러리가 내부에서 다른 스레드로 처리하므로 메인에서 불러도 된다.
     */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // 측거기 두 개. 세 번째 인자는 로그에 찍힐 이름표.
    val rangerA = UwbRanger(appContext, scope, "UWB-A")
    val rangerB = UwbRanger(appContext, scope, "UWB-B")
    // 각 역할은 자기 측거기를 받아서 쓴다.
    val board = BoardEmulator(appContext, scope, rangerA)
    val phone = PhoneClient(appContext, scope, rangerB)
    // 스텔라 탭: 내 주소를 직접 정하는 측거기 (Android 16 android.ranging, FixedRanger.kt)
    val fixed = FixedRanger(appContext)

    // "기능 확인" 탭 데이터. Pair<항목 이름, 값> 목록. 예) "UWB isAvailable()" to "예"
    private val _caps = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val caps: StateFlow<List<Pair<String, String>>> = _caps.asStateFlow()
    // 확인 중이면 true. 화면에서 버튼을 "확인 중…"으로 바꾸고 비활성화하는 데 쓴다.
    private val _capsBusy = MutableStateFlow(false)
    val capsBusy: StateFlow<Boolean> = _capsBusy.asStateFlow()

    /** "다시 확인" 버튼, 권한 허용 직후 호출. 기기 기능을 다시 수집한다. */
    fun refreshCapabilities() {
        if (_capsBusy.value) return   // 이미 확인 중이면 중복 실행하지 않는다
        // launch = 코루틴 시작. Capabilities.collect가 suspend 함수(UWB 세션을 여는 데 시간이 걸림)라
        // 코루틴 안에서만 부를 수 있다.
        scope.launch {
            _capsBusy.value = true
            try {
                _caps.value = Capabilities.collect(appContext)
                val uwb = _caps.value.firstOrNull { it.first == "UWB isAvailable()" }?.second ?: "확인 못 함"
                AppLog.i("확인", "기능 확인 완료: UWB isAvailable=$uwb")
            } catch (e: Exception) {
                AppLog.e("확인", "기능 확인 실패", e)
            } finally {
                // finally = 성공하든 실패하든 반드시 실행. 버튼이 "확인 중"에 갇히지 않게 한다.
                _capsBusy.value = false
            }
        }
    }

    /*
     * ----------------------------------------------------------------------
     * 수동 모드: BLE 없이 UWB만 시험하는 기능
     * ----------------------------------------------------------------------
     * BLE 교환이 실패할 때 "UWB 자체는 되는가?"를 따로 확인하려고 만들었다.
     * 두 폰의 화면에 뜬 주소를 사람이 서로 입력해서, BLE가 하던 OOB 교환을 손으로 대신한다.
     */

    /** 수동 모드 1단계: 세션을 열어 내 주소를 만든다 */
    // controller=true면 A(컨트롤러), false면 B(컨트롤리). 세션 스코프를 열면 UWB 짧은 주소가 정해진다.
    fun manualPrepare(controller: Boolean) {
        val r = if (controller) rangerA else rangerB
        scope.launch {
            try {
                if (controller) r.openController() else r.openControlee()
            } catch (e: Exception) {
                // e::class.simpleName = 예외 클래스 이름(예: SecurityException). 원인 파악에 도움이 된다.
                AppLog.e("수동", "세션 준비 실패: ${e::class.simpleName}: ${e.message}")
            }
        }
    }

    /** 수동 모드 2단계: 상대 주소와 세션 값을 손으로 맞춰 측거 시작 */
    fun manualStart(controller: Boolean, sessionIdText: String, peerHex: String, channelText: String, preambleText: String) {
        val r = if (controller) rangerA else rangerB
        try {
            // ---- 사용자 입력을 숫자·바이트로 변환 ----
            val sessionId = parseSessionId(sessionIdText)
            val peer = peerHex.parseHex()
            require(peer.size == 2) { "상대 주소는 2바이트(예: 1A:2B)여야 합니다" }
            val ch = channelText.trim().toInt()
            val pre = preambleText.trim().toInt()

            /*
             * RangingParameters = "어떻게 측거할지"를 담은 설정 묶음. 인자 순서:
             *   1) uwbConfigType   CONFIG_UNICAST_DS_TWR: 1:1, 양방향 2회 교환(DS-TWR), 정적 STS
             *   2) sessionId       양쪽이 같아야 하는 세션 번호
             *   3) subSessionId    하위 세션(여기선 안 씀) → 0
             *   4) sessionKeyInfo  정적 STS 키 8바이트 (Nus.SESSION_KEY)
             *   5) subSessionKeyInfo 하위 세션 키 → null
             *   6) complexChannel  채널 + 프리앰블. 양쪽이 같아야 한다
             *   7) peerDevices     측거 상대 목록 (UWB 주소로 만든 UwbDevice)
             *   8) updateRateType  결과를 얼마나 자주 받을지. FREQUENT = 가장 자주
             */
            val params = RangingParameters(
                RangingParameters.CONFIG_UNICAST_DS_TWR,
                sessionId,
                0,
                Nus.SESSION_KEY,
                null,
                UwbComplexChannel(ch, pre),
                listOf(UwbDevice(UwbAddress(peer))),
                RangingParameters.RANGING_UPDATE_RATE_FREQUENT,
            )
            r.start(params)
        } catch (e: Exception) {
            // 숫자 변환 실패(NumberFormatException), 주소 길이 오류(IllegalArgumentException) 등
            AppLog.e("수동", "입력 오류: ${e.message}")
        }
    }

    /** "0x12345678"(16진수) 또는 "305419896"(10진수) 둘 다 받아 Int로 바꾼다. */
    // Long으로 먼저 읽는 이유: 0xFFFFFFFF 같은 값은 Int 범위를 넘으므로 Long으로 읽은 뒤 Int로 자른다.
    private fun parseSessionId(text: String): Int {
        val s = text.trim()
        return if (s.startsWith("0x", ignoreCase = true)) s.substring(2).toLong(16).toInt() else s.toLong().toInt()
    }

    /*
     * 싱글턴 만들기 (Double-Checked Locking)
     *   1) instance가 있으면 바로 돌려준다 (빠른 길).
     *   2) 없으면 synchronized로 잠근 뒤 한 번 더 확인하고 만든다.
     *      → 두 스레드가 동시에 들어와도 객체가 하나만 만들어진다.
     *   @Volatile: 한 스레드가 instance에 값을 넣으면 다른 스레드가 즉시 볼 수 있게 한다.
     * MainActivity가 화면 재생성으로 여러 번 만들어져도 AppController는 하나만 유지되어
     * 측거 상태가 날아가지 않는다.
     */
    companion object {
        @Volatile
        private var instance: AppController? = null

        fun get(context: Context): AppController =
            instance ?: synchronized(this) { instance ?: AppController(context).also { instance = it } }
    }
}
