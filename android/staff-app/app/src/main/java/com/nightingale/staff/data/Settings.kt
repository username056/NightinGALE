package com.nightingale.staff.data

import android.content.Context
import android.content.pm.ApplicationInfo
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

    /** debug 빌드인지. 개발용 설정은 release 에서 보이지도, 켜지지도 않는다 */
    val isDebugBuild = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** 개발용: 방문 녹음 원본을 처리 후 지우지 않고 files/recordings 에 남긴다. 환자 음성이 남으므로 실제 환자에게 쓰지 않는다 */
    var keepRecordings: Boolean
        get() = isDebugBuild && p.getBoolean("keepRecordings", false)
        set(v) = p.edit { putBoolean("keepRecordings", v) }

    /** true면 앱 안의 가짜 서버. 기본은 실서버(server.example.com). 설정 탭에서 바꾼다 */
    var useFake: Boolean
        get() = p.getBoolean("useFake", false)
        set(v) = p.edit { putBoolean("useFake", v) }
    /** 실서버 주소. 운영 https://server.example.com, 로컬 백엔드는 http://10.0.2.2:8080(에뮬레이터) */
    var serverUrl: String
        get() = p.getString("serverUrl", "https://server.example.com")!!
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
    /**
     * 근접 측거할 환자 태그의 UWB 짧은 주소("33:33"). 설정 탭에서 직접 입력한다. 지금은 한 번에 하나.
     * 서버에 방문·접수를 보낼 때는 이 주소를 서버 장치 코드(patient-tag-01)로 바꿔 보낸다(WardState.tagCodeFor).
     */
    var proximityTagAddress: String
        get() = p.getString("proximityTagAddress", "33:33")!!
        set(v) = p.edit { putString("proximityTagAddress", v.trim().uppercase()) }
    /** 위 태그의 서버 장치 코드. 서버 장치 목록에 UWB 주소가 등록돼 있으면 그걸로 찾고, 없으면 이 값을 쓴다 */
    var proximityTagCode: String
        get() = p.getString("proximityTagCode", "patient-tag-01")!!
        set(v) = p.edit { putString("proximityTagCode", v.trim()) }
    /** 병동 환자 명단 API(POS-06)가 생기기 전까지 환자 상세를 받아 올 EMR 환자 ID 목록(쉼표 구분) */
    var patientIds: String
        get() = p.getString("patientIds", "P-0001,P-0002,P-0003,P-0004")!!
        set(v) = p.edit { putString("patientIds", v.trim()) }
    val patientIdList: List<String> get() = patientIds.split(',').map { it.trim() }.filter { it.isNotBlank() }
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
