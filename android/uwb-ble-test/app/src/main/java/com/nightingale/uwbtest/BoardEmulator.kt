package com.nightingale.uwbtest

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import androidx.core.uwb.RangingParameters
import androidx.core.uwb.UwbAddress
import androidx.core.uwb.UwbComplexChannel
import androidx.core.uwb.UwbDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/*
 * ============================================================================
 * BoardEmulator.kt — 폰 A가 "보드(Stella/Portenta)인 척" 하는 코드
 * ============================================================================
 *
 * 보드가 아직 없어서, 폰 한 대가 보드 펌웨어(NearbyDemo)와 똑같이 행동하게 만들었다.
 * 그래야 다른 폰(폰 B)에서 실제 앱과 같은 흐름을 시험할 수 있다.
 * 보드가 오면 이 파일은 필요 없어지고, PhoneClient가 진짜 보드에 붙는다.
 *
 * 보드가 하는 일 (= 이 파일이 하는 일)
 *   1) GATT 서버를 열고 NUS 서비스(RX·TX 특성)를 등록한다.
 *   2) "NUS 서비스 있어요"라고 BLE 광고를 한다 → 폰 B의 스캔에 잡힌다.
 *   3) 폰 B가 연결해서 TX 알림을 구독(CCCD write)한다.
 *   4) 폰 B가 RX에 0xA5를 쓰면 → 컨트롤러 세션을 열고 0x01 + DevCfg(내 UWB 주소)를 알림으로 보낸다.
 *   5) 폰 B가 RX에 0x0B + PhoneCfg를 쓰면 → 받은 값으로 컨트롤러 측거를 시작하고 0x02를 보낸다.
 *   6) 0x0C를 받으면 측거를 멈추고 0x03을 보낸다.
 */

/** 보드 탭 화면에 보여 줄 상태 */
data class BoardUi(
    val running: Boolean = false,          // 보드 역할이 켜져 있는지
    val advertising: String = "꺼짐",      // 광고 상태
    val connected: String? = null,         // 연결된 폰의 BLE 주소
    val subscribed: Boolean = false,       // 폰이 TX 알림을 구독했는지
    val lastRx: String = "-",              // 마지막으로 받은 바이트(16진수)
    val phoneCfg: String = "-",            // 해석한 PhoneCfg
    val useRequestedChannel: Boolean = true, // 폰 B가 보낸 채널/프리앰블을 쓸지
    val error: String? = null,
)

/**
 * 폰 A: 보드(NearbyDemo) 흉내. NUS GATT 서버를 열고 서비스 UUID를 광고한다.
 * 폰 B가 0xA5를 쓰면 0x01+DevCfg를, 0x0B+PhoneCfg를 쓰면 컨트롤러 측거를 시작하고 0x02를 보낸다.
 *
 * @SuppressLint("MissingPermission"): 블루투스 API를 부를 때마다 "권한 확인했냐"는 경고가 뜨는데,
 * 이 앱은 시작할 때 권한을 한꺼번에 받으므로 경고를 끈다. 권한이 없으면 SecurityException이 나고 catch로 잡는다.
 */
