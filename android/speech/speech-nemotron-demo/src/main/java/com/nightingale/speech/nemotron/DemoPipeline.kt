package com.nightingale.speech.nemotron

import com.nightingale.speech.AudioDecoder
import com.nightingale.speech.Merge
import com.nightingale.speech.ModelMissingException
import com.nightingale.speech.SpeakerTurns
import com.nightingale.speech.SpeechConfig
import com.nightingale.speech.SttEngine
import java.io.File

/** 화자 구간 하나와 그 구간의 인식 결과. speaker 는 1부터 (처음 말한 순서). */
data class Turn(val start: Double, val end: Double, val speaker: Int, val text: String)

/**
 * STT 구간을 자르는 방식. 화자 분리는 둘 다 Nemotron.
 * - DIAR_VAD: Nemotron 화자 구간을 그대로 STT 입력으로 (PC engines/diar_vad.py)
 * - SWAP: Silero VAD 구간으로 STT, Nemotron 화자 구간을 시간으로 맞춰 붙임. 지금 speech-core 에서 pyannote 자리만 바꾼 것
 */
enum class Method(val label: String) {
    DIAR_VAD("diar-vad (Nemotron 구간으로 STT)"),
    SWAP("swap (Silero VAD 구간으로 STT)"),
}

data class MethodResult(val turns: List<Turn>, val sttMs: Long)

data class DemoResult(
    val audioSec: Double,
    val speakers: Int,
    val diarizationMs: Long,
    val loadMs: Map<String, Long>,
    val byMethod: Map<Method, MethodResult>,
)

/** 같은 녹음을 두 방식으로 처리한다. Nemotron 은 한 번만 돌려 둘이 같은 화자 구간을 쓴다. 모델은 처음 한 번 불러 계속 쓴다. */
class DemoPipeline(private val modelsDir: File) : AutoCloseable {
    private var stt: SttEngine? = null
    private var diar: NemotronDiarizer? = null
    private val loadMs = linkedMapOf<String, Long>()

    private inline fun <T> timed(onDone: (Long) -> Unit, block: () -> T): T {
        val t = System.nanoTime()
        return block().also { onDone((System.nanoTime() - t) / 1_000_000) }
    }

    private fun engines(): Pair<NemotronDiarizer, SttEngine> {
        val d = diar ?: run {
            val gguf = File(modelsDir, GGUF)
            if (!gguf.exists()) throw ModelMissingException(gguf)
            timed({ loadMs["nemotron"] = it }) { NemotronDiarizer(gguf.absolutePath) }.also { diar = it }
        }
        val s = stt ?: timed({ loadMs["senseVoice"] = it }) { SttEngine(SpeechConfig(modelsDir)) }.also { stt = it }
        return d to s
    }

    fun process(samples: FloatArray): DemoResult {
        val (d, s) = engines()
        var diarMs = 0L
        val probs = timed({ diarMs = it }) { d.frameProbs(samples) }
        val segments = SpeakerTurns.probsToSegments(probs, d.numSpeakers, d.frameSec)
        val rate = AudioDecoder.SAMPLE_RATE

        // diar-vad: 화자 구간 → merge_turns → 앞뒤 여유를 붙여 구간마다 STT (PC engines/diar_vad.py)
        var diarVadMs = 0L
        val turns = SpeakerTurns.mergeTurns(segments)
        val chunks = SpeakerTurns.turnClips(turns, samples.size, rate).map { (a, b) -> a.toDouble() / rate to samples.copyOfRange(a, b) }
        val texts = timed({ diarVadMs = it }) { s.transcribeChunks(chunks) }
        val diarVad = turns.zip(texts) { t, r -> Turn(t.start, t.end, t.cluster!! + 1, r.text) }

        // swap: Silero VAD 구간 STT → 화자 구간을 시간으로 맞춰 붙임 (speech-core SpeechProcessor 와 같은 Merge)
        var swapMs = 0L
        val stt = timed({ swapMs = it }) { s.transcribe(samples) }
        val swap = Merge.attachClusters(stt, segments).map { Turn(it.start, it.end, it.cluster!! + 1, it.text) }

        return DemoResult(
            audioSec = samples.size.toDouble() / rate,
            speakers = segments.map { it.cluster }.distinct().size,
            diarizationMs = diarMs,
            loadMs = loadMs.toMap(),
            byMethod = linkedMapOf(Method.SWAP to MethodResult(swap, swapMs), Method.DIAR_VAD to MethodResult(diarVad, diarVadMs)),
        )
    }

    override fun close() {
        stt?.close()
        diar?.close()
    }

    companion object {
        const val GGUF = "Nemotron-3-Diarization.q8_0.gguf"
    }
}
