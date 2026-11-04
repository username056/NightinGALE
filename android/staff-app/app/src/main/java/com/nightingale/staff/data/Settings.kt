package com.nightingale.staff.data

import android.content.Context
import androidx.core.content.edit

/** 앱 설정. 로그인 화면이 생기기 전까지 서버 주소·토큰·근무자 정보를 여기서 직접 넣는다 */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("nightingale", Context.MODE_PRIVATE)

    /** true면 BLE로 태그에 연결해 내 주소를 보낸 뒤 측거한다(태그 코드에 폰 주소를 안 박아도 됨). false면 바로 UWB 세션을 연다 */
    var useBleLink: Boolean
        get() = p.getBoolean("useBleLink", true)   // 기본 켬. 태그는 embedded/uwb/stella_tag_ble 스케치
        set(v) = p.edit { putBoolean("useBleLink", v) }

    /** 앱을 켜면 아래 태그 주소·내 주소로 UWB 근접 감시를 자동으로 시작한다 */
    var autoStart: Boolean
        get() = p.getBoolean("autoStart", true)
        set(v) = p.edit { putBoolean("autoStart", v) }

    /** 근접 방문이 시작되면 자동으로 녹음을 켠다 */
    var autoRecord: Boolean
        get() = p.getBoolean("autoRecord", true)
        set(v) = p.edit { putBoolean("autoRecord", v) }

    var useFake: Boolean
        get() = p.getBoolean("useFake", true)
        set(v) = p.edit { putBoolean("useFake", v) }
    var serverUrl: String
        get() = p.getString("serverUrl", "http://10.0.2.2:8080")!!
        set(v) = p.edit { putString("serverUrl", v.trim()) }
    var token: String
        get() = p.getString("token", "")!!
        set(v) = p.edit { putString("token", v.trim()) }
    var wardId: String
        get() = p.getString("wardId", "ward-3")!!
        set(v) = p.edit { putString("wardId", v.trim()) }
    var staffId: String
        get() = p.getString("staffId", "N-001")!!
        set(v) = p.edit { putString("staffId", v.trim()) }
    var staffName: String
        get() = p.getString("staffName", "홍길동")!!
        set(v) = p.edit { putString("staffName", v.trim()) }

    // ---- UWB 근접 (폰 ↔ 환자 태그 직접 측거) ----
    /** 근접 감시할 태그 코드 (device.code). 지금은 한 번에 하나 */
    /**
     * 근접 측거할 환자 태그의 UWB 짧은 주소("33:33"). 설정 탭에서 직접 입력한다.
     * 서버에 방문을 보낼 때 태그 ID로도 이 주소를 쓴다(서버 환자 ↔ 태그 매핑 키 = UWB 주소).
     */
    var proximityTagAddress: String
        get() = p.getString("proximityTagAddress", "33:33")!!
        set(v) = p.edit { putString("proximityTagAddress", v.trim().uppercase()) }
    var myUwbAddress: String
        get() = p.getString("myUwbAddress", "44:44")!!
        set(v) = p.edit { putString("myUwbAddress", v.trim()) }
    var uwbSessionId: String
        get() = p.getString("uwbSessionId", "0x4E470002")!!
        set(v) = p.edit { putString("uwbSessionId", v.trim()) }
    var uwbChannel: Int
        get() = p.getInt("uwbChannel", 9)
        set(v) = p.edit { putInt("uwbChannel", v) }
    var uwbPreamble: Int
        get() = p.getInt("uwbPreamble", 10)
        set(v) = p.edit { putInt("uwbPreamble", v) }
}
