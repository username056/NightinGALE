package com.nightingale.uwbtest

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import androidx.core.uwb.RangingParameters
import androidx.core.uwb.UwbAddress
import androidx.core.uwb.UwbComplexChannel
import androidx.core.uwb.UwbDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

/*
 * ============================================================================
 * PhoneClient.kt — 폰 B = 간호사 폰. 실제 팀 앱(staff-app)으로 옮겨 갈 핵심 코드
 * ============================================================================
 *
 * 전체 흐름 (각 단계가 끝나면 콜백이 불리고, 그 콜백이 다음 단계를 시작한다)
 *
 *   startScan()                     BLE 스캔 시작
 *     └ scanCallback.onScanResult   보드 발견 → 화면 목록에 추가
 *   connect(주소)                   사용자가 "연결" 누름 → connectGatt
 *     └ onConnectionStateChange     연결됨 → discoverServices()
 *       └ onServicesDiscovered      NUS 서비스·RX·TX 찾음 → CCCD에 "알림 켜기" 쓰기
 *         └ onDescriptorWrite       구독 완료 → RX에 0xA5 쓰기
 *           └ onCharacteristicChanged / onNotify(0x01+DevCfg)
 *                                   보드 주소 받음 → 컨트롤리 세션 열기 → RX에 0x0B+PhoneCfg 쓰기
 *             └ onCharacteristicWrite(0x0B 완료)
 *                                   0.1초 뒤 UWB 측거 시작 → 거리 결과가 UwbRanger로 들어옴
 *
 * BLE API는 "한 번에 하나의 작업만" 처리한다. 쓰기 결과가 오기 전에 다른 쓰기를 하면 실패한다.
 * 그래서 이 코드는 항상 이전 단계의 콜백 안에서 다음 단계를 시작한다(체인 방식).
 */

/** 스캔으로 찾은 기기 한 줄. 화면 목록에 쓴다. */
data class FoundDevice(
    val address: String,   // BLE MAC 주소 (예: AA:BB:CC:DD:EE:01). UWB 주소와는 다른 값이다
    val name: String?,     // 광고에 이름이 없으면 null
    val rssi: Int,         // 수신 신호 세기(dBm). 0에 가까울수록 가깝다 (예: -45는 가깝고 -90은 멀다)
    val nus: Boolean,      // 광고에 NUS 서비스 UUID가 있는지 = 우리 보드일 가능성
)

/** 폰 탭 화면에 보여 줄 상태 */
data class PhoneUi(
    val scanning: Boolean = false,
    val scanAll: Boolean = false,              // true면 필터 없이 모든 BLE 기기 표시
    val devices: List<FoundDevice> = emptyList(),  // 화면에 보여 줄 기기 (최대 MAX_SHOWN개)
    val totalFound: Int = 0,                       // 실제로 발견한 기기 전체 수
    val connected: String? = null,             // 연결된 보드의 BLE 주소
    val step: String = "대기",                 // 지금 어느 단계인지 (화면 표시용)
    val devCfg: String = "-",                  // 보드에게 받은 DevCfg
    val channel: String = "9",                 // 입력칸 값이라 String. 보낼 때 Int로 바꾼다
    val preamble: String = "10",
    val reversePeerAddress: Boolean = false,   // 상대 주소 바이트 순서 뒤집기 실험 스위치
    val error: String? = null,
)

/**
 * 폰 B: 간호사 폰 역할. 실제 앱에 들어갈 흐름과 같다.
 * 스캔 → GATT 연결 → TX 알림 구독 → 0xA5 → DevCfg 수신 → 컨트롤리 세션 준비 → 0x0B+PhoneCfg → 측거.
 */
