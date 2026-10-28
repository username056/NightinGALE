package com.nightingale.uwbtest

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Truesense NearbyDemo(보드)와 TSUwbDemo-Android(폰)가 쓰는 BLE OOB 규격.
 *
 * 보드가 GATT 서버(peripheral)이고 폰이 클라이언트(central)다.
 *  폰 → 보드 (RX 특성에 write):   0xA5 | 0x0B + UwbPhoneCfg(14B) | 0x0C
 *  보드 → 폰 (TX 특성 notify):    0x01 + UwbDevCfg(18B) | 0x02 | 0x03
 * 숫자는 모두 빅엔디안이다.
 */
object Nus {
    val SERVICE: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    val RX: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")   // 폰 → 보드
    val TX: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")   // 보드 → 폰
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // 폰 → 보드
    val MSG_INIT_ANDROID: Byte = 0xA5.toByte()
    val MSG_CONFIGURE_AND_START: Byte = 0x0B
    val MSG_STOP: Byte = 0x0C

    // 보드 → 폰
    val RSP_INITIALIZED_DATA: Byte = 0x01
    val RSP_UWB_DID_START: Byte = 0x02
    val RSP_UWB_DID_STOP: Byte = 0x03

    /** 데모 앱이 이름으로 거르는 보드 이름. 우리 NearbyDemo는 TS_DCU040 */
    val BOARD_NAMES = listOf("TS_DCU150", "TS_DCU040", "NXP_SR040", "NXP_SR150", "NXP_SR160")

    /** 펌웨어가 기대하는 고정 세션 키 (VendorID 2B + STS IV 6B) */
    val SESSION_KEY = byteArrayOf(0x8, 0x7, 0x1, 0x2, 0x3, 0x4, 0x5, 0x6)
}

/** 보드 → 폰. 0x01 뒤에 붙는 18바이트 */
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
    fun encode(): ByteArray = ByteBuffer.allocate(SIZE).order(ByteOrder.BIG_ENDIAN)
        .putShort(specMajor.toShort())
        .putShort(specMinor.toShort())
        .put(chipId, 0, 2)
        .put(chipFw, 0, 2)
        .put(mwVersion, 0, 3)
        .putInt(profileIds)
        .put(roles.toByte())
        .put(mac, 0, 2)
        .array()

    override fun toString(): String =
        "spec=0x${"%04X".format(specMajor)}.0x${"%04X".format(specMinor)} chip=${chipId.hex("")} fw=${chipFw.hex("")} " +
            "mw=${mwVersion.hex("")} profiles=0x${Integer.toHexString(profileIds)} roles=0x${Integer.toHexString(roles)} mac=${mac.hex()}"

    companion object {
        const val SIZE = 18

        fun decode(b: ByteArray): UwbDevCfg {
            require(b.size >= SIZE) { "DevCfg ${b.size}B < ${SIZE}B" }
            val bb = ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN)
            val major = bb.short.toInt() and 0xFFFF
            val minor = bb.short.toInt() and 0xFFFF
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

/** 폰 → 보드. 0x0B 뒤에 붙는 14바이트 */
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
