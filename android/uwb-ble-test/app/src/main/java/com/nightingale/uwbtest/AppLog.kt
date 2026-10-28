package com.nightingale.uwbtest

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 화면과 Logcat에 동시에 남기는 간단한 로그. 최근 300줄만 유지한다. */
object AppLog {
    private const val TAG = "UwbBleTest"
    private const val MAX = 300
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    fun i(src: String, msg: String) {
        add("I", src, msg)
        Log.i(TAG, "[$src] $msg")
    }

    fun e(src: String, msg: String, t: Throwable? = null) {
        add("E", src, msg + (t?.let { " ($it)" } ?: ""))
        Log.e(TAG, "[$src] $msg", t)
    }

    fun clear() {
        _lines.value = emptyList()
    }

    private fun add(level: String, src: String, msg: String) {
        val time = synchronized(fmt) { fmt.format(Date()) }
        val line = "$time $level/$src: $msg"
        _lines.update { (it + line).takeLast(MAX) }
    }
}

fun ByteArray.hex(sep: String = ":"): String = joinToString(sep) { "%02X".format(it) }

/** "AB:CD", "ABCD", "ab cd" 모두 허용 */
fun String.parseHex(): ByteArray {
    val clean = filter { it.isLetterOrDigit() }
    require(clean.length % 2 == 0 && clean.isNotEmpty()) { "16진수 길이가 맞지 않습니다: '$this'" }
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
