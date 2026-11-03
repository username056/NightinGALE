package com.nightingale.speech

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AudioAndStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun wav(file: File, rate: Int, channels: Int, frames: Int, value: (Int, Int) -> Short) {
        val data = ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) for (c in 0 until channels) data.putShort(value(i, c))
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + data.capacity()).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(rate)
            .putInt(rate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        h.put("data".toByteArray()).putInt(data.capacity())
        file.writeBytes(h.array() + data.array())
    }

    @Test
    fun readsStereoWavAsMono() {
        val f = tmp.newFile("a.wav")
        wav(f, 16_000, 2, 100) { _, c -> if (c == 0) 16384 else 0 }
        val pcm = AudioDecoder.readWav(f)!!
        assertEquals(16_000, pcm.sampleRate)
        assertEquals(100, pcm.samples.size)
        assertEquals(0.25f, pcm.samples[50], 1e-4f)
    }

    @Test
    fun nonWavReturnsNull() {
        val f = tmp.newFile("a.m4a").apply { writeBytes(ByteArray(64)) }
        assertNull(AudioDecoder.readWav(f))
    }

    @Test
    fun resampleKeepsLowToneAndLength() {
        val from = 48_000
        val x = FloatArray(from) { sin(2 * PI * 440 * it / from).toFloat() * 0.5f }
        val y = AudioDecoder.resample(x, from, 16_000)
        assertEquals(16_000, y.size)
        // 440Hz 는 16kHz 에서도 그대로: 같은 시각의 값이 원래 사인과 거의 같음
        for (i in 1000 until 15_000 step 997) {
            assertEquals(sin(2 * PI * 440 * i / 16_000).toFloat() * 0.5f, y[i], 0.02f)
        }
    }

    @Test
    fun resampleRemovesToneAboveNewNyquist() {
        val from = 48_000
        val x = FloatArray(from) { sin(2 * PI * 12_000 * it / from).toFloat() } // 16kHz 의 나이퀴스트(8kHz) 위
        val y = AudioDecoder.resample(x, from, 16_000)
        assertTrue(y.drop(100).dropLast(100).maxOf { abs(it) } < 0.1f)
    }

    @Test
    fun nurseVoiceStoreRoundTripAndModelCheck() {
        val store = NurseVoiceStore(tmp.newFolder("nurse"))
        val e = floatArrayOf(0.1f, -0.2f, 0.3f)
        store.save("nurse_a", EmbeddingModel.CAMPPLUS, e)
        assertArrayEquals(e, store.load("nurse_a", EmbeddingModel.CAMPPLUS), 0f)
        assertNull(store.load("nurse_a", EmbeddingModel.RESNET34)) // 다른 모델 임베딩과는 비교 불가
        assertEquals(listOf("nurse_a"), store.enrolledIds())
        assertTrue(store.delete("nurse_a"))
        assertNull(store.load("nurse_a", EmbeddingModel.CAMPPLUS))
    }

    @Test(expected = IllegalArgumentException::class)
    fun nurseIdCannotEscapeDirectory() {
        NurseVoiceStore(tmp.newFolder("n")).save("../x", EmbeddingModel.CAMPPLUS, floatArrayOf(1f))
    }
}
