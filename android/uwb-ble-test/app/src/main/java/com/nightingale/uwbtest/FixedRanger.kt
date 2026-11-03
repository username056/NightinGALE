package com.nightingale.uwbtest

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
import android.ranging.raw.RawResponderRangingConfig
import android.ranging.uwb.UwbAddress
import android.ranging.uwb.UwbComplexChannel
import android.ranging.uwb.UwbRangingParams
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/*
 * ============================================================================
 * FixedRanger.kt — 내 UWB 주소를 직접 정해서 측거한다 (Android 16 android.ranging API)
 * ============================================================================
 *
 * [왜 따로 만들었나]
 *   Jetpack UWB(UwbRanger.kt)는 세션을 열 때마다 내 주소를 무작위로 정한다. 앱이 고를 수 없다.
 *   그런데 Arduino Stella 태그 스케치는 주소를 고정해 둔다. 폰 테스트용 사본(stella_tag_phone.ino)은
 *       uint8_t devAddr[]  = {0x33, 0x33};   // 스텔라 자신
 *       uint8_t peerAddr[] = {0x44, 0x44};   // 상대 = 간호사 폰
 *   원본(스텔라 0x2222, C33 0x1111)과 겹치지 않게 한 값이다. 폰이 0x4444가 되면 바로 측거할 수 있다.
 *
 *   Android 16(API 36)에 새로 생긴 android.ranging API는
 *   UwbRangingParams.Builder(세션 ID, 설정 ID, 내 주소, 상대 주소)로 내 주소를 직접 넣을 수 있다.
 *   이 API는 Google Play 서비스를 거치지 않고 OS의 Ranging 모듈을 바로 쓴다.
 *
 * [Jetpack UWB와 다른 점]
 *   - 결과가 Flow가 아니라 콜백(RangingSession.Callback)으로 온다.
 *   - 역할 이름: INITIATOR = 컨트롤러(측거를 주도), RESPONDER = 컨트롤리(따라감).
 *     스텔라는 RESPONDER/CONTROLEE라서 폰은 INITIATOR여야 한다.
 *   - 권한: UWB_RANGING이 아니라 RANGING 권한이 필요하다(Android 16에서 새로 생김, "근처 기기" 묶음).
 *   - 갱신 속도: RawRangingDevice.UPDATE_RATE_NORMAL / INFREQUENT / FREQUENT 중에서 고른다.
 *     스텔라는 200ms마다 측거하니, 실제 주기는 adb shell dumpsys uwb 의 rangingIntervalMs로 확인한다.
 *
 * [스텔라 쪽 설정] (StellaUWB 라이브러리 UWBTracker 생성자 + 테스트용 사본에서 바꾼 값)
 *   DS-TWR, 유니캐스트, 프리앰블 10, 정적 STS(vendor 0x0708, IV 01~06), SP3
 *   채널 9, 240ms, 슬롯 6개/라운드: 폰에 맞춰 사본에서 바꿨다. 폰은 한국에서 채널 5가 막혀 있다
 *   (UWB 칩이 UciStatusRegulationUwbOff로 거절). 원본 스케치는 칩 기본값(채널 5), 200ms, 슬롯 25개다.
 */

/** 화면에서 입력받는 값 한 묶음. 기본값은 폰 테스트용 스텔라 스케치(stella_tag_phone.ino)에 맞춰 두었다. */
data class FixedParams(
    val myAddress: String = "44:44",
    val peerAddress: String = "33:33",
    val sessionId: String = "0x4E470002",
    val channel: String = "9",
    val preamble: String = "10",
    val initiator: Boolean = true,   // true = 컨트롤러(INITIATOR). 스텔라와는 true
    val updateRate: Int = 1,         // RawRangingDevice.UPDATE_RATE_* (1 보통, 2 느리게, 3 빠르게)
)

/**
 * android.ranging 세션 하나를 감싼다. 화면 상태는 UwbRanger와 같은 RangingUi를 써서
 * 같은 측거 카드(RangingPanel)로 보여 준다.
 */
class FixedRanger(context: Context) {
    private val appContext = context.applicationContext
    private val _ui = MutableStateFlow(RangingUi(role = "고정 주소"))
    val ui: StateFlow<RangingUi> = _ui.asStateFlow()

    // Any?로 들고 있는 이유: RangingSession은 API 36에만 있는 클래스라, minSdk 31인 이 앱에서
    // 필드 타입으로 직접 쓰면 오래된 폰에서 클래스 로딩이 꼬일 수 있다. 쓸 때만 형변환한다.
    private var session: Any? = null
    private val stamps = ArrayDeque<Long>()

    /** 이 폰에서 쓸 수 있는가. Android 16 미만이면 API 자체가 없다. */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 36

