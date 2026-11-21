package com.nightingale.staff.data

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.core.content.edit

/** 앱 설정. 로그인 화면이 생기기 전까지 서버 주소·토큰·근무자 정보를 여기서 직접 넣는다 */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("nightingale", Context.MODE_PRIVATE)

    init { migrate() }

    /**
     * 설정 묶음 버전. 4 = 앵커 3개 태그 펌웨어(embedded/uwb_fall_3anchor/tag)의 폰 세션 값(태그 00:21, 폰 00:D1, 세션 0x000D0001,
     * 프리앰블 12, BLE 짝 맺기 끔). 예전 기본값(33:33, 44:44 또는 00:31, 0x4E470002 또는 0x00030001, 10, 켬)을 그대로 쓰던 폰만 새 값으로
     * 바꾸고, 직접 바꾼 값은 둔다
     */
    private fun migrate() {
        if (p.getInt("uwbProfile", 1) >= 4) return
        val oldTag = p.getString("proximityTagAddress", TagProfile.TAG_ADDRESS_OLD) == TagProfile.TAG_ADDRESS_OLD
        val oldPreamble = p.getInt("uwbPreamble", TagProfile.PREAMBLE_OLD) == TagProfile.PREAMBLE_OLD
        val oldMy = p.getString("myUwbAddress", TagProfile.MY_ADDRESS_OLD) in TagProfile.MY_ADDRESS_OLDS
        val oldSession = p.getString("uwbSessionId", TagProfile.SESSION_ID_OLD) in TagProfile.SESSION_ID_OLDS
        p.edit {
            if (oldTag) putString("proximityTagAddress", TagProfile.TAG_ADDRESS)
            if (oldPreamble) putInt("uwbPreamble", TagProfile.PREAMBLE)
            if (oldMy) putString("myUwbAddress", TagProfile.MY_ADDRESS)
            if (oldSession) putString("uwbSessionId", TagProfile.SESSION_ID)
            putBoolean("useBleLink", false)
            putInt("uwbProfile", 4)
        }
    }

    /**
     * true면 BLE로 태그에 연결해 내 주소를 보낸 뒤 측거한다(embedded/uwb/stella_tag_ble 스케치). false면 바로 UWB 세션을 연다.
     * 기본 끔: 앵커 3개 태그 펌웨어는 BLE 를 앵커 A 가 쓰고, 폰 세션을 고정 주소로 항상 열어 둔다([TagProfile])
     */
    var useBleLink: Boolean
        get() = p.getBoolean("useBleLink", false)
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

    /**
     * 방문 녹음을 어디서 처리할지. 화자 분리는 모두 폰(Nemotron)에서 한다.
     * 서버 쪽이 실패하면 A 는 폰 STT 로 처리하고, B 는 전송 실패로 남겨 다시 보낸다(설정을 바꿔 다시 녹음).
     * Fake API 에서는 늘 LOCAL. 기본은 A
     */
    var speechMode: SpeechMode
        get() = p.getString("speechMode", null)?.let { v -> SpeechMode.entries.firstOrNull { it.name == v } } ?: SpeechMode.SERVER_STT
        set(v) = p.edit { putString("speechMode", v.name) }

    /** 이 폰에서 상세를 열어 본 경보 id(경보 탭의 안읽음·읽음). 서버에는 보내지 않는다 */
    var readAlertIds: Set<String>
        get() = p.getStringSet("readAlertIds", emptySet())?.toSet() ?: emptySet()
        set(v) = p.edit { putStringSet("readAlertIds", v) }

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
     * 근접 측거할 환자 태그의 UWB 짧은 주소. 기본은 태그 펌웨어의 MAC 0x0021([TagProfile]). 지금은 한 번에 하나.
     * 서버에 방문·접수를 보낼 때는 이 주소를 서버 장치 코드(patient-tag-01)로 바꿔 보낸다(WardState.tagCodeFor).
     */
    var proximityTagAddress: String
        get() = p.getString("proximityTagAddress", TagProfile.TAG_ADDRESS)!!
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
        get() = p.getString("myUwbAddress", TagProfile.MY_ADDRESS)!!
        set(v) = p.edit { putString("myUwbAddress", v.trim()) }
    var uwbSessionId: String
        get() = p.getString("uwbSessionId", TagProfile.SESSION_ID)!!
        set(v) = p.edit { putString("uwbSessionId", v.trim()) }
    var uwbChannel: Int
        get() = p.getInt("uwbChannel", TagProfile.CHANNEL)
        set(v) = p.edit { putInt("uwbChannel", v) }
    var uwbPreamble: Int
        get() = p.getInt("uwbPreamble", TagProfile.PREAMBLE)
        set(v) = p.edit { putInt("uwbPreamble", v) }
}

/**
 * 환자 태그 펌웨어(embedded/uwb_fall_3anchor/tag 의 폰 세션)가 고정으로 쓰는 값. 설정 기본값과 설정 탭 "태그 펌웨어 값으로 채우기"가 쓴다.
 * 주소·세션 형식은 UWB 계획서 4.2 를 따른다: 앵커 A·B·C = 0x00A1·0x00B1·0x00C1 / 세션 0x000A0001…, 태그 = 0x0021, 폰은 그 다음 글자 D →
 * 0x00D1 / 세션 0x000D0001. 폰이 개시자, 태그가 응답자. 프리앰블 12 는 계획서 S_P 값(앵커 9·10·11 과 안 겹침).
 * 주소는 펌웨어 표기(0x0021)와 같은 순서로 적는다. 바이트 순서는 TagRanger.parseAddr 가 맞춘다. 그래도 측거가 안 되면 [TAG_ADDRESS_ALT]·[MY_ADDRESS_ALT] 로 바꿔 본다
 */
object TagProfile {
    const val TAG_ADDRESS = "00:21"
    const val TAG_ADDRESS_ALT = "21:00"
    const val MY_ADDRESS = "00:D1"
    const val MY_ADDRESS_ALT = "D1:00"
    const val SESSION_ID = "0x000D0001"
    const val CHANNEL = 9
    const val PREAMBLE = 12

    /** 예전 기본값(stella_tag_ble·stella_tag_phone 스케치). 설정 이전(migrate)에만 쓴다 */
    const val TAG_ADDRESS_OLD = "33:33"
    const val MY_ADDRESS_OLD = "44:44"
    const val SESSION_ID_OLD = "0x4E470002"
    val MY_ADDRESS_OLDS = setOf(MY_ADDRESS_OLD, "00:31")
    val SESSION_ID_OLDS = setOf(SESSION_ID_OLD, "0x00030001")
    const val PREAMBLE_OLD = 10
}

/** 방문 녹음 처리 방식 (설정 화면에서 고른다) */
enum class SpeechMode(val label: String, val description: String) {
    LOCAL("폰에서 전부", "받아쓰기·화자 구분·역할 모두 폰. 네트워크 없이 처리"),
    SERVER_STT("A: 서버 받아쓰기", "녹음을 올려 서버가 Whisper 로 받아쓰고, 폰이 화자 구분과 합칩니다. 실패하면 폰에서 받아씁니다"),
    SERVER_PIPELINE("B: 서버가 처리", "폰은 화자 구분만 하고 녹음과 함께 올립니다. 받아쓰기·합치기·역할은 서버가 합니다"),
}
