package com.nightingale.staff.uwb

import android.content.Context
import android.os.Build
import android.ranging.RangingData
import android.ranging.RangingDevice
import android.ranging.RangingManager
import android.ranging.RangingPreference
import android.ranging.RangingSession
import android.ranging.SessionConfig
import android.ranging.raw.RawInitiatorRangingConfig
import android.ranging.raw.RawRangingDevice
import android.ranging.uwb.UwbAddress
import android.ranging.uwb.UwbComplexChannel
import android.ranging.uwb.UwbRangingParams
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 태그 한 개와의 측거 결과 */
data class RangingSample(val distanceM: Float, val azimuthDeg: Float?, val atMs: Long)

/** 측거 설정. 테스트 앱(uwb-ble-test) 스텔라 탭과 같다 */
data class TagRangingParams(
    val myAddress: ByteArray,     // 2바이트. 폰이 컨트롤러라 직접 정한다
    val peerAddress: ByteArray,   // 2바이트. 태그 스케치의 devAddr
    val sessionId: Int,
    val channel: Int = 9,         // 한국에서 폰은 채널 9만 된다(5는 규제로 막힘)
    val preamble: Int = 10,
)

/**
 * 폰 ↔ 환자 태그(Arduino Stella) UWB 측거. Android 16 android.ranging API.
 * 폰이 컨트롤러(INITIATOR), 태그가 컨트롤리(RESPONDER). 내 주소를 직접 정하므로 태그 스케치의 상대 주소와 맞출 수 있다.
 * 정적 STS 키는 NXP 기본값(vendor 0708 + IV 010203040506)으로 태그와 같다.
 */
class TagRanger(context: Context) {
    private val appContext = context.applicationContext
    private val _sample = MutableStateFlow<RangingSample?>(null)
    val sample: StateFlow<RangingSample?> = _sample.asStateFlow()
    private val _status = MutableStateFlow("대기")
    val status: StateFlow<String> = _status.asStateFlow()
    private var session: Any? = null

    val supported: Boolean get() = Build.VERSION.SDK_INT >= 36

    fun start(p: TagRangingParams) {
        if (!supported) { _status.value = "Android 16 이상 필요"; return }
        stop()
        try { startApi36(p) } catch (e: Exception) {
            Log.e(TAG, "start", e); _status.value = "시작 실패: ${e.message}"
        }
    }

    @RequiresApi(36)
    private fun startApi36(p: TagRangingParams) {
        val manager = appContext.getSystemService(RangingManager::class.java) ?: throw IllegalStateException("RangingManager 없음")
        val uwb = UwbRangingParams.Builder(p.sessionId, UwbRangingParams.CONFIG_UNICAST_DS_TWR,
            UwbAddress.fromBytes(p.myAddress), UwbAddress.fromBytes(p.peerAddress))
            .setSessionKeyInfo(SESSION_KEY)
            .setComplexChannel(UwbComplexChannel.Builder().setChannel(p.channel).setPreambleIndex(p.preamble).build())
            .setRangingUpdateRate(RawRangingDevice.UPDATE_RATE_NORMAL)
            .build()
        val raw = RawRangingDevice.Builder().setRangingDevice(RangingDevice.Builder().build()).setUwbRangingParams(uwb).build()
        val pref = RangingPreference.Builder(RangingPreference.DEVICE_ROLE_INITIATOR, RawInitiatorRangingConfig.Builder().addRawRangingDevice(raw).build())
            .setSessionConfig(SessionConfig.Builder().setAngleOfArrivalNeeded(true).build())
            .build()
        val s = manager.createRangingSession(appContext.mainExecutor, object : RangingSession.Callback {
            override fun onOpened() { _status.value = "세션 열림" }
            override fun onOpenFailed(reason: Int) { _status.value = "열기 실패 ($reason)" }
            override fun onStarted(peer: RangingDevice, technology: Int) { _status.value = "측거 중" }
            override fun onResults(peer: RangingDevice, data: RangingData) {
                val d = data.distance?.measurement?.toFloat() ?: return
                val az = data.azimuth?.measurement?.let { Math.toDegrees(it).toFloat() }
                _sample.value = RangingSample(d, az, System.currentTimeMillis())
            }
            override fun onStopped(peer: RangingDevice, reason: Int) { _status.value = "멈춤 ($reason)" }
            override fun onClosed(reason: Int) { _status.value = "닫힘 ($reason)"; session = null }
        }) ?: throw IllegalStateException("세션 생성 실패")
        session = s
        s.start(pref)
        _status.value = "시작 요청"
    }

    fun stop() {
        val s = session ?: return
        session = null
        if (Build.VERSION.SDK_INT >= 36) try { (s as RangingSession).stop(); s.close() } catch (_: Exception) {}
        _status.value = "중지됨"
        _sample.value = null
    }

    companion object {
        private const val TAG = "TagRanger"
        val SESSION_KEY = byteArrayOf(0x08, 0x07, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06)
        /**
         * "00:21" → 0x0021 의 UCI 바이트 [0x21, 0x00]. UwbAddress.fromBytes 는 받은 순서 그대로 칩(UCI, 리틀 엔디언)에 넣으므로 적은 순서를
         * 뒤집어야 태그 스케치의 {0x21, 0x00}(= 0x0021)과 같은 주소가 된다. 33:33 같은 대칭 주소로만 시험해서 지금까지 드러나지 않았다
         * (폴드5 로그 DeviceMacAddress=[0,209] 로 확인, 2026-11-09)
         */
        fun parseAddr(text: String): ByteArray = text.split(":").map { it.trim().toInt(16).toByte() }.reversed().toByteArray()
        fun parseSessionId(text: String): Int {
            val s = text.trim()
            return if (s.startsWith("0x", true)) s.substring(2).toLong(16).toInt() else s.toLong().toInt()
        }
    }
}
