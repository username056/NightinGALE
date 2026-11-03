package com.nightingale.uwbtest

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * ============================================================================
 * AppLog.kt — 앱 화면 하단 로그 패널 + Logcat에 같은 내용을 남기는 도구
 * ============================================================================
 * 실제 폰에서 BLE·UWB를 시험할 때는 PC에 연결하지 않은 경우가 많다.
 * 그래서 Logcat(PC의 Android Studio 로그 창)뿐 아니라 앱 화면에도 로그를 보여 준다.
 * Logcat에서 보고 싶으면 필터에 "UwbBleTest"를 입력하면 된다.
 */

/** 화면과 Logcat에 동시에 남기는 간단한 로그. 최근 300줄만 유지한다. */
object AppLog {
    private const val TAG = "UwbBleTest"   // Logcat 필터용 태그
    private const val MAX = 300            // 화면에 보관할 최대 줄 수 (메모리 보호)
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)   // 시:분:초.밀리초

    /*
     * StateFlow 패턴 (이 프로젝트 전체에서 반복되는 구조)
     *   _lines (MutableStateFlow): 안에서만 값을 바꿀 수 있는 "쓰기용" 상자. private.
     *   lines  (StateFlow):        밖에서는 읽기만 가능한 "읽기용" 창구. public.
     * 화면(Compose)은 lines.collectAsState()로 구독하고, 값이 바뀌면 자동으로 다시 그린다.
     */
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    /** 정보 로그. src = 어디서 남겼는지(예: "폰B", "보드A") */
    fun i(src: String, msg: String) {
        add("I", src, msg)
        Log.i(TAG, "[$src] $msg")
    }

    /** 오류 로그. 예외(t)가 있으면 Logcat에 스택 트레이스까지 남는다. */
    fun e(src: String, msg: String, t: Throwable? = null) {
        // t?.let { ... } ?: "" = t가 null이 아니면 " (예외 내용)"을, null이면 빈 문자열을 붙인다.
        add("E", src, msg + (t?.let { " ($it)" } ?: ""))
        Log.e(TAG, "[$src] $msg", t)
    }

    /** 화면의 "지우기" 버튼 */
    fun clear() {
        _lines.value = emptyList()
    }

    private fun add(level: String, src: String, msg: String) {
        // SimpleDateFormat은 여러 스레드가 동시에 쓰면 깨질 수 있어서 synchronized로 하나씩만 쓰게 한다.
        // (BLE 콜백은 메인 스레드가 아닌 바인더 스레드에서 불리므로 실제로 동시에 호출될 수 있다.)
        val time = synchronized(fmt) { fmt.format(Date()) }
        val line = "$time $level/$src: $msg"
        // update { } = 현재 값을 받아 새 값을 돌려주는 방식으로 "안전하게" 갱신한다.
        // 여러 스레드가 동시에 add 해도 줄이 사라지지 않는다.
        // takeLast(MAX) = 뒤에서 300줄만 남긴다.
        _lines.update { (it + line).takeLast(MAX) }
    }
}

/*
 * 아래 두 함수는 "확장 함수(extension function)".
 * 기존 클래스(ByteArray, String)를 고치지 않고 메서드를 덧붙인 것처럼 쓸 수 있다.
 *   byteArrayOf(0x1A, 0x2B).hex()   → "1A:2B"
 *   "1A:2B".parseHex()              → [0x1A, 0x2B]
 */

/** 바이트 배열을 사람이 읽을 수 있는 16진수 문자열로. sep = 바이트 사이 구분자 */
fun ByteArray.hex(sep: String = ":"): String = joinToString(sep) { "%02X".format(it) }

/** "AB:CD", "ABCD", "ab cd" 모두 허용 */
// 수동 모드에서 사용자가 입력한 상대 UWB 주소를 바이트로 바꿀 때 쓴다.
fun String.parseHex(): ByteArray {
    val clean = filter { it.isLetterOrDigit() }   // 콜론·공백 제거
    require(clean.length % 2 == 0 && clean.isNotEmpty()) { "16진수 길이가 맞지 않습니다: '$this'" }
    // 두 글자씩 잘라 16진수로 해석한다. "1A" → 26 → 0x1A
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
