package com.nightingale.uwbtest

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.uwb.UwbManager

/*
 * ============================================================================
 * Capabilities.kt — "이 폰으로 UWB·BLE 시험이 가능한가?"를 한 번에 점검
 * ============================================================================
 * 앱 첫 탭("기능 확인")에 보이는 표의 내용을 만든다.
 * 측거가 안 될 때 원인이 권한인지, 블루투스가 꺼진 건지, 폰이 UWB를 지원하지 않는 건지
 * 바로 구분하려는 목적이다.
 */

/** 기기 정보, 권한, BLE, UWB 지원 여부를 한 번에 모은다. */
object Capabilities {
    /*
     * 실행 중에 사용자에게 받아야 하는 "런타임 권한" 목록.
     * 매니페스트에 선언만 해서는 안 되고, 앱이 직접 팝업으로 허용을 받아야 한다.
     * 네 개 모두 설정 > 앱 > 권한에서 "근처 기기" 항목 하나로 묶여 보인다.
     */
    // RANGING: Android 16(API 36)에서 생긴 android.ranging API용 권한. 스텔라 탭(FixedRanger)이 쓴다.
    // 그보다 낮은 폰에는 없는 권한이라 API 36 이상일 때만 목록에 넣는다.
    val PERMISSIONS: Array<String> = buildList {
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_ADVERTISE)
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.UWB_RANGING)
        if (Build.VERSION.SDK_INT >= 36) add("android.permission.RANGING")
    }.toTypedArray()

    /** 권한 하나가 허용되었는지. ContextCompat은 OS 버전 차이를 감춰 주는 도우미다. */
    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** 네 개 모두 허용되었는지. 앱 시작 때 권한 팝업을 띄울지 결정하는 데 쓴다. */
    fun allGranted(context: Context): Boolean = PERMISSIONS.all { granted(context, it) }

    /**
     * 점검 결과를 (항목, 값) 목록으로 만든다.
     * suspend 함수: UwbManager의 세션 스코프를 여는 작업이 시간이 걸리는 비동기 작업이라,
     * 코루틴 안에서 "기다렸다가 이어서" 실행된다. 이때 메인 스레드는 막히지 않는다.
     */
    suspend fun collect(context: Context): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val pm = context.packageManager

        // ---------- 기기 기본 정보 ----------
        // "A" to "B" = Pair("A", "B"). += 로 목록에 추가한다.
        out += "기기" to "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})"
        out += "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        out += "빌드" to Build.DISPLAY
        // Jetpack UWB는 내부적으로 Google Play 서비스를 거쳐 동작하므로 버전을 함께 기록한다.
        // runCatching { } = try/catch를 짧게 쓴 것. 패키지가 없으면 예외 → "없음".
        out += "Google Play 서비스" to runCatching {
            pm.getPackageInfo("com.google.android.gms", 0).versionName ?: "?"
        }.getOrElse { "없음" }

        // ---------- 권한 ----------
        // substringAfterLast('.') = "android.permission.UWB_RANGING" → "UWB_RANGING"
        PERMISSIONS.forEach {
            out += "권한 ${it.substringAfterLast('.')}" to if (granted(context, it)) "허용" else "거부"
        }

        // ---------- BLE ----------
        // hasSystemFeature: 폰 하드웨어에 해당 기능이 있는지 (매니페스트 uses-feature와 같은 이름)
        out += "feature bluetooth_le" to pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE).yn()
        try {
            // BluetoothManager → adapter: 폰의 블루투스 장치 자체. null이면 블루투스 하드웨어가 없다.
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null) {
                out += "블루투스 어댑터" to "없음"
            } else {
                out += "블루투스 켜짐" to adapter.isEnabled.yn()
                if (adapter.isEnabled) {
                    // 아래 값들은 블루투스가 켜져 있어야 정확히 나온다.
                    out += "BLE 광고 지원" to adapter.isMultipleAdvertisementSupported.yn()   // 폰 A 역할에 필요
                    out += "BLE 광고기(advertiser)" to (adapter.bluetoothLeAdvertiser != null).yn()
                    out += "BLE 스캐너(scanner)" to (adapter.bluetoothLeScanner != null).yn()   // 폰 B 역할에 필요
                    out += "LE 2M PHY" to adapter.isLe2MPhySupported.yn()        // 2배 빠른 전송 방식
                    out += "LE Coded PHY" to adapter.isLeCodedPhySupported.yn()  // 더 멀리 가는 전송 방식
                    out += "LE 확장 광고" to adapter.isLeExtendedAdvertisingSupported.yn()  // 31바이트보다 큰 광고
                }
            }
        } catch (e: Exception) {
            // 권한이 없으면 SecurityException이 날 수 있다.
            out += "BLE 오류" to "${e::class.simpleName}: ${e.message}"
        }

        // ---------- UWB ----------
        out += "feature android.hardware.uwb" to pm.hasSystemFeature("android.hardware.uwb").yn()
        try {
            // UwbManager: Jetpack UWB의 출발점. 여기서 세션 스코프(컨트롤러/컨트롤리)를 연다.
            val manager = UwbManager.createInstance(context)
            // isAvailable(): 하드웨어가 있고, 설정에서 UWB가 켜져 있고, 권한도 있어야 true.
            val available = manager.isAvailable()
            out += "UWB isAvailable()" to available.yn()
            if (available) {
                // 컨트롤리 스코프를 열면 이 폰의 임시 UWB 주소(2바이트)가 정해진다.
                // 이 주소는 세션을 열 때마다 바뀐다 (사생활 보호용).
                val controlee = manager.controleeSessionScope()
                out += "컨트롤리 로컬 주소" to controlee.localAddress.address.hex()

                // RangingCapabilities: 이 폰의 UWB 칩이 할 수 있는 일 목록
                val c = controlee.rangingCapabilities
                out += "거리 지원" to c.isDistanceSupported.yn()
                out += "방위각(azimuth) 지원" to c.isAzimuthalAngleSupported.yn()     // 좌우 방향
                out += "고도각(elevation) 지원" to c.isElevationAngleSupported.yn()   // 위아래 방향
                out += "최소 측거 간격(ms)" to c.minRangingInterval.toString()
                out += "지원 채널" to c.supportedChannels.sorted().joinToString()     // 우리 폰은 9
                out += "지원 configId" to c.supportedConfigIds.sorted().joinToString() // 유니캐스트/멀티캐스트 등
                out += "지원 NTF config" to c.supportedNtfConfigs.sorted().joinToString() // 근접 범위 알림 방식
                out += "지원 slot(ms)" to c.supportedSlotDurations.sorted().joinToString()
                out += "지원 update rate" to c.supportedRangingUpdateRates.sorted().joinToString()
                out += "백그라운드 측거" to c.isBackgroundRangingSupported.yn()      // 앱이 뒤로 가도 측거 가능?
                out += "간격 재설정" to c.isRangingIntervalReconfigureSupported.yn()

                // 컨트롤러 스코프는 채널·프리앰블 기본값을 폰이 정해 준다.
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

    /** Boolean을 화면용 "예/아니오"로. private 확장 함수라 이 파일 안에서만 쓴다. */
    private fun Boolean.yn() = if (this) "예" else "아니오"
}