@SuppressLint("MissingPermission")
class PhoneClient(
    private val context: Context,
    private val scope: CoroutineScope,
    val ranger: UwbRanger,   // 이 폰이 쓸 측거기 (AppController의 rangerB)
) {
    private val tag = "폰B"
    private val _ui = MutableStateFlow(PhoneUi())
    val ui: StateFlow<PhoneUi> = _ui.asStateFlow()

    private val btManager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    // 스캔 결과 보관. LinkedHashMap = 넣은 순서를 기억하는 Map. 키 = BLE 주소라 같은 기기는 한 줄만 남는다.
    private val found = LinkedHashMap<String, ScanResult>()
    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null                 // 연결된 보드와의 통로
    private var rx: BluetoothGattCharacteristic? = null     // 보드에 쓸 특성
    private var tx: BluetoothGattCharacteristic? = null     // 보드가 알려주는 특성
    private var lastWritten: Byte? = null                   // 마지막에 쓴 명령 코드 (쓰기 완료 콜백에서 구분용)
    private var pendingParams: RangingParameters? = null    // 0x0B 쓰기가 끝나면 시작할 측거 설정

    /*
     * 스캔 목록 갱신 조절용.
     * 스캔 결과는 기기마다 1초에 여러 번, 사람 많은 곳에서는 전체로 1초에 수백 번 들어온다.
     * 들어올 때마다 목록을 다시 만들고 화면을 다시 그리면 앱이 멈춘 것처럼 버벅인다.
     * 그래서 결과는 found에 계속 모으되, 화면 갱신은 5초에 한 번만 한다 (UI_INTERVAL_MS).
     * 스캔을 시작하고 처음 발견된 기기는 바로 보여 주고, 그 뒤로 5초마다 목록을 새로 그린다.
     */
    private var lastPublishMs = 0L      // 마지막으로 화면 목록을 갱신한 시각
    private var publishJob: Job? = null // 예약된 화면 갱신 작업 (이미 예약되어 있으면 또 예약하지 않는다)

    // 화면 입력값 반영용 setter들
    fun setScanAll(v: Boolean) = _ui.update { it.copy(scanAll = v) }
    fun setChannel(v: String) = _ui.update { it.copy(channel = v) }
    fun setPreamble(v: String) = _ui.update { it.copy(preamble = v) }
    fun setReversePeerAddress(v: Boolean) = _ui.update { it.copy(reversePeerAddress = v) }

    // ---------------- 스캔 ----------------

    /** "스캔 시작" 버튼. 주변의 보드를 찾는다. */
    fun startScan() {
        val adapter = btManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            fail("블루투스가 꺼져 있습니다")
            return
        }
        val sc = adapter.bluetoothLeScanner
        if (sc == null) {
            fail("BLE 스캐너 없음")
            return
        }
        // 스캔 콜백(다른 스레드)과 동시에 건드릴 수 있어서 synchronized로 잠근다.
        synchronized(found) { found.clear() }
        publishJob?.cancel()   // 이전 스캔에서 예약된 화면 갱신이 남아 있으면 취소
        lastPublishMs = 0L     // 새 스캔의 첫 결과는 5초 기다리지 않고 바로 보여 준다
        _ui.update { it.copy(devices = emptyList(), totalFound = 0, error = null) }
        /*
         * 스캔 필터: 이 중 하나라도 맞는 기기만 결과로 받는다 (OR 조건).
         *   - NUS 서비스 UUID를 광고하는 기기
         *   - 이름이 TS_DCU040 등 보드 이름인 기기
         * 필터를 걸면 결과가 깔끔하고, 화면이 꺼졌을 때도 스캔이 유지되는 장점이 있다.
         * scanAll 스위치를 켜면 null(필터 없음) → 주변 모든 BLE 기기가 보인다 (디버깅용).
         */
        val filters: List<ScanFilter>? = if (_ui.value.scanAll) null else {
            listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(Nus.SERVICE)).build()) +
                Nus.BOARD_NAMES.map { ScanFilter.Builder().setDeviceName(it).build() }
        }
        // LOW_LATENCY = 가장 빠르게 찾는 모드 (전력 소모 큼). 화면을 보며 시험하는 용도라 이걸 쓴다.
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            sc.startScan(filters, settings, scanCallback)
            scanner = sc
            _ui.update { it.copy(scanning = true) }
            AppLog.i(tag, "스캔 시작 (${if (filters == null) "필터 없음" else "NUS 서비스 UUID 또는 보드 이름"})")
        } catch (e: SecurityException) {
            fail("권한 없음: ${e.message}")
        }
    }

    /** 스캔 중지. 스캔은 배터리를 많이 쓰고, 연결 중에 스캔하면 연결이 불안정해질 수 있어서 연결 전에 끈다. */
    fun stopScan() {
        try { scanner?.stopScan(scanCallback) } catch (_: Exception) { }
        if (scanner != null) AppLog.i(tag, "스캔 중지")
        scanner = null
        _ui.update { it.copy(scanning = false) }
    }

    /** 스캔 결과를 받는 콜백. 같은 기기가 광고할 때마다 여러 번 불린다. */
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = add(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { add(it) }
        override fun onScanFailed(errorCode: Int) {
            fail("스캔 실패 code=$errorCode (${scanError(errorCode)})")
            _ui.update { it.copy(scanning = false) }
        }
    }

    /** 스캔 결과 하나를 모아 두고, 화면 갱신을 예약한다 */
    private fun add(r: ScanResult) {
        val addr = r.device.address
        // 처음 본 기기인지 확인하면서 최신 결과로 덮어쓴다 (RSSI가 계속 바뀌므로).
        val isNew = synchronized(found) {
            val n = !found.containsKey(addr)
            found[addr] = r
            n
        }
        // "필터 없이 보기"일 때 모든 기기를 로그에 남기면 로그 창도 넘친다. 그때는 NUS 기기만 남긴다.
        if (isNew && (r.hasNus() || !_ui.value.scanAll)) {
            AppLog.i(tag, "발견 $addr name=${r.nameOf()} rssi=${r.rssi} nus=${r.hasNus()}")
        }
        schedulePublish()
    }

    /**
     * 화면 목록 갱신을 최대 5초에 한 번으로 줄인다 (쓰로틀링).
     * 이미 예약된 갱신이 있으면 아무것도 안 한다 → 그 예약이 실행될 때 그동안 모인 결과가 한꺼번에 반영된다.
     */
    private fun schedulePublish() {
        if (publishJob?.isActive == true) return
        // 마지막 갱신 후 5초가 안 지났으면 남은 시간만큼 기다렸다가 갱신한다.
        val wait = (lastPublishMs + UI_INTERVAL_MS - System.currentTimeMillis()).coerceAtLeast(0L)
        publishJob = scope.launch {
            if (wait > 0) delay(wait)
            publishDevices()
        }
    }

    /**
     * 모아 둔 결과로 화면 목록을 만든다.
     * 정렬: NUS 기기(우리 보드일 가능성)를 맨 위에, 그다음 신호가 센(가까운) 순서.
     * 화면에는 MAX_SHOWN개까지만 보여 준다. 수백 개를 모두 그리면 화면이 버티지 못한다.
     */
    private fun publishDevices() {
        lastPublishMs = System.currentTimeMillis()
        val all = synchronized(found) {
            found.values.map { FoundDevice(it.device.address, it.nameOf(), it.rssi, it.hasNus()) }
        }
        val shown = all
            .sortedWith(compareByDescending<FoundDevice> { it.nus }.thenByDescending { it.rssi })
            .take(MAX_SHOWN)
        _ui.update { it.copy(devices = shown, totalFound = all.size) }
    }

    // 광고 패킷의 이름을 먼저 보고, 없으면 기기 객체의 이름(캐시)을 본다.
    private fun ScanResult.nameOf(): String? = scanRecord?.deviceName ?: runCatching { device.name }.getOrNull()
    // 광고 패킷 안 서비스 UUID 목록에 NUS가 있는지
    private fun ScanResult.hasNus(): Boolean = scanRecord?.serviceUuids?.any { it.uuid == Nus.SERVICE } == true

    // ---------------- 연결과 규격 흐름 ----------------

    /** 목록에서 "연결" 버튼. 여기서부터 BLE 체인이 시작된다. */
    fun connect(address: String) {
        stopScan()
        // 스캔 결과에서 기기 객체를 꺼내고, 없으면 주소로 직접 만든다.
        // run { ...; return } = 둘 다 없으면 실패 처리 후 함수 종료.
        val dev: BluetoothDevice = synchronized(found) { found[address]?.device }
            ?: btManager?.adapter?.getRemoteDevice(address)
            ?: run { fail("기기를 찾을 수 없습니다: $address"); return }
        disconnectInternal()   // 이전 연결 정리
        pendingParams = null
        AppLog.i(tag, "BLE 연결 시도 $address")
        _ui.update { it.copy(step = "BLE 연결 중", error = null, devCfg = "-") }
        try {
            /*
             * connectGatt(context, autoConnect, callback, transport)
             *   autoConnect=false: 지금 바로 연결 시도 (true면 기기가 나타날 때까지 느긋하게 기다림)
             *   TRANSPORT_LE: BLE로 연결 (클래식 블루투스가 아니라)
             * 결과는 gattCallback.onConnectionStateChange로 온다.
             */
            gatt = dev.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            fail("권한 없음: ${e.message}")
        }
    }

    /** 0x0C를 보내고 측거를 멈춘 뒤 연결을 끊는다 */
    fun stopAndDisconnect() {
        if (gatt != null && rx != null) write(byteArrayOf(Nus.MSG_STOP))
        ranger.stop()
        scope.launch {
            // 0x0C가 보드에 도착할 시간을 조금 준 뒤 끊는다. 바로 끊으면 쓰기가 전송되기 전에 연결이 사라질 수 있다.
            delay(300)
            disconnectInternal()
            _ui.update { it.copy(step = "대기", connected = null) }
        }
    }

    /** BLE 연결 정리. close()까지 해야 안드로이드 내부 자원(GATT 클라이언트 슬롯)이 반환된다. */
    private fun disconnectInternal() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) { }
        gatt = null
        rx = null
        tx = null
    }

    /**
     * GATT 클라이언트 이벤트 콜백. BLE 체인의 각 단계가 여기서 이어진다.
     * 이 콜백들도 블루투스 스레드에서 불린다.
     */
    private val gattCallback = object : BluetoothGattCallback() {
        /** 연결 상태 변화 → 연결되면 서비스 탐색 시작 */
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    AppLog.i(tag, "BLE 연결됨 ${g.device.address} status=$status, 서비스 탐색")
                    _ui.update { it.copy(connected = g.device.address, step = "서비스 탐색 중") }
                    // 연결만으로는 상대에게 어떤 서비스가 있는지 모른다. 탐색해야 RX·TX 특성 객체를 얻는다.
                    g.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    // status 133(GATT_ERROR)은 안드로이드에서 흔한 연결 실패 코드. 다시 시도하면 되는 경우가 많다.
                    AppLog.i(tag, "BLE 끊김 status=$status")
                    ranger.stop()
                    try { g.close() } catch (_: Exception) { }
                    // === : 같은 객체인지 비교. 새로 연결한 gatt가 아니라 이 끊긴 gatt일 때만 비운다.
                    if (gatt === g) {
                        gatt = null
                        rx = null
                        tx = null
                    }
                    _ui.update { it.copy(connected = null, step = "끊김 (status=$status)") }
                }
            }
        }

        /** 서비스 탐색 완료 → NUS·RX·TX 확인 → 알림 구독 신청 */
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("서비스 탐색 실패 status=$status")
                return
            }
            val svc = g.getService(Nus.SERVICE)
            if (svc == null) {
                // 우리 보드가 아닌 기기에 연결했을 때. 어떤 서비스가 있는지 로그로 남긴다.
                fail("NUS 서비스 없음. 서비스 목록: ${g.services.joinToString { it.uuid.toString() }}")
                return
            }
            val r = svc.getCharacteristic(Nus.RX)
            val t = svc.getCharacteristic(Nus.TX)
            if (r == null || t == null) {
                fail("NUS 특성 없음 rx=${r != null} tx=${t != null}")
                return
            }
            rx = r
            tx = t
            AppLog.i(tag, "NUS 서비스 발견, 알림 구독")
            _ui.update { it.copy(step = "알림 구독 중") }
            /*
             * 알림 구독은 두 단계가 모두 필요하다.
             *   1) setCharacteristicNotification: 내 폰(안드로이드)에게 "이 특성 알림을 받으면 콜백으로 줘"
             *   2) CCCD에 ENABLE 값 쓰기:        상대(보드)에게 "이제 알림 보내도 돼"
             * 1)만 하고 2)를 빼먹으면 보드가 알림을 안 보내서 아무것도 안 온다 (자주 하는 실수).
             */
            if (!g.setCharacteristicNotification(t, true)) {
                fail("setCharacteristicNotification 실패")
                return
            }
            val cccd = t.getDescriptor(Nus.CCCD)
            if (cccd == null) {
                fail("CCCD 디스크립터 없음")
                return
            }
            // 결과는 onDescriptorWrite로 온다.
            if (Build.VERSION.SDK_INT >= 33) {
                val code = g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                if (code != BluetoothStatusCodes.SUCCESS) fail("writeDescriptor 실패 code=$code")
            } else {
                if (!writeDescriptorLegacy(g, cccd)) fail("writeDescriptor 실패")
            }
        }

        /** CCCD 쓰기 완료 = 구독 완료 → 첫 명령 0xA5 전송 */
        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid != Nus.CCCD) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("알림 구독 실패 status=$status")
                return
            }
            AppLog.i(tag, "알림 구독 완료, 초기화 요청(0xA5) 전송")
            _ui.update { it.copy(step = "초기화 요청(0xA5) 전송") }
            // 구독이 끝난 "뒤에" 보내야 보드의 0x01 응답을 놓치지 않는다.
            write(byteArrayOf(Nus.MSG_INIT_ANDROID))
        }

        /** RX 쓰기 완료. 0x0B였다면 이제 UWB 측거를 시작한다. */
        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            val w = lastWritten
            AppLog.i(tag, "쓰기 완료 0x${"%02X".format(w ?: 0)} status=$status")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("쓰기 실패 status=$status")
                return
            }
            if (w == Nus.MSG_CONFIGURE_AND_START) {
                val p = pendingParams ?: return
                pendingParams = null   // 한 번만 시작하도록 비운다
                scope.launch {
                    // 보드가 PhoneCfg를 받아 컨트롤러 세션을 시작할 시간을 조금 준다.
                    // 컨트롤리가 컨트롤러보다 너무 늦거나 빨라도 대부분 맞춰지지만, 약간의 여유를 둔다.
                    delay(100)
                    ranger.start(p)
                    _ui.update { it.copy(step = "측거 중 (컨트롤리)") }
                }
            }
        }

        // Android 13(API 33) 이상: 알림 값이 인자로 바로 온다.
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            onNotify(value)
        }

        // Android 12(API 31~32): 값을 특성 객체에서 꺼내야 한다 (옛 방식).
        // 33 이상에서는 위 함수와 이 함수가 둘 다 불릴 수 있어서, 버전 조건으로 중복 처리를 막는다.
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) legacyValue(characteristic)?.let { onNotify(it) }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            AppLog.i(tag, "MTU=$mtu status=$status")
        }
    }

    /** 보드가 TX로 알려준 메시지 처리. 첫 바이트가 응답 코드다. */
    private fun onNotify(v: ByteArray) {
        if (v.isEmpty()) return
        AppLog.i(tag, "알림 수신 ${v.hex(" ")}")
        when (v[0]) {
            // ---- 0x01 + DevCfg: 보드 주소를 받았다 → 컨트롤리 세션 열고 PhoneCfg 보내기 ----
            Nus.RSP_INITIALIZED_DATA -> scope.launch {
                try {
                    val cfg = UwbDevCfg.decode(v.copyOfRange(1, v.size))
                    AppLog.i(tag, "DevCfg: $cfg")
                    _ui.update { it.copy(devCfg = cfg.toString(), step = "UWB 컨트롤리 세션 준비") }
                    // 여기서 이 폰의 UWB 주소가 정해진다. 이 스코프로 나중에 측거해야 주소가 일치한다.
                    val s = ranger.openControlee()
                    // 입력칸 값. 숫자가 아니면 기본값(채널 9, 프리앰블 10).
                    val ch = _ui.value.channel.trim().toIntOrNull() ?: 9
                    val pre = _ui.value.preamble.trim().toIntOrNull() ?: 10
                    // 세션 ID는 매번 무작위로 정한다 (Truesense 데모 앱도 같은 방식).
                    val sessionId = Random.nextInt()
                    // 상대 주소 = 보드가 보낸 UWB 주소. 바이트 순서 문제를 실험하려고 뒤집기 옵션을 둔다.
                    val peerMac = if (_ui.value.reversePeerAddress) cfg.mac.reversedArray() else cfg.mac
                    // 보드에 보낼 내 정보
                    val phoneCfg = UwbPhoneCfg(
                        specMajor = 0x0100, specMinor = 0, sessionId = sessionId,
                        preamble = pre, channel = ch,
                        profileId = RangingParameters.CONFIG_UNICAST_DS_TWR,
                        role = 0x01,                    // 폰 = 컨트롤리
                        mac = s.localAddress.address,   // 내 UWB 주소
                    )
                    // 내가 쓸 측거 설정. 보드에 보낸 값과 세션 ID·채널·프리앰블·키가 같아야 한다.
                    // 바로 시작하지 않고 보관했다가, 0x0B 쓰기가 끝난 뒤(onCharacteristicWrite) 시작한다.
                    pendingParams = RangingParameters(
                        RangingParameters.CONFIG_UNICAST_DS_TWR,
                        sessionId,
                        0,
                        Nus.SESSION_KEY,
                        null,
                        UwbComplexChannel(ch, pre),
                        listOf(UwbDevice(UwbAddress(peerMac))),
                        RangingParameters.RANGING_UPDATE_RATE_FREQUENT,
                    )
                    AppLog.i(tag, "PhoneCfg 전송: $phoneCfg")
                    _ui.update { it.copy(step = "설정+시작(0x0B) 전송") }
                    write(byteArrayOf(Nus.MSG_CONFIGURE_AND_START) + phoneCfg.encode())
                } catch (e: Exception) {
                    fail("초기화 처리 실패: ${e::class.simpleName}: ${e.message}")
                }
            }

            Nus.RSP_UWB_DID_START -> AppLog.i(tag, "상대: UWB 세션 시작됨 (0x02)")
            Nus.RSP_UWB_DID_STOP -> AppLog.i(tag, "상대: UWB 세션 중지됨 (0x03)")
            else -> AppLog.i(tag, "기타 알림 0x${"%02X".format(v[0])}")
        }
    }

    /**
     * RX 특성에 바이트를 쓴다 (폰 → 보드 명령 전송).
     * WRITE_TYPE_DEFAULT = 응답 있는 쓰기. 보드가 "받았어"를 돌려줘야 onCharacteristicWrite가 온다.
     * 그 콜백을 받아야 다음 단계(측거 시작)로 넘어갈 수 있어서 이 방식을 쓴다.
     */
    private fun write(bytes: ByteArray) {
        val g = gatt
        val r = rx
        if (g == null || r == null) {
            fail("연결이 없어 쓸 수 없습니다")
            return
        }
        lastWritten = bytes[0]   // 쓰기 완료 콜백에서 "무엇을 쓴 것이었는지" 알기 위해 기록
        AppLog.i(tag, "쓰기 ${bytes.hex(" ")}")
        if (Build.VERSION.SDK_INT >= 33) {
            val code = g.writeCharacteristic(r, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            if (code != BluetoothStatusCodes.SUCCESS) fail("writeCharacteristic 실패 code=$code")
        } else {
            if (!writeLegacy(g, r, bytes)) fail("writeCharacteristic 실패")
        }
    }

    // ---- Android 12 이하용 옛 API. deprecated 경고를 이 작은 함수들 안에 가둔다 ----

    @Suppress("DEPRECATION")
    private fun writeLegacy(g: BluetoothGatt, r: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
        r.value = bytes
        r.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return g.writeCharacteristic(r)
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptorLegacy(g: BluetoothGatt, d: BluetoothGattDescriptor): Boolean {
        d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return g.writeDescriptor(d)
    }

    @Suppress("DEPRECATION")
    private fun legacyValue(c: BluetoothGattCharacteristic): ByteArray? = c.value

    private fun fail(msg: String) {
        AppLog.e(tag, msg)
        _ui.update { it.copy(error = msg) }
    }

    /**
     * 스캔 실패 코드 → 이름.
     * SCANNING_TOO_FREQUENTLY: 안드로이드는 30초 안에 스캔 시작을 5번 넘게 하면 막는다. 잠깐 기다렸다 다시.
     */
    private fun scanError(code: Int) = when (code) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "ALREADY_STARTED"
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "APPLICATION_REGISTRATION_FAILED"
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "INTERNAL_ERROR"
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "FEATURE_UNSUPPORTED"
        ScanCallback.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES -> "OUT_OF_HARDWARE_RESOURCES"
        ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> "SCANNING_TOO_FREQUENTLY"
        else -> "?"
    }

    companion object {
        /** 화면 목록 갱신 최소 간격 (ms) */
        private const val UI_INTERVAL_MS = 5_000L   // 5초. 숫자 사이 _는 읽기 쉽게 끊어 쓰는 표기 (5000과 같다)
        /** 화면에 보여 줄 최대 기기 수 */
        private const val MAX_SHOWN = 20
    }
}