    fun start(p: FixedParams) {
        if (!supported) {
            fail("Android 16(API 36) 이상에서만 됩니다. 이 폰은 API ${Build.VERSION.SDK_INT}")
            return
        }
        stop()
        try {
            startApi36(p)
        } catch (e: Exception) {
            // SecurityException(RANGING 권한 없음), IllegalArgumentException(주소·값 오류) 등
            fail("시작 실패: ${e::class.simpleName}: ${e.message}")
        }
    }

    @RequiresApi(36)
    private fun startApi36(p: FixedParams) {
        // ---- 입력값 변환 ----
        val my = p.myAddress.parseHex()
        val peer = p.peerAddress.parseHex()
        require(my.size == 2) { "내 주소는 2바이트(예: 44:44)여야 합니다" }
        require(peer.size == 2) { "상대 주소는 2바이트(예: 33:33)여야 합니다" }
        val sessionId = parseInt(p.sessionId)
        val ch = p.channel.trim().toInt()
        val pre = p.preamble.trim().toInt()

        val manager = appContext.getSystemService(RangingManager::class.java)
            ?: throw IllegalStateException("RangingManager 없음 (이 폰은 android.ranging 미지원)")

        /*
         * UwbRangingParams = 이 세션의 UWB 설정.
         *   Builder(세션 ID, 설정 ID, 내 주소, 상대 주소)  ← 여기서 내 주소를 고정한다
         *   setSessionKeyInfo: 정적 STS 키 8바이트 = vendor ID 2바이트(08 07) + STS IV 6바이트(01~06).
         *                      Jetpack 쪽과 같은 Nus.SESSION_KEY. NXP 칩의 기본값과 같아서 스텔라와 맞는다.
         *   setComplexChannel: 채널 + 프리앰블. 스텔라는 9 / 10
         *   setRangingUpdateRate: 결과를 얼마나 자주 받을지
         */
        val uwbParams = UwbRangingParams.Builder(
            sessionId,
            UwbRangingParams.CONFIG_UNICAST_DS_TWR,
            UwbAddress.fromBytes(my),
            UwbAddress.fromBytes(peer),
        )
            .setSessionKeyInfo(Nus.SESSION_KEY)
            .setComplexChannel(UwbComplexChannel.Builder().setChannel(ch).setPreambleIndex(pre).build())
            .setRangingUpdateRate(p.updateRate)
            .build()

        // RangingDevice = 측거 상대를 앱 안에서 구분하는 이름표(UUID가 자동으로 붙는다).
        // UWB 주소는 위 uwbParams에 들어 있고, 이건 콜백에서 "누구 결과인지" 알려 주는 용도다.
        val raw = RawRangingDevice.Builder()
            .setRangingDevice(RangingDevice.Builder().build())
            .setUwbRangingParams(uwbParams)
            .build()

        // 역할에 따라 설정 묶음이 다르다. INITIATOR는 상대 여러 개를 넣을 수 있고(addRawRangingDevice),
        // RESPONDER는 컨트롤러 하나만 넣는다(setRawRangingDevice).
        val builder = if (p.initiator) {
            RangingPreference.Builder(
                RangingPreference.DEVICE_ROLE_INITIATOR,
                RawInitiatorRangingConfig.Builder().addRawRangingDevice(raw).build(),
            )
        } else {
            RangingPreference.Builder(
                RangingPreference.DEVICE_ROLE_RESPONDER,
                RawResponderRangingConfig.Builder().setRawRangingDevice(raw).build(),
            )
        }
        // 방위각·고도각도 달라고 요청한다. 폴드5는 지원한다(dumpsys uwb로 확인)
        val pref = builder.setSessionConfig(SessionConfig.Builder().setAngleOfArrivalNeeded(true).build()).build()

        val role = if (p.initiator) "INITIATOR(컨트롤러)" else "RESPONDER(컨트롤리)"
        stamps.clear()
        _ui.value = RangingUi(
            status = "세션 여는 중", role = role, localAddress = my.hex(), peerAddress = peer.hex(),
            sessionId = sessionId, channel = ch, preamble = pre,
        )
        AppLog.i(
            TAG,
            "start role=$role 내 주소=${my.hex()} 상대=${peer.hex()} session=0x${Integer.toHexString(sessionId)} " +
                "ch=$ch/pre=$pre rate=${p.updateRate}",
        )

        // 콜백은 메인 스레드에서 받는다(mainExecutor). 로그 순서가 화면과 같아진다.
        // 시스템이 세션을 만들지 못하면 null을 돌려준다
        val s = manager.createRangingSession(appContext.mainExecutor, makeCallback())
            ?: throw IllegalStateException("createRangingSession이 null (Ranging 모듈을 쓸 수 없음)")
        session = s
        s.start(pref)
    }

