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

/** 앱 전체 상태. 화면 회전이나 재생성과 무관하게 하나만 유지한다. */
class AppController private constructor(context: Context) {
    val appContext: Context = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val rangerA = UwbRanger(appContext, scope, "UWB-A")
    val rangerB = UwbRanger(appContext, scope, "UWB-B")
    val board = BoardEmulator(appContext, scope, rangerA)
    val phone = PhoneClient(appContext, scope, rangerB)

    private val _caps = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val caps: StateFlow<List<Pair<String, String>>> = _caps.asStateFlow()
    private val _capsBusy = MutableStateFlow(false)
    val capsBusy: StateFlow<Boolean> = _capsBusy.asStateFlow()

    fun refreshCapabilities() {
        if (_capsBusy.value) return
        scope.launch {
            _capsBusy.value = true
            try {
                _caps.value = Capabilities.collect(appContext)
                val uwb = _caps.value.firstOrNull { it.first == "UWB isAvailable()" }?.second ?: "확인 못 함"
                AppLog.i("확인", "기능 확인 완료: UWB isAvailable=$uwb")
            } catch (e: Exception) {
                AppLog.e("확인", "기능 확인 실패", e)
            } finally {
                _capsBusy.value = false
            }
        }
    }

    /** 수동 모드 1단계: 세션을 열어 내 주소를 만든다 */
    fun manualPrepare(controller: Boolean) {
        val r = if (controller) rangerA else rangerB
        scope.launch {
            try {
                if (controller) r.openController() else r.openControlee()
            } catch (e: Exception) {
                AppLog.e("수동", "세션 준비 실패: ${e::class.simpleName}: ${e.message}")
            }
        }
    }

    /** 수동 모드 2단계: 상대 주소와 세션 값을 손으로 맞춰 측거 시작 */
    fun manualStart(controller: Boolean, sessionIdText: String, peerHex: String, channelText: String, preambleText: String) {
        val r = if (controller) rangerA else rangerB
        try {
            val sessionId = parseSessionId(sessionIdText)
            val peer = peerHex.parseHex()
            require(peer.size == 2) { "상대 주소는 2바이트(예: 1A:2B)여야 합니다" }
            val ch = channelText.trim().toInt()
            val pre = preambleText.trim().toInt()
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
            AppLog.e("수동", "입력 오류: ${e.message}")
        }
    }

    private fun parseSessionId(text: String): Int {
        val s = text.trim()
        return if (s.startsWith("0x", ignoreCase = true)) s.substring(2).toLong(16).toInt() else s.toLong().toInt()
    }

    companion object {
        @Volatile
        private var instance: AppController? = null

        fun get(context: Context): AppController =
            instance ?: synchronized(this) { instance ?: AppController(context).also { instance = it } }
    }
}
