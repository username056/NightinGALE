package com.nightingale.speech.nemotron

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.nightingale.speech.AudioDecoder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/** 16kHz 모노 PCM16 녹음. [stop] 하면 WAV 로 저장하고 샘플을 돌려준다. RECORD_AUDIO 권한은 화면에서 받는다. */
class Recorder {
    private val rate = AudioDecoder.SAMPLE_RATE
    @Volatile private var running = false
    private var worker: Thread? = null
    private val pcm = ByteArrayOutputStream()

    @SuppressLint("MissingPermission")
    fun start() {
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4)
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord 초기화 실패" }
        pcm.reset()
        running = true
        rec.startRecording()
        worker = thread(name = "recorder") {
            val buf = ByteArray(min)
            try {
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) synchronized(pcm) { pcm.write(buf, 0, n) }
                }
            } finally {
                rec.stop()
                rec.release()
            }
        }
    }

    /** 녹음을 멈추고 [file] 에 WAV 로 저장. 16kHz 모노 float 샘플을 돌려준다. */
    fun stop(file: File): FloatArray {
        running = false
        worker?.join()
        val bytes = synchronized(pcm) { pcm.toByteArray() }
        file.parentFile?.mkdirs()
        file.outputStream().use {
            it.write(wavHeader(bytes.size))
            it.write(bytes)
        }
        val shorts = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(shorts.remaining()) { shorts.get(it) / 32768f }
    }

    private fun wavHeader(dataBytes: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + dataBytes); put("WAVE".toByteArray())
        put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2)
        putShort(2); putShort(16)
        put("data".toByteArray()); putInt(dataBytes)
    }.array()
}