    /** 측거 중지. stop() 뒤 close()까지 해야 OS 쪽 세션 자원이 풀린다. */
    fun stop() {
        val s = session ?: return
        session = null
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                (s as RangingSession).stop()
                s.close()
            } catch (e: Exception) {
                AppLog.e(TAG, "중지 중 오류: ${e.message}")
            }
        }
        AppLog.i(TAG, "측거 중지")
        _ui.update { it.copy(status = "중지됨") }
    }

    private fun fail(msg: String) {
        AppLog.e(TAG, msg)
        _ui.update { it.copy(status = "오류", error = msg) }
    }

    /*
     * 콜백 순서: onOpened(세션 열림) → onStarted(상대와 측거 시작) → onResults(결과, 계속)
     *            → onStopped(상대와 측거 끝) → onClosed(세션 닫힘)
     * 실패하면 onOpenFailed. reason 값은 reasonText()로 이름을 붙인다.
     */
    @RequiresApi(36)
    private fun makeCallback() = object : RangingSession.Callback {
        override fun onOpened() {
            AppLog.i(TAG, "세션 열림")
            _ui.update { it.copy(status = "세션 열림, 상대 찾는 중") }
        }

        override fun onOpenFailed(reason: Int) {
            fail("세션 열기 실패: ${reasonText(reason)}")
        }

        override fun onStarted(peer: RangingDevice, technology: Int) {
            AppLog.i(TAG, "측거 시작됨 (technology=$technology)")
            _ui.update { it.copy(status = "측거 시작됨, 결과 대기") }
        }

        override fun onResults(peer: RangingDevice, data: RangingData) {
            val now = System.currentTimeMillis()
            stamps.addLast(now)
            while (stamps.size > 10) stamps.removeFirst()
            val rate = if (stamps.size >= 2) {
                (stamps.size - 1) * 1000f / (stamps.last() - stamps.first()).coerceAtLeast(1L)
            } else 0f
            // getMeasurement(): 거리는 미터, 각도는 라디안이다. 각도 단위는 문서에 없어서
            // 폴드5로 스텔라와 측거해 확인했다(방위각이 약 ±1.05 = ±60° 범위로 나옴).
            // Jetpack UWB 탭(UwbRanger)과 같이 도(°)로 바꿔서 보여 준다.
            val d = data.distance?.measurement?.toFloat()
            val az = data.azimuth?.measurement?.let { Math.toDegrees(it).toFloat() }
            val el = data.elevation?.measurement?.let { Math.toDegrees(it).toFloat() }
            _ui.update {
                it.copy(
                    status = "측거 중", count = it.count + 1, distance = d, azimuth = az, elevation = el,
                    rateHz = rate, lastUpdateMs = now, error = null,
                )
            }
            val n = _ui.value.count
            if (n <= 3 || n % 20 == 0) AppLog.i(TAG, "#$n d=$d az=$az el=$el")
        }

        override fun onStopped(peer: RangingDevice, reason: Int) {
            AppLog.e(TAG, "상대와 측거 멈춤: ${reasonText(reason)}")
            _ui.update { it.copy(status = "멈춤 (${reasonText(reason)})") }
        }

        override fun onClosed(reason: Int) {
            AppLog.i(TAG, "세션 닫힘: ${reasonText(reason)}")
            _ui.update { it.copy(status = "닫힘 (${reasonText(reason)})") }
        }
    }

    /**
     * 이유 코드 → 이름 (RangingSession.Callback.REASON_*).
     *   NO_PEERS_FOUND: 상대 응답 없음 (스텔라 꺼짐, 주소·세션 ID·채널·프리앰블·키 불일치, 같은 세션의 C33이 먼저 잡음)
     *   UNSUPPORTED:    폰이 이 설정(채널·프리앰블·속도 등)을 지원하지 않음
     *   SYSTEM_POLICY:  UWB 꺼짐, 앱이 백그라운드로 감 등
     */
    private fun reasonText(reason: Int): String = when (reason) {
        0 -> "UNKNOWN"
        1 -> "LOCAL_REQUEST"
        2 -> "REMOTE_REQUEST"
        3 -> "UNSUPPORTED"
        4 -> "SYSTEM_POLICY"
        5 -> "NO_PEERS_FOUND"
        else -> "($reason)"
    }

    /** "0x4E470002"(16진수) 또는 "1313275906"(10진수) */
    private fun parseInt(text: String): Int {
        val s = text.trim()
        return if (s.startsWith("0x", ignoreCase = true)) s.substring(2).toLong(16).toInt() else s.toLong().toInt()
    }

    private companion object {
        const val TAG = "UWB-고정"
    }
}
