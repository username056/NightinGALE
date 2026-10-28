package com.nightingale.uwbtest

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.uwb.UwbManager

/** 기기 정보, 권한, BLE, UWB 지원 여부를 한 번에 모은다. */
object Capabilities {
    val PERMISSIONS = arrayOf(
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_ADVERTISE,
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.UWB_RANGING,
    )

    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun allGranted(context: Context): Boolean = PERMISSIONS.all { granted(context, it) }

    suspend fun collect(context: Context): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val pm = context.packageManager

        out += "기기" to "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})"
        out += "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        out += "빌드" to Build.DISPLAY
        out += "Google Play 서비스" to runCatching {
            pm.getPackageInfo("com.google.android.gms", 0).versionName ?: "?"
        }.getOrElse { "없음" }

        PERMISSIONS.forEach {
            out += "권한 ${it.substringAfterLast('.')}" to if (granted(context, it)) "허용" else "거부"
        }

        // ---------- BLE ----------
        out += "feature bluetooth_le" to pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE).yn()
        try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null) {
                out += "블루투스 어댑터" to "없음"
            } else {
                out += "블루투스 켜짐" to adapter.isEnabled.yn()
                if (adapter.isEnabled) {
                    out += "BLE 광고 지원" to adapter.isMultipleAdvertisementSupported.yn()
                    out += "BLE 광고기(advertiser)" to (adapter.bluetoothLeAdvertiser != null).yn()
                    out += "BLE 스캐너(scanner)" to (adapter.bluetoothLeScanner != null).yn()
                    out += "LE 2M PHY" to adapter.isLe2MPhySupported.yn()
                    out += "LE Coded PHY" to adapter.isLeCodedPhySupported.yn()
                    out += "LE 확장 광고" to adapter.isLeExtendedAdvertisingSupported.yn()
                }
            }
        } catch (e: Exception) {
            out += "BLE 오류" to "${e::class.simpleName}: ${e.message}"
        }

        // ---------- UWB ----------
        out += "feature android.hardware.uwb" to pm.hasSystemFeature("android.hardware.uwb").yn()
        try {
            val manager = UwbManager.createInstance(context)
            val available = manager.isAvailable()
            out += "UWB isAvailable()" to available.yn()
            if (available) {
                val controlee = manager.controleeSessionScope()
                out += "컨트롤리 로컬 주소" to controlee.localAddress.address.hex()
                val c = controlee.rangingCapabilities
                out += "거리 지원" to c.isDistanceSupported.yn()
                out += "방위각(azimuth) 지원" to c.isAzimuthalAngleSupported.yn()
                out += "고도각(elevation) 지원" to c.isElevationAngleSupported.yn()
                out += "최소 측거 간격(ms)" to c.minRangingInterval.toString()
                out += "지원 채널" to c.supportedChannels.sorted().joinToString()
                out += "지원 configId" to c.supportedConfigIds.sorted().joinToString()
                out += "지원 NTF config" to c.supportedNtfConfigs.sorted().joinToString()
                out += "지원 slot(ms)" to c.supportedSlotDurations.sorted().joinToString()
                out += "지원 update rate" to c.supportedRangingUpdateRates.sorted().joinToString()
                out += "백그라운드 측거" to c.isBackgroundRangingSupported.yn()
                out += "간격 재설정" to c.isRangingIntervalReconfigureSupported.yn()
                val controller = manager.controllerSessionScope()
                out += "컨트롤러 로컬 주소" to controller.localAddress.address.hex()
                out += "컨트롤러 기본 채널/프리앰블" to
                    "${controller.uwbComplexChannel.channel} / ${controller.uwbComplexChannel.preambleIndex}"
            }
        } catch (e: Exception) {
            out += "UWB 오류" to "${e::class.simpleName}: ${e.message}"
        }
        return out
    }

    private fun Boolean.yn() = if (this) "예" else "아니오"
}
