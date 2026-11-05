package com.nightingale.speech

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * 녹음 파일 → 16kHz 모노 float(-1~1). 앱 녹음 형식이 정해지지 않아(-316) 두 길을 둔다.
 * - WAV PCM 16bit: 직접 읽는다 (권장: 앱이 16kHz 모노로 녹음하면 변환 없음)
 * - 그 외(m4a 등): MediaExtractor + MediaCodec 으로 PCM 을 얻는다
 * 샘플레이트가 다르면 [resample] 로 맞춘다.
 */
object AudioDecoder {
    const val SAMPLE_RATE = 16_000

    fun decode(file: File): FloatArray {
        val pcm = readWav(file) ?: decodeWithMediaCodec(file)
        return resample(pcm.samples, pcm.sampleRate, SAMPLE_RATE)
    }

    class Pcm(val samples: FloatArray, val sampleRate: Int)

    /** WAV PCM 16bit 이면 모노로 섞어 돌려준다. 다른 형식이면 null. */
    fun readWav(file: File): Pcm? {
        val bytes = file.readBytes()
        if (bytes.size < 12 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE"
        ) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var channels = 0
        var rate = 0
        var bits = 0
        var format = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = buf.getInt(pos + 4)
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    format = buf.getShort(body).toInt()
                    channels = buf.getShort(body + 2).toInt()
                    rate = buf.getInt(body + 4)
                    bits = buf.getShort(body + 14).toInt()
                }
                "data" -> {
                    if (format != 1 || bits != 16 || channels < 1) return null
                    val frames = min(size, bytes.size - body) / (2 * channels)
                    val out = FloatArray(frames)
                    for (i in 0 until frames) {
                        var sum = 0f
                        for (c in 0 until channels) sum += buf.getShort(body + 2 * (i * channels + c)) / 32768f
                        out[i] = sum / channels
                    }
                    return Pcm(out, rate)
                }
            }
            pos = body + size + (size and 1)
        }
        return null
    }

    private fun decodeWithMediaCodec(file: File): Pcm {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("오디오 트랙이 없다: ${file.name}")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()

        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var out = FloatArray(16_000 * 60) // 긴 방문 녹음도 힙에 들어가게 Float 를 박싱하지 않는다
        var size = 0
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else if (o >= 0) {
                    val shorts = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val frames = info.size / 2 / channels
                    if (size + frames > out.size) out = out.copyOf(maxOf(out.size * 2, size + frames))
                    for (f in 0 until frames) {
                        var sum = 0f
                        for (c in 0 until channels) sum += shorts.get(f * channels + c) / 32768f
                        out[size++] = sum / channels
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            codec.stop()
            codec.release()
            extractor.release()
        }
        return Pcm(out.copyOf(size), rate)
    }

    /** Hann 창 sinc 보간. 내릴 때는 차단 주파수를 낮춰 겹침(aliasing)을 막는다. */
    fun resample(x: FloatArray, from: Int, to: Int, halfTaps: Int = 16): FloatArray {
        if (from == to) return x
        val ratio = to.toDouble() / from
        val cutoff = min(1.0, ratio)
        val n = floor(x.size * ratio).toInt()
        val out = FloatArray(n)
        val width = halfTaps / cutoff
        for (i in 0 until n) {
            val center = i / ratio
            val lo = maxOf(0, (center - width).toInt())
            val hi = min(x.size - 1, (center + width).toInt() + 1)
            var acc = 0.0
            var norm = 0.0
            for (j in lo..hi) {
                val t = (j - center) * cutoff
                if (kotlin.math.abs(t) > halfTaps) continue
                val sinc = if (t == 0.0) 1.0 else sin(PI * t) / (PI * t)
                val w = 0.5 + 0.5 * cos(PI * t / halfTaps)
                val k = sinc * w
                acc += x[j] * k
                norm += k
            }
            out[i] = if (norm == 0.0) 0f else (acc / norm).toFloat()
        }
        return out
    }
}
