package com.nightingale.uwbtest

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/*
 * ============================================================================
 * NusProtocol.kt — 폰과 보드가 BLE로 주고받는 "약속(규격)"을 한곳에 모은 파일
 * ============================================================================
 *
 * [왜 BLE가 필요한가]
 * UWB는 거리를 재는 기술이지 "상대를 찾는" 기술이 아니다. 측거를 시작하려면 두 기기가
 * 세션 ID, 채널, 프리앰블, 서로의 UWB 주소를 미리 알고 있어야 한다.
 * 이 값을 UWB 바깥의 다른 통신으로 미리 교환하는 것을 OOB(Out-Of-Band)라고 하고,
 * 여기서는 BLE를 OOB로 쓴다.
 *
 * [NUS란]
 * Nordic UART Service. Nordic사가 만든 "BLE로 시리얼 통신 흉내 내기" 서비스.
 * 특성(characteristic) 두 개로 양방향 통로를 만든다.
 *   - RX: 폰이 보드에 데이터를 쓰는(write) 통로
 *   - TX: 보드가 폰에 데이터를 알려주는(notify) 통로
 * Truesense 보드 펌웨어(NearbyDemo)가 이 서비스를 쓰므로 우리도 똑같이 맞춘다.
 *
 * [GATT 용어 정리]
 *   - GATT 서버(peripheral): 데이터를 가진 쪽. 여기서는 보드(테스트에선 폰 A).
 *   - GATT 클라이언트(central): 서버에 접속해 읽고 쓰는 쪽. 여기서는 간호사 폰(폰 B).
 *   - 서비스(service): 기능 묶음. UUID로 구분한다. 예) NUS 서비스.
 *   - 특성(characteristic): 서비스 안의 값 하나. 읽기/쓰기/알림 속성을 가진다. 예) RX, TX.
 *   - 디스크립터(descriptor): 특성에 붙는 설정값. CCCD가 대표적이다.
 */

/**
 * Truesense NearbyDemo(보드)와 TSUwbDemo-Android(폰)가 쓰는 BLE OOB 규격.
 *
 * 보드가 GATT 서버(peripheral)이고 폰이 클라이언트(central)다.
 *  폰 → 보드 (RX 특성에 write):   0xA5 | 0x0B + UwbPhoneCfg(14B) | 0x0C
 *  보드 → 폰 (TX 특성 notify):    0x01 + UwbDevCfg(18B) | 0x02 | 0x03
 * 숫자는 모두 빅엔디안이다.
 *
 * 메시지의 첫 바이트가 "메시지 종류(명령 코드)"이고, 그 뒤에 내용이 붙는다.
 * 전체 대화 순서:
 *   1) 폰  → 보드  0xA5            "안드로이드 폰이야, 네 정보 줘"
 *   2) 보드 → 폰   0x01 + DevCfg   "내 UWB 주소·지원 기능은 이거야"
 *   3) 폰  → 보드  0x0B + PhoneCfg "이 세션 ID·채널·프리앰블·내 주소로 측거 시작하자"
 *   4) 보드 → 폰   0x02            "UWB 세션 시작했어"
 *   …  (이후 UWB로 거리 측정)
 *   5) 폰  → 보드  0x0C            "그만하자"
 *   6) 보드 → 폰   0x03            "UWB 세션 멈췄어"
 *
 * `object` = 코틀린의 싱글턴. 인스턴스를 만들지 않고 Nus.SERVICE 처럼 바로 쓴다.
 */
object Nus {
    // UUID: 전 세계에서 겹치지 않는 128비트 식별자. 서비스·특성을 구분하는 이름표다.
    val SERVICE: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    val RX: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")   // 폰 → 보드
    val TX: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")   // 보드 → 폰

    // CCCD(Client Characteristic Configuration Descriptor): 블루투스 표준 디스크립터(0x2902).
    // 클라이언트가 여기에 "알림 켜기(01 00)"를 써야 서버가 notify를 보내기 시작한다.
    // 즉 "TX 특성의 변화를 나한테 알려줘"라는 구독 신청서다.
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // ---- 폰 → 보드 명령 코드 ----
    // 0xA5는 Int 리터럴(165)이라 Byte 범위(-128~127)를 넘는다. 그래서 toByte()로 변환한다(결과 -91).
    val MSG_INIT_ANDROID: Byte = 0xA5.toByte()   // 초기화 요청 (iOS용은 다른 코드를 쓴다)
    val MSG_CONFIGURE_AND_START: Byte = 0x0B     // 설정값 전달 + 측거 시작
    val MSG_STOP: Byte = 0x0C                    // 측거 중지

