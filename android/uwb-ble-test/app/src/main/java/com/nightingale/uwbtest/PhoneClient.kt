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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

data class FoundDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val nus: Boolean,
)

data class PhoneUi(
    val scanning: Boolean = false,
    val scanAll: Boolean = false,
    val devices: List<FoundDevice> = emptyList(),
    val connected: String? = null,
    val step: String = "대기",
    val devCfg: String = "-",
    val channel: String = "9",
    val preamble: String = "10",
    val reversePeerAddress: Boolean = false,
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
    val ranger: UwbRanger,
) {
    private val tag = "폰B"
    private val _ui = MutableStateFlow(PhoneUi())
    val ui: StateFlow<PhoneUi> = _ui.asStateFlow()

    private val btManager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    private val found = LinkedHashMap<String, ScanResult>()
    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    private var tx: BluetoothGattCharacteristic? = null
    private var lastWritten: Byte? = null
    private var pendingParams: RangingParameters? = null

    fun setScanAll(v: Boolean) = _ui.update { it.copy(scanAll = v) }
    fun setChannel(v: String) = _ui.update { it.copy(channel = v) }
    fun setPreamble(v: String) = _ui.update { it.copy(preamble = v) }
    fun setReversePeerAddress(v: Boolean) = _ui.update { it.copy(reversePeerAddress = v) }

    // ---------------- 스캔 ----------------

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
        synchronized(found) { found.clear() }
        _ui.update { it.copy(devices = emptyList(), error = null) }
        val filters: List<ScanFilter>? = if (_ui.value.scanAll) null else {
            listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(Nus.SERVICE)).build()) +
                Nus.BOARD_NAMES.map { ScanFilter.Builder().setDeviceName(it).build() }
        }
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

    fun stopScan() {
        try { scanner?.stopScan(scanCallback) } catch (_: Exception) { }
        if (scanner != null) AppLog.i(tag, "스캔 중지")
        scanner = null
        _ui.update { it.copy(scanning = false) }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = add(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { add(it) }
        override fun onScanFailed(errorCode: Int) {
            fail("스캔 실패 code=$errorCode (${scanError(errorCode)})")
            _ui.update { it.copy(scanning = false) }
        }
    }

    private fun add(r: ScanResult) {
        val addr = r.device.address
        val isNew = synchronized(found) {
            val n = !found.containsKey(addr)
            found[addr] = r
            n
        }
        if (isNew) AppLog.i(tag, "발견 $addr name=${r.nameOf()} rssi=${r.rssi} nus=${r.hasNus()}")
        val list = synchronized(found) {
            found.values.map { FoundDevice(it.device.address, it.nameOf(), it.rssi, it.hasNus()) }
        }
        _ui.update { it.copy(devices = list.sortedByDescending { d -> d.rssi }) }
    }

    private fun ScanResult.nameOf(): String? = scanRecord?.deviceName ?: runCatching { device.name }.getOrNull()
    private fun ScanResult.hasNus(): Boolean = scanRecord?.serviceUuids?.any { it.uuid == Nus.SERVICE } == true

    // ---------------- 연결과 규격 흐름 ----------------

    fun connect(address: String) {
        stopScan()
        val dev: BluetoothDevice = synchronized(found) { found[address]?.device }
            ?: btManager?.adapter?.getRemoteDevice(address)
            ?: run { fail("기기를 찾을 수 없습니다: $address"); return }
        disconnectInternal()
        pendingParams = null
        AppLog.i(tag, "BLE 연결 시도 $address")
        _ui.update { it.copy(step = "BLE 연결 중", error = null, devCfg = "-") }
        try {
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
            delay(300)
            disconnectInternal()
            _ui.update { it.copy(step = "대기", connected = null) }
        }
    }

    private fun disconnectInternal() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) { }
        gatt = null
        rx = null
        tx = null
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    AppLog.i(tag, "BLE 연결됨 ${g.device.address} status=$status, 서비스 탐색")
                    _ui.update { it.copy(connected = g.device.address, step = "서비스 탐색 중") }
                    g.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    AppLog.i(tag, "BLE 끊김 status=$status")
                    ranger.stop()
                    try { g.close() } catch (_: Exception) { }
                    if (gatt === g) {
                        gatt = null
                        rx = null
                        tx = null
                    }
                    _ui.update { it.copy(connected = null, step = "끊김 (status=$status)") }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("서비스 탐색 실패 status=$status")
                return
            }
            val svc = g.getService(Nus.SERVICE)
            if (svc == null) {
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
            if (!g.setCharacteristicNotification(t, true)) {
                fail("setCharacteristicNotification 실패")
                return
            }
            val cccd = t.getDescriptor(Nus.CCCD)
            if (cccd == null) {
                fail("CCCD 디스크립터 없음")
                return
            }
            if (Build.VERSION.SDK_INT >= 33) {
                val code = g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                if (code != BluetoothStatusCodes.SUCCESS) fail("writeDescriptor 실패 code=$code")
            } else {
                if (!writeDescriptorLegacy(g, cccd)) fail("writeDescriptor 실패")
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid != Nus.CCCD) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("알림 구독 실패 status=$status")
                return
            }
            AppLog.i(tag, "알림 구독 완료, 초기화 요청(0xA5) 전송")
            _ui.update { it.copy(step = "초기화 요청(0xA5) 전송") }
            write(byteArrayOf(Nus.MSG_INIT_ANDROID))
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            val w = lastWritten
            AppLog.i(tag, "쓰기 완료 0x${"%02X".format(w ?: 0)} status=$status")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("쓰기 실패 status=$status")
                return
            }
            if (w == Nus.MSG_CONFIGURE_AND_START) {
                val p = pendingParams ?: return
                pendingParams = null
                scope.launch {
                    delay(100)
                    ranger.start(p)
                    _ui.update { it.copy(step = "측거 중 (컨트롤리)") }
                }
            }
        }

        // Android 13(API 33) 이상
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            onNotify(value)
        }

        // Android 12(API 31~32)
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) legacyValue(characteristic)?.let { onNotify(it) }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            AppLog.i(tag, "MTU=$mtu status=$status")
        }
    }

    private fun onNotify(v: ByteArray) {
        if (v.isEmpty()) return
        AppLog.i(tag, "알림 수신 ${v.hex(" ")}")
        when (v[0]) {
            Nus.RSP_INITIALIZED_DATA -> scope.launch {
                try {
                    val cfg = UwbDevCfg.decode(v.copyOfRange(1, v.size))
                    AppLog.i(tag, "DevCfg: $cfg")
                    _ui.update { it.copy(devCfg = cfg.toString(), step = "UWB 컨트롤리 세션 준비") }
                    val s = ranger.openControlee()
                    val ch = _ui.value.channel.trim().toIntOrNull() ?: 9
                    val pre = _ui.value.preamble.trim().toIntOrNull() ?: 10
                    val sessionId = Random.nextInt()
                    val peerMac = if (_ui.value.reversePeerAddress) cfg.mac.reversedArray() else cfg.mac
                    val phoneCfg = UwbPhoneCfg(
                        specMajor = 0x0100, specMinor = 0, sessionId = sessionId,
                        preamble = pre, channel = ch,
                        profileId = RangingParameters.CONFIG_UNICAST_DS_TWR,
                        role = 0x01,
                        mac = s.localAddress.address,
                    )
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

    private fun write(bytes: ByteArray) {
        val g = gatt
        val r = rx
        if (g == null || r == null) {
            fail("연결이 없어 쓸 수 없습니다")
            return
        }
        lastWritten = bytes[0]
        AppLog.i(tag, "쓰기 ${bytes.hex(" ")}")
        if (Build.VERSION.SDK_INT >= 33) {
            val code = g.writeCharacteristic(r, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            if (code != BluetoothStatusCodes.SUCCESS) fail("writeCharacteristic 실패 code=$code")
        } else {
            if (!writeLegacy(g, r, bytes)) fail("writeCharacteristic 실패")
        }
    }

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

    private fun scanError(code: Int) = when (code) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "ALREADY_STARTED"
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "APPLICATION_REGISTRATION_FAILED"
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "INTERNAL_ERROR"
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "FEATURE_UNSUPPORTED"
        ScanCallback.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES -> "OUT_OF_HARDWARE_RESOURCES"
        ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> "SCANNING_TOO_FREQUENTLY"
        else -> "?"
    }
}