@SuppressLint("MissingPermission")
class BoardEmulator(
    private val context: Context,
    private val scope: CoroutineScope,
    val ranger: UwbRanger,   // 이 보드가 쓸 측거기 (AppController의 rangerA)
) {
    private val tag = "보드A"
    private val _ui = MutableStateFlow(BoardUi())
    val ui: StateFlow<BoardUi> = _ui.asStateFlow()

    private val btManager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    private var server: BluetoothGattServer? = null          // GATT 서버 (보드의 BLE 창구)
    private var txChar: BluetoothGattCharacteristic? = null  // 알림 보낼 TX 특성 (자주 쓰므로 들고 있음)
    private var advertiser: BluetoothLeAdvertiser? = null
    private var device: BluetoothDevice? = null              // 연결된 폰
    private var advertisingWithName = true                   // 광고에 기기 이름을 넣었는지 (로그용)

    fun setUseRequestedChannel(v: Boolean) = _ui.update { it.copy(useRequestedChannel = v) }

    /** "보드 역할 시작" 버튼. GATT 서버를 열고 광고를 시작한다. */
    fun start() {
        val adapter = btManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            fail("블루투스가 꺼져 있습니다")
            return
        }
        try {
            openServer()                      // 순서 중요: 서버를 먼저 열고
            startAdvertising(withName = true) // 그다음 광고 (연결이 와도 받을 준비가 되어 있게)
            _ui.update { it.copy(running = true, error = null) }
        } catch (e: SecurityException) {
            fail("권한 없음: ${e.message}")
        } catch (e: Exception) {
            fail("시작 실패: $e")
        }
    }

    /** "보드 역할 중지" 버튼. 광고·서버·측거를 모두 정리한다. */
    fun stop() {
        // 정리 단계에서 나는 예외는 무시한다 (이미 꺼져 있을 수 있음). catch (_: Exception) = 변수 없이 잡기.
        try { advertiser?.stopAdvertising(advCallback) } catch (_: Exception) { }
        advertiser = null
        try { server?.close() } catch (_: Exception) { }
        server = null
        txChar = null
        device = null
        ranger.stop()
        // 상태를 초기화하되, 사용자가 고른 스위치 값(useRequestedChannel)은 유지한다.
        _ui.update { BoardUi(useRequestedChannel = it.useRequestedChannel) }
        AppLog.i(tag, "보드 역할 중지")
    }

    /**
     * GATT 서버를 열고 NUS 서비스를 등록한다.
     * 구조:  NUS 서비스
     *          ├─ RX 특성 (쓰기 가능)        ← 폰이 명령을 쓰는 곳
     *          └─ TX 특성 (알림 가능)        → 보드가 응답을 알리는 곳
     *                └─ CCCD 디스크립터      ← 폰이 "알림 켜줘"라고 쓰는 곳
     */
    private fun openServer() {
        val mgr = btManager ?: throw IllegalStateException("BluetoothManager 없음")
        // serverCallback: 연결·쓰기 요청 등 서버 이벤트를 받을 객체 (아래 정의)
        val s = mgr.openGattServer(context, serverCallback) ?: throw IllegalStateException("openGattServer 실패(null)")
        val service = BluetoothGattService(Nus.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        // RX: 쓰기(응답 있음) + 쓰기(응답 없음) 둘 다 허용. 클라이언트가 어느 방식으로 써도 받는다.
        val rx = BluetoothGattCharacteristic(
            Nus.RX,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE,
        )
        // TX: 알림(notify) 전용. 서버가 값이 바뀔 때마다 구독한 클라이언트에게 밀어 준다.
        val tx = BluetoothGattCharacteristic(
            Nus.TX,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        // 알림을 쓰려면 CCCD 디스크립터가 반드시 있어야 한다. 없으면 클라이언트가 구독할 수 없다.
        tx.addDescriptor(
            BluetoothGattDescriptor(
                Nus.CCCD,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            ),
        )
        service.addCharacteristic(rx)
        service.addCharacteristic(tx)
        if (!s.addService(service)) throw IllegalStateException("addService 실패")
        server = s
        txChar = tx
        AppLog.i(tag, "GATT 서버 열림, NUS 서비스 등록")
    }

    /**
     * BLE 광고 시작. 광고 = 주변에 "나 여기 있어, 이런 서비스 있어"라고 주기적으로 방송하는 것.
     * 광고 패킷은 31바이트밖에 안 된다. 128비트 UUID(16B)를 넣으면 공간이 거의 없어서,
     * 기기 이름은 광고 본문이 아니라 scanResponse(스캐너가 추가로 물어볼 때 주는 두 번째 패킷)에 넣는다.
     */
    private fun startAdvertising(withName: Boolean) {
        val adv = btManager?.adapter?.bluetoothLeAdvertiser
            ?: throw IllegalStateException("BLE 광고기 없음 (bluetoothLeAdvertiser=null)")
        advertiser = adv
        advertisingWithName = withName
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)  // 가장 자주 광고 (빨리 찾힘, 전력↑)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)      // 가장 세게
            .setConnectable(true)   // 연결 가능한 광고. false면 방송만 하고 연결은 못 받는다
            .setTimeout(0)          // 0 = 멈출 때까지 계속 광고
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(Nus.SERVICE))   // 폰 B가 이 UUID로 스캔 필터를 건다
            .build()
        val scanResponse = if (withName) AdvertiseData.Builder().setIncludeDeviceName(true).build() else null
        // 결과는 advCallback으로 비동기로 온다 (성공/실패).
        adv.startAdvertising(settings, data, scanResponse, advCallback)
        _ui.update { it.copy(advertising = "시작 요청") }
    }

    /** 광고 시작 결과를 받는 콜백 */
    private val advCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            AppLog.i(tag, "BLE 광고 시작 (NUS 서비스 UUID${if (advertisingWithName) " + 기기 이름" else ""})")
            _ui.update { it.copy(advertising = "광고 중") }
        }

        override fun onStartFailure(errorCode: Int) {
            // 폰 이름이 길면 scanResponse도 31바이트를 넘을 수 있다 → 이름 없이 다시 시도.
            if (errorCode == AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE && advertisingWithName) {
                AppLog.i(tag, "광고 데이터 초과, 기기 이름 없이 재시도")
                try {
                    startAdvertising(withName = false)
                } catch (e: Exception) {
                    fail("광고 재시도 실패: $e")
                }
                return
            }
            fail("BLE 광고 실패 code=$errorCode (${advError(errorCode)})")
            _ui.update { it.copy(advertising = "실패") }
        }
    }

    /**
     * GATT 서버 이벤트 콜백. 클라이언트(폰 B)가 무엇을 할 때마다 여기 함수가 불린다.
     * 주의: 이 콜백들은 메인 스레드가 아닌 블루투스 스레드에서 불린다.
     * 그래서 오래 걸리는 UWB 작업은 scope.launch로 코루틴에 넘긴다(handleMessage).
     */
    private val serverCallback = object : BluetoothGattServerCallback() {
        /** 연결·끊김 */
        override fun onConnectionStateChange(dev: BluetoothDevice, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    device = dev
                    AppLog.i(tag, "폰 연결됨 ${dev.address} status=$status")
                    _ui.update { it.copy(connected = dev.address, subscribed = false) }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    AppLog.i(tag, "폰 연결 끊김 ${dev.address} status=$status")
                    if (device?.address == dev.address) device = null
                    _ui.update { it.copy(connected = null, subscribed = false) }
                    ranger.stop()   // BLE가 끊기면 측거도 멈춘다 (실제 보드도 같은 동작)
                }
            }
        }

        /**
         * 클라이언트가 특성에 값을 썼을 때 (= 폰 B가 RX에 명령을 보냈을 때).
         * responseNeeded가 true면(WRITE_TYPE_DEFAULT) 반드시 sendResponse로 "받았어"를 돌려줘야 한다.
         * 안 보내면 클라이언트 쪽 onCharacteristicWrite가 오지 않아 다음 쓰기를 못 하고 멈춘다.
         */
        override fun onCharacteristicWriteRequest(
            dev: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            if (responseNeeded) server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            val v = value ?: return
            if (characteristic.uuid == Nus.RX && v.isNotEmpty()) handleMessage(dev, v)
        }

        /** 클라이언트가 디스크립터에 썼을 때 (= CCCD에 "알림 켜기/끄기"를 썼을 때) */
        override fun onDescriptorWriteRequest(
            dev: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            if (responseNeeded) server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            if (descriptor.uuid == Nus.CCCD) {
                // ENABLE_NOTIFICATION_VALUE = [0x01, 0x00]. 이 값이면 알림 구독 켜짐.
                val on = value != null && value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                AppLog.i(tag, "알림 구독 ${if (on) "켜짐" else "꺼짐"} (${dev.address})")
                _ui.update { it.copy(subscribed = on) }
            }
        }

        /** 클라이언트가 CCCD 현재 값을 읽을 때. 구독 상태를 돌려준다. */
        override fun onDescriptorReadRequest(dev: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            val v = if (_ui.value.subscribed) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, v)
        }

        /** 알림 한 건 전송이 끝났을 때. 실패만 기록한다. */
        override fun onNotificationSent(dev: BluetoothDevice, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) AppLog.e(tag, "알림 전송 실패 status=$status")
        }

        /** MTU(한 번에 보낼 수 있는 최대 바이트 수)가 협상되었을 때. 기본 23B(실제 데이터 20B). */
        override fun onMtuChanged(dev: BluetoothDevice, mtu: Int) {
            AppLog.i(tag, "MTU=$mtu")
        }
    }

    /**
     * 폰 B가 RX에 쓴 명령을 해석해서 처리한다. 첫 바이트가 명령 코드다(NusProtocol.kt 참고).
     * UWB 세션을 여는 일은 suspend 함수라 scope.launch로 코루틴에서 처리한다.
     */
    private fun handleMessage(dev: BluetoothDevice, v: ByteArray) {
        AppLog.i(tag, "수신 ${v.hex(" ")}")
        _ui.update { it.copy(lastRx = v.hex(" ")) }
        when (v[0]) {
            // ---- 0xA5: 초기화 요청 → 컨트롤러 세션 열고 내 정보(DevCfg) 보내기 ----
            Nus.MSG_INIT_ANDROID -> scope.launch {
                try {
                    val s = ranger.openController()   // 여기서 이 폰(=보드)의 UWB 주소가 정해진다
                    // 진짜 보드가 보내는 값을 흉내 낸 DevCfg. 중요한 건 mac(내 UWB 주소) 하나다.
                    val cfg = UwbDevCfg(
                        specMajor = 0x0100, specMinor = 0,
                        chipId = byteArrayOf(0x01, 0x50), chipFw = byteArrayOf(0x00, 0x01),
                        mwVersion = byteArrayOf(0x00, 0x00, 0x01),
                        // shl = 왼쪽 비트 이동. 1 shl n = n번째 비트만 1. "유니캐스트 DS-TWR 지원" 표시.
                        profileIds = 1 shl RangingParameters.CONFIG_UNICAST_DS_TWR,
                        roles = 0x03,   // 컨트롤러·컨트롤리 둘 다 가능
                        mac = s.localAddress.address,
                    )
                    // 응답 = 0x01 + DevCfg 18바이트. 배열 + 배열 = 이어붙이기.
                    notify(dev, byteArrayOf(Nus.RSP_INITIALIZED_DATA) + cfg.encode())
                    AppLog.i(tag, "DevCfg 전송: $cfg")
                } catch (e: Exception) {
                    fail("초기화 실패: ${e::class.simpleName}: ${e.message}")
                }
            }

            // ---- 0x0B + PhoneCfg: 폰이 정한 세션 값으로 측거 시작 ----
            Nus.MSG_CONFIGURE_AND_START -> scope.launch {
                try {
                    // copyOfRange(1, size) = 첫 바이트(명령 코드)를 빼고 나머지 14바이트만
                    val cfg = UwbPhoneCfg.decode(v.copyOfRange(1, v.size))
                    _ui.update { it.copy(phoneCfg = cfg.toString()) }
                    AppLog.i(tag, "PhoneCfg 수신: $cfg")
                    // 0xA5 때 연 컨트롤러 스코프를 그대로 쓴다. (새로 열면 주소가 바뀌어 폰이 알던 주소와 달라진다)
                    // 혹시 없으면(?:) 그때 연다.
                    val s = ranger.controllerScope() ?: ranger.openController()
                    // 스위치에 따라 폰 B가 요청한 채널/프리앰블을 쓰거나, 이 폰의 기본값을 쓴다.
                    val ch = if (_ui.value.useRequestedChannel) UwbComplexChannel(cfg.channel, cfg.preamble)
                    else s.uwbComplexChannel
                    // 폰 B와 같은 세션 ID·키·채널, 그리고 상대 = 폰 B의 UWB 주소(cfg.mac)
                    val params = RangingParameters(
                        RangingParameters.CONFIG_UNICAST_DS_TWR,
                        cfg.sessionId,
                        0,
                        Nus.SESSION_KEY,
                        null,
                        ch,
                        listOf(UwbDevice(UwbAddress(cfg.mac))),
                        RangingParameters.RANGING_UPDATE_RATE_FREQUENT,
                    )
                    ranger.start(params)
                    notify(dev, byteArrayOf(Nus.RSP_UWB_DID_START))   // "시작했어"
                } catch (e: Exception) {
                    fail("시작 실패: ${e::class.simpleName}: ${e.message}")
                }
            }

            // ---- 0x0C: 측거 중지 ----
            Nus.MSG_STOP -> {
                ranger.stop()
                notify(dev, byteArrayOf(Nus.RSP_UWB_DID_STOP))   // "멈췄어"
            }

            // "%02X" = 2자리 16진수
            else -> AppLog.e(tag, "알 수 없는 메시지 0x${"%02X".format(v[0])}")
        }
    }

    /**
     * TX 특성으로 폰 B에게 알림(notify)을 보낸다.
     * Android 13(API 33)부터 API가 바뀌었다:
     *   - 33 이상: 값을 인자로 바로 넘긴다 (새 방식)
     *   - 33 미만: 특성 객체에 value를 넣고 보낸다 (옛 방식, 지금은 deprecated)
     * minSdk가 31이라 두 방식을 모두 처리한다.
     * 세 번째 인자 false = notify(확인 응답 없음). true면 indicate(확인 응답 있음).
     */
    private fun notify(dev: BluetoothDevice, bytes: ByteArray) {
        val s = server ?: return
        val tx = txChar ?: return
        AppLog.i(tag, "알림 전송 ${bytes.hex(" ")}")
        if (Build.VERSION.SDK_INT >= 33) {
            val r = s.notifyCharacteristicChanged(dev, tx, false, bytes)
            if (r != BluetoothStatusCodes.SUCCESS) AppLog.e(tag, "notifyCharacteristicChanged 실패 code=$r")
        } else {
            if (!notifyLegacy(s, dev, tx, bytes)) AppLog.e(tag, "notifyCharacteristicChanged 실패")
        }
    }

    /** Android 12 이하용 옛 방식. deprecated 경고를 이 함수에만 가둬 둔다. */
    @Suppress("DEPRECATION")
    private fun notifyLegacy(s: BluetoothGattServer, dev: BluetoothDevice, tx: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
        tx.value = bytes
        return s.notifyCharacteristicChanged(dev, tx, false)
    }

    private fun fail(msg: String) {
        AppLog.e(tag, msg)
        _ui.update { it.copy(error = msg) }
    }

    /** 광고 실패 코드 → 이름. TOO_MANY_ADVERTISERS면 다른 앱이 광고 슬롯을 다 쓰고 있는 것. */
    private fun advError(code: Int) = when (code) {
        AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "DATA_TOO_LARGE"
        AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "TOO_MANY_ADVERTISERS"
        AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "ALREADY_STARTED"
        AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "INTERNAL_ERROR"
        AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "FEATURE_UNSUPPORTED"
        else -> "?"
    }
}