    // ---- 보드 → 폰 응답 코드 ----
    val RSP_INITIALIZED_DATA: Byte = 0x01        // 초기화 응답. 뒤에 DevCfg 18바이트가 붙는다
    val RSP_UWB_DID_START: Byte = 0x02           // UWB 세션 시작됨
    val RSP_UWB_DID_STOP: Byte = 0x03            // UWB 세션 중지됨

    /** 데모 앱이 이름으로 거르는 보드 이름. 우리 NearbyDemo는 TS_DCU040 */
    // 스캔할 때 서비스 UUID를 광고에 안 싣는 보드도 있어서, 이름으로도 찾을 수 있게 목록을 둔다.
    // DCU040 = Stella(태그)의 UWB 모듈, DCU150 = Portenta UWB Shield의 UWB 모듈.
    val BOARD_NAMES = listOf("TS_DCU150", "TS_DCU040", "NXP_SR040", "NXP_SR150", "NXP_SR160")

    /** 펌웨어가 기대하는 고정 세션 키 (VendorID 2B + STS IV 6B) */
    // STS(Scrambled Timestamp Sequence): UWB 신호를 위조하지 못하게 섞는 보안 값.
    // "정적 STS" 방식이라 양쪽이 같은 8바이트를 미리 알고 있어야 측거가 된다.
    // Truesense 데모 앱과 보드 펌웨어가 이 값으로 고정되어 있으므로 그대로 쓴다.
    val SESSION_KEY = byteArrayOf(0x8, 0x7, 0x1, 0x2, 0x3, 0x4, 0x5, 0x6)
}

/**
 * 보드 → 폰. 0x01 뒤에 붙는 18바이트
 *
 * 바이트 배치 (총 18B):
 *   [0..1]   specMajor   규격 버전(상위)
 *   [2..3]   specMinor   규격 버전(하위)
 *   [4..5]   chipId      UWB 칩 ID
 *   [6..7]   chipFw      칩 펌웨어 버전
 *   [8..10]  mwVersion   미들웨어 버전 (3바이트)
 *   [11..14] profileIds  지원하는 측거 방식 비트마스크 (예: 1 shl CONFIG_UNICAST_DS_TWR)
 *   [15]     roles       지원 역할 비트 (컨트롤러/컨트롤리)
 *   [16..17] mac         보드의 UWB 짧은 주소 2바이트 ← 폰이 측거 상대로 지정할 값
 */
class UwbDevCfg(
    val specMajor: Int,
    val specMinor: Int,
    val chipId: ByteArray,
    val chipFw: ByteArray,
    val mwVersion: ByteArray,
    val profileIds: Int,
    val roles: Int,
    val mac: ByteArray,
) {
    /**
     * 객체 → 바이트 배열 (보내기용). 폰 A(보드 흉내)가 이걸로 응답을 만든다.
     * ByteBuffer는 "정해진 크기의 바이트 칸에 순서대로 값을 채워 넣는 도구"다.
     * put을 부를 때마다 쓰기 위치가 앞으로 이동한다.
     */
    fun encode(): ByteArray = ByteBuffer.allocate(SIZE).order(ByteOrder.BIG_ENDIAN)
        .putShort(specMajor.toShort())   // 2바이트
        .putShort(specMinor.toShort())   // 2바이트
        .put(chipId, 0, 2)               // 배열에서 앞 2바이트만
        .put(chipFw, 0, 2)
        .put(mwVersion, 0, 3)
        .putInt(profileIds)              // 4바이트
        .put(roles.toByte())             // 1바이트
        .put(mac, 0, 2)
        .array()

    // 로그·화면 표시용 문자열. "%04X" = 16진수 4자리(앞을 0으로 채움).
    override fun toString(): String =
        "spec=0x${"%04X".format(specMajor)}.0x${"%04X".format(specMinor)} chip=${chipId.hex("")} fw=${chipFw.hex("")} " +
            "mw=${mwVersion.hex("")} profiles=0x${Integer.toHexString(profileIds)} roles=0x${Integer.toHexString(roles)} mac=${mac.hex()}"

    // companion object = 클래스에 딸린 정적 멤버(자바의 static과 비슷). UwbDevCfg.decode(...)처럼 부른다.
    companion object {
        const val SIZE = 18

        /** 바이트 배열 → 객체 (받기용). 폰 B가 보드의 0x01 응답을 해석할 때 쓴다. */
        fun decode(b: ByteArray): UwbDevCfg {
            // require: 조건이 거짓이면 IllegalArgumentException을 던진다. 길이가 모자라면 해석하지 않는다.
            require(b.size >= SIZE) { "DevCfg ${b.size}B < ${SIZE}B" }
            val bb = ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN)
            // 코틀린의 Short/Byte는 부호가 있다. and 0xFFFF / and 0xFF 로 "부호 없는 값"으로 바꾼다.
            // 예) 바이트 0xFF는 그냥 읽으면 -1이지만 and 0xFF 하면 255.
            val major = bb.short.toInt() and 0xFFFF
            val minor = bb.short.toInt() and 0xFFFF
            // ByteArray(2).also { bb.get(it) } = 2바이트짜리 빈 배열을 만들고, 버퍼에서 2바이트를 읽어 채운다.
            val chip = ByteArray(2).also { bb.get(it) }
            val fw = ByteArray(2).also { bb.get(it) }
            val mw = ByteArray(3).also { bb.get(it) }
            val profiles = bb.int
            val roles = bb.get().toInt() and 0xFF
            val mac = ByteArray(2).also { bb.get(it) }
            return UwbDevCfg(major, minor, chip, fw, mw, profiles, roles, mac)
        }
    }
}

