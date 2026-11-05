package com.nightingale.speech.nemotron

import com.nightingale.speech.Segment
import com.nightingale.speech.SpeakerTurns

/** native/nemo_diar_jni.c. 실패하면 RuntimeException. */
object NemotronNative {
    init {
        System.loadLibrary("nemo_diar_jni") // 의존 .so(libnemo_speech_asr_c 등)는 링커가 같은 APK 에서 찾는다
    }

    @JvmStatic external fun create(modelPath: String, preset: String): Long
    @JvmStatic external fun destroy(handle: Long)
    @JvmStatic external fun numSpeakers(handle: Long): Int
    @JvmStatic external fun secondsPerFrame(handle: Long): Double

    /** 16kHz 모노 → 프레임 순서 확률 [프레임 수 * 화자 수]. */
    @JvmStatic external fun frameProbs(handle: Long, samples: FloatArray): FloatArray
}

/** Nemotron 3 Diarization 모델 하나. PC 기준 구현과 같은 설정 (v3-offline preset). */
class NemotronDiarizer(modelPath: String, preset: String = "v3-offline") : AutoCloseable {
    private var handle = NemotronNative.create(modelPath, preset)
    val numSpeakers = NemotronNative.numSpeakers(handle)
    val frameSec = NemotronNative.secondsPerFrame(handle)

    fun frameProbs(samples: FloatArray): FloatArray = NemotronNative.frameProbs(handle, samples)

    /** 화자 구간. 약 20분이 넘는 녹음은 IllegalStateException (nemo_diar_jni.c). */
    fun diarize(samples: FloatArray): List<Segment> = SpeakerTurns.probsToSegments(frameProbs(samples), numSpeakers, frameSec)

    override fun close() {
        if (handle != 0L) NemotronNative.destroy(handle)
        handle = 0L
    }
}
