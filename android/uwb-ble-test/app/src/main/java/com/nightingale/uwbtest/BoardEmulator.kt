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

data class BoardUi(
    val running: Boolean = false,
    val advertising: String = "꺼짐",
    val connected: String? = null,
    val subscribed: Boolean = false,
    val lastRx: String = "-",
    val phoneCfg: String = "-",
    val useRequestedChannel: Boolean = true,
    val error: String? = null,
)

/**
 * 폰 A: 보드(NearbyDemo) 흉내. NUS GATT 서버를 열고 서비스 UUID를 광고한다.
 * 폰 B가 0xA5를 쓰면 0x01+DevCfg를, 0x0B+PhoneCfg를 쓰면 컨트롤러 측거를 시작하고 0x02를 보낸다.
 */
@SuppressLint("MissingPermission")
class BoardEmulator(
    private val context: Context,
    private val scope: CoroutineScope,
    val ranger: UwbRanger,
) {
    private val tag = "보드A"
    private val _ui = MutableStateFlow(BoardUi())
    val ui: StateFlow<BoardUi> = _ui.asStateFlow()

    private val btManager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    private var server: BluetoothGattServer? = null
    private var txChar: BluetoothGattCharacteristic? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var device: BluetoothDevice? = null
    private var advertisingWithName = true

    fun setUseRequestedChannel(v: Boolean) = _ui.update { it.copy(useRequestedChannel = v) }

    fun start() {
        val adapter = btManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            fail("블루투스가 꺼져 있습니다")
            return
        }
        try {
            openServer()
            startAdvertising(withName = true)
            _ui.update { it.copy(running = true, error = null) }
        } catch (e: SecurityException) {
            fail("권한 없음: ${e.message}")
        } catch (e: Exception) {
            fail("시작 실패: $e")
        }
    }

    fun stop() {
        try { advertiser?.stopAdvertising(advCallback) } catch (_: Exception) { }
        advertiser = null
        try { server?.close() } catch (_: Exception) { }
        server = null
        txChar = null
        device = null
        ranger.stop()
        _ui.update { BoardUi(useRequestedChannel = it.useRequestedChannel) }
        AppLog.i(tag, "보드 역할 중지")
    }

    private fun openServer() {
        val mgr = btManager ?: throw IllegalStateException("BluetoothManager 없음")
        val s = mgr.openGattServer(context, serverCallback) ?: throw IllegalStateException("openGattServer 실패(null)")
        val service = BluetoothGattService(Nus.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val rx = BluetoothGattCharacteristic(
            Nus.RX,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE,
        )
        val tx = BluetoothGattCharacteristic(
            Nus.TX,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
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

    private fun startAdvertising(withName: Boolean) {
        val adv = btManager?.adapter?.bluetoothLeAdvertiser
            ?: throw IllegalStateException("BLE 광고기 없음 (bluetoothLeAdvertiser=null)")
        advertiser = adv
        advertisingWithName = withName
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(Nus.SERVICE))
            .build()
        val scanResponse = if (withName) AdvertiseData.Builder().setIncludeDeviceName(true).build() else null
        adv.startAdvertising(settings, data, scanResponse, advCallback)
        _ui.update { it.copy(advertising = "시작 요청") }
    }

    private val advCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            AppLog.i(tag, "BLE 광고 시작 (NUS 서비스 UUID${if (advertisingWithName) " + 기기 이름" else ""})")
            _ui.update { it.copy(advertising = "광고 중") }
        }

        override fun onStartFailure(errorCode: Int) {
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

    private val serverCallback = object : BluetoothGattServerCallback() {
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
                    ranger.stop()
                }
            }
        }

        override fun onCharacteristicWriteRequest(
            dev: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            if (responseNeeded) server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            val v = value ?: return
            if (characteristic.uuid == Nus.RX && v.isNotEmpty()) handleMessage(dev, v)
        }

        override fun onDescriptorWriteRequest(
            dev: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            if (responseNeeded) server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            if (descriptor.uuid == Nus.CCCD) {
                val on = value != null && value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                AppLog.i(tag, "알림 구독 ${if (on) "켜짐" else "꺼짐"} (${dev.address})")
                _ui.update { it.copy(subscribed = on) }
            }
        }

        override fun onDescriptorReadRequest(dev: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            val v = if (_ui.value.subscribed) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, v)
        }

        override fun onNotificationSent(dev: BluetoothDevice, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) AppLog.e(tag, "알림 전송 실패 status=$status")
        }

        override fun onMtuChanged(dev: BluetoothDevice, mtu: Int) {
            AppLog.i(tag, "MTU=$mtu")
        }
    }

    private fun handleMessage(dev: BluetoothDevice, v: ByteArray) {
        AppLog.i(tag, "수신 ${v.hex(" ")}")
        _ui.update { it.copy(lastRx = v.hex(" ")) }
        when (v[0]) {
            Nus.MSG_INIT_ANDROID -> scope.launch {
                try {
                    val s = ranger.openController()
                    val cfg = UwbDevCfg(
                        specMajor = 0x0100, specMinor = 0,
                        chipId = byteArrayOf(0x01, 0x50), chipFw = byteArrayOf(0x00, 0x01),
                        mwVersion = byteArrayOf(0x00, 0x00, 0x01),
                        profileIds = 1 shl RangingParameters.CONFIG_UNICAST_DS_TWR,
                        roles = 0x03,
                        mac = s.localAddress.address,
                    )
                    notify(dev, byteArrayOf(Nus.RSP_INITIALIZED_DATA) + cfg.encode())
                    AppLog.i(tag, "DevCfg 전송: $cfg")
                } catch (e: Exception) {
                    fail("초기화 실패: ${e::class.simpleName}: ${e.message}")
                }
            }

            Nus.MSG_CONFIGURE_AND_START -> scope.launch {
                try {
                    val cfg = UwbPhoneCfg.decode(v.copyOfRange(1, v.size))
                    _ui.update { it.copy(phoneCfg = cfg.toString()) }
                    AppLog.i(tag, "PhoneCfg 수신: $cfg")
                    val s = ranger.controllerScope() ?: ranger.openController()
                    val ch = if (_ui.value.useRequestedChannel) UwbComplexChannel(cfg.channel, cfg.preamble)
                    else s.uwbComplexChannel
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
                    notify(dev, byteArrayOf(Nus.RSP_UWB_DID_START))
                } catch (e: Exception) {
                    fail("시작 실패: ${e::class.simpleName}: ${e.message}")
                }
            }

            Nus.MSG_STOP -> {
                ranger.stop()
                notify(dev, byteArrayOf(Nus.RSP_UWB_DID_STOP))
            }

            else -> AppLog.e(tag, "알 수 없는 메시지 0x${"%02X".format(v[0])}")
        }
    }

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

    @Suppress("DEPRECATION")
    private fun notifyLegacy(s: BluetoothGattServer, dev: BluetoothDevice, tx: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
        tx.value = bytes
        return s.notifyCharacteristicChanged(dev, tx, false)
    }

    private fun fail(msg: String) {
        AppLog.e(tag, msg)
        _ui.update { it.copy(error = msg) }
    }

    private fun advError(code: Int) = when (code) {
        AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "DATA_TOO_LARGE"
        AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "TOO_MANY_ADVERTISERS"
        AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "ALREADY_STARTED"
        AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "INTERNAL_ERROR"
        AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "FEATURE_UNSUPPORTED"
        else -> "?"
    }
}