/**
 * 폰 → 보드. 0x0B 뒤에 붙는 14바이트
 *
 * 바이트 배치 (총 14B):
 *   [0..1]  specMajor  규격 버전(상위)
 *   [2..3]  specMinor  규격 버전(하위)
 *   [4..7]  sessionId  이번 측거 세션 번호 (폰이 무작위로 정한다)
 *   [8]     preamble   프리앰블 코드 (9~12). 같은 채널의 여러 세션을 구분하는 "암호표"
 *   [9]     channel    UWB 채널 (우리 폰은 9만 지원)
 *   [10]    profileId  측거 방식 (CONFIG_UNICAST_DS_TWR = 1:1 양방향)
 *   [11]    role       폰이 맡을 역할 비트 (0x01 = 컨트롤리)
 *   [12..13] mac       폰의 UWB 짧은 주소 ← 보드가 측거 상대로 지정할 값
 *
 * 핵심: 폰과 보드가 서로의 mac을 교환하고, sessionId·channel·preamble을 똑같이 맞추면
 * 그때부터 UWB 칩끼리 알아서 거리를 잰다.
 */
class UwbPhoneCfg(
    val specMajor: Int,
    val specMinor: Int,
    val sessionId: Int,
    val preamble: Int,
    val channel: Int,
    val profileId: Int,
    val role: Int,
    val mac: ByteArray,
) {
    /** 객체 → 바이트 배열. 폰 B가 0x0B 메시지를 만들 때 쓴다. */
    fun encode(): ByteArray = ByteBuffer.allocate(SIZE).order(ByteOrder.BIG_ENDIAN)
        .putShort(specMajor.toShort())
        .putShort(specMinor.toShort())
        .putInt(sessionId)
        .put(preamble.toByte())
        .put(channel.toByte())
        .put(profileId.toByte())
        .put(role.toByte())
        .put(mac, 0, 2)
        .array()

    override fun toString(): String =
        "spec=0x${"%04X".format(specMajor)}.0x${"%04X".format(specMinor)} session=0x${Integer.toHexString(sessionId)} " +
            "preamble=$preamble ch=$channel profile=$profileId role=$role mac=${mac.hex()}"

    companion object {
        const val SIZE = 14

        /** 바이트 배열 → 객체. 폰 A(보드 흉내)가 폰 B의 0x0B 메시지를 해석할 때 쓴다. */
        fun decode(b: ByteArray): UwbPhoneCfg {
            require(b.size >= SIZE) { "PhoneCfg ${b.size}B < ${SIZE}B" }
            val bb = ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN)
            val major = bb.short.toInt() and 0xFFFF
            val minor = bb.short.toInt() and 0xFFFF
            val session = bb.int
            val preamble = bb.get().toInt() and 0xFF
            val channel = bb.get().toInt() and 0xFF
            val profile = bb.get().toInt() and 0xFF
            val role = bb.get().toInt() and 0xFF
            val mac = ByteArray(2).also { bb.get(it) }
            return UwbPhoneCfg(major, minor, session, preamble, channel, profile, role, mac)
        }
    }
}
