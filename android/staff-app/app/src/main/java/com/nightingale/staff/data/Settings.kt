package com.nightingale.staff.data

import android.content.Context
import androidx.core.content.edit

/** 앱 설정. 로그인 화면이 생기기 전까지 서버 주소·토큰·근무자 정보를 여기서 직접 넣는다 */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("nightingale", Context.MODE_PRIVATE)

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
    var proximityTagId: String
        get() = p.getString("proximityTagId", "patient-tag-01")!!
        set(v) = p.edit { putString("proximityTagId", v.trim()) }
    /** 태그 코드 → UWB 짧은 주소("33:33"). 서버 device.uwb_addr가 생기면 그걸로 바꾼다 */
    fun tagAddress(tagId: String): String = p.getString("tagAddr.$tagId", if (tagId == "patient-tag-01") "33:33" else "")!!
    fun setTagAddress(tagId: String, addr: String) = p.edit { putString("tagAddr.$tagId", addr.trim()) }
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
