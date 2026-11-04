package com.nightingale.staff.ble

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import java.util.UUID

/** BLE 연결 상태. 설정 탭에 보여 준다 */
data class LinkState(
    val phase: String = "꺼짐",      // 꺼짐 / 탐색 중 / 연결 중 / 주소 전송 / 측거 준비됨 / 끊김
    val tagName: String = "",
    val rssi: Int? = null,
    val message: String = "",
)

/** 폰이 태그에 보낼 UWB 세션 값. 태그는 이 값으로 대답 세션을 만든다 */
data class LinkParams(val myAddress: ByteArray, val sessionId: Int, val channel: Int, val preamble: Int)

/**
 * 환자 태그(Arduino Stella, stella_tag_ble.ino)와 BLE로 짝을 맺는 쪽.
 *   탐색: NUS 서비스 광고 중에서 이름이 "NG-TAG-<태그 UWB 주소 4자리>"인 것만 (설정의 태그 주소와 맞춰서)
 *   연결: GATT 연결 → TX 알림 구독 → RX에 START(0x0B + 내 주소 2B + 세션 4B + 채널 1B + 프리앰블 1B) 쓰기
 *   응답: TX로 0x02 + 상태. 상태 0이면 onReady() → 폰 쪽 UWB 측거 시작(ProximityMonitor)
 *   끊김: onLost() → 폰 쪽 측거 멈춤, 다시 탐색
 */
class TagLink(private val context: Context) {
    private val _state = MutableStateFlow(LinkState())
    val state: StateFlow<LinkState> = _state.asStateFlow()
    var onReady: (() -> Unit)? = null
    var onLost: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var scanner: BluetoothLeScanner? = null
    private var scanCb: ScanCallback? = null
    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    private var wantName = ""
    private var params: LinkParams? = null
    private var active = false
    val ready: Boolean get() = _state.value.phase == "측거 준비됨"

    val hasPermission: Boolean
        get() = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            .all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /** tagAddress "33:33" → 이름 NG-TAG-3333 인 태그를 찾아 연결한다 */
    fun start(tagAddress: String, p: LinkParams) {
        wantName = "NG-TAG-" + tagAddress.replace(":", "").uppercase()
        params = p
        active = true
        startScan()
    }

    fun stop() {
        active = false
        stopScan()
        closeGatt()
        _state.value = LinkState()
    }

    private fun startScan() {
        if (!active || scanCb != null) return
        if (!hasPermission) { _state.update { it.copy(phase = "꺼짐", message = "블루투스 권한 없음") }; return }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { _state.update { it.copy(phase = "꺼짐", message = "블루투스가 꺼져 있음") }; return }
        val s = adapter.bluetoothLeScanner ?: return
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = found(result)
            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { found(it) }
            override fun onScanFailed(errorCode: Int) { _state.update { it.copy(phase = "꺼짐", message = "탐색 실패 $errorCode") }; scanCb = null }
        }
        try {
            s.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(NUS_SERVICE)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        } catch (e: SecurityException) { return }
        scanner = s; scanCb = cb
        _state.update { it.copy(phase = "탐색 중", tagName = wantName, message = "$wantName 찾는 중") }
    }

    private fun stopScan() {
        val cb = scanCb ?: return
        scanCb = null
        try { scanner?.stopScan(cb) } catch (_: SecurityException) {}
    }

    private fun found(r: ScanResult) {
        val name = r.scanRecord?.deviceName ?: return
        if (!name.equals(wantName, ignoreCase = true)) return
        stopScan()
        _state.update { it.copy(phase = "연결 중", rssi = r.rssi, message = "$name ${r.rssi} dBm") }
        try {
            gatt = r.device.connectGatt(context, false, gattCb, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) { _state.update { it.copy(phase = "꺼짐", message = "연결 권한 없음") } }
    }

    private fun closeGatt() {
        val g = gatt ?: return
        gatt = null; rx = null
        try { g.disconnect(); g.close() } catch (_: SecurityException) {}
    }

    private fun lost(why: String) {
        val wasReady = ready
        closeGatt()
        _state.update { it.copy(phase = "끊김", message = why) }
        if (wasReady) onLost?.invoke()
        if (active) main.postDelayed({ startScan() }, 1500)
    }

    private val gattCb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                try { g.requestMtu(64); g.discoverServices() } catch (_: SecurityException) {}
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                lost("연결 끊김 ($status)")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(NUS_SERVICE) ?: return lost("NUS 서비스 없음")
            rx = svc.getCharacteristic(RX) ?: return lost("RX 특성 없음")
            val tx = svc.getCharacteristic(TX) ?: return lost("TX 특성 없음")
            try {
                g.setCharacteristicNotification(tx, true)
                val d = tx.getDescriptor(CCCD) ?: return lost("CCCD 없음")
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } catch (_: SecurityException) { lost("권한 없음") }
        }

        /** 알림 구독 완료 → START 전송 */
        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            val p = params ?: return
            val c = rx ?: return
            val msg = ByteBuffer.allocate(9).put(MSG_START).put(p.myAddress, 0, 2).putInt(p.sessionId)
                .put(p.channel.toByte()).put(p.preamble.toByte()).array()
            try { g.writeCharacteristic(c, msg, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) } catch (_: SecurityException) { lost("쓰기 권한 없음") }
            _state.update { it.copy(phase = "주소 전송", message = "내 주소·세션 전송, 태그 응답 대기") }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (value.isEmpty()) return
            when (value[0]) {
                RSP_STARTED -> {
                    val st = if (value.size > 1) value[1].toInt() and 0xFF else -1
                    if (st == 0) {
                        _state.update { it.copy(phase = "측거 준비됨", message = "태그 세션 열림") }
                        Log.i(TAG, "tag session started"); onReady?.invoke()
                    } else {
                        _state.update { it.copy(phase = "끊김", message = "태그 세션 시작 실패 0x${st.toString(16)}") }
                        main.postDelayed({ val c = rx; val p = params; if (c != null && p != null) onDescriptorWrite(g, c.getDescriptor(CCCD) ?: return@postDelayed, 0) }, 3000)
                    }
                }
                RSP_STOPPED -> _state.update { it.copy(phase = "끊김", message = "태그가 세션을 닫음") }
            }
        }
    }

    companion object {
        private const val TAG = "TagLink"
        val NUS_SERVICE: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
        val RX: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
        val TX: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val MSG_START: Byte = 0x0B
        const val MSG_STOP: Byte = 0x0C
        const val RSP_STARTED: Byte = 0x02
        const val RSP_STOPPED: Byte = 0x03
    }
}
