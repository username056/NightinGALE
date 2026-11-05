package com.nightingale.speech

import com.k2fsa.sherpa.onnx.FastClusteringConfig
import com.k2fsa.sherpa.onnx.OfflineDolphinModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationPyannoteModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

/** 모델 파일이 없을 때. 앱은 모델 배포(README)를 확인하라고 안내한다. */
class ModelMissingException(val file: File) : Exception("모델 파일 없음: $file")

private fun File.need(): String = if (exists()) absolutePath else throw ModelMissingException(this)

/** 폴더에서 패턴에 맞는 파일. int8 을 먼저 고른다 (PC 평가 engines/sherpa_stt.py 와 같은 규칙). */
private fun File.pick(vararg globs: String): String {
    for (g in globs) {
        val re = Regex("^" + g.replace(".", "\\.").replace("*", ".*") + "$")
        val hit = (listFiles() ?: emptyArray()).filter { re.matches(it.name) }
            .sortedWith(compareBy({ !it.name.contains(".int8.") }, { it.name })).firstOrNull()
        if (hit != null) return hit.absolutePath
    }
    throw ModelMissingException(File(this, globs.first()))
}

/** VAD → 구간별 인식. 결과 시각은 녹음 시작 기준 초. */
class SttEngine(private val config: SpeechConfig) : AutoCloseable {
    private val recognizer: OfflineRecognizer
    val modelBytes: Long

    init {
        val d = config.sttDir
        if (!d.isDirectory) throw ModelMissingException(d)
        val used = mutableListOf<String>()
        fun pick(vararg globs: String) = d.pick(*globs).also { used += it }
        val model = OfflineModelConfig(numThreads = config.numThreads)
        val rec = OfflineRecognizerConfig(modelConfig = model)
        when (config.stt) {
            SttModel.SENSE_VOICE -> {
                model.senseVoice = OfflineSenseVoiceModelConfig(
                    model = pick("model*.onnx"), language = "ko", useInverseTextNormalization = true,
                )
                model.tokens = pick("tokens.txt")
            }
            SttModel.ZIPFORMER_KO -> {
                model.transducer = OfflineTransducerModelConfig(
                    encoder = pick("encoder*.onnx"), decoder = pick("decoder*.onnx"), joiner = pick("joiner*.onnx"),
                )
                model.tokens = pick("tokens.txt")
                config.hotwordsFile?.let {
                    rec.decodingMethod = "modified_beam_search"
                    rec.hotwordsFile = it.need()
                    rec.hotwordsScore = 1.5f
                    model.modelingUnit = "bpe"
                    model.bpeVocab = File(d, "bpe.vocab").need() // PC 의 download/엔진이 bpe.model 에서 만든 파일을 함께 넣는다
                }
            }
            SttModel.MOONSHINE_TINY_KO -> {
                model.moonshine = OfflineMoonshineModelConfig(
                    encoder = pick("encoder*.ort", "encoder*.onnx"),
                    mergedDecoder = pick("decoder*.ort", "decoder*.onnx"),
                )
                model.tokens = pick("tokens.txt")
            }
            SttModel.WHISPER_SMALL, SttModel.WHISPER_TURBO -> {
                model.whisper = OfflineWhisperModelConfig(
                    encoder = pick("*-encoder*.onnx"), decoder = pick("*-decoder*.onnx"), language = "ko",
                    task = "transcribe",
                )
                model.tokens = pick("*tokens.txt")
            }
            SttModel.DOLPHIN_SMALL -> {
                model.dolphin = OfflineDolphinModelConfig(model = pick("model*.onnx"))
                model.tokens = pick("tokens.txt")
            }
            SttModel.QWEN3_ASR -> {
                model.qwen3Asr = OfflineQwen3AsrModelConfig(
                    convFrontend = pick("conv_frontend*.onnx"), encoder = pick("encoder*.onnx"),
                    decoder = pick("decoder*.onnx"), tokenizer = File(d, "tokenizer").need(),
                )
            }
        }
        require(config.hotwordsFile == null || config.stt == SttModel.ZIPFORMER_KO) { "${config.stt} 은 핫워드를 지원하지 않는다" }
        modelBytes = used.distinct().sumOf { File(it).length() }
        recognizer = OfflineRecognizer(null, rec)
    }

    /** VAD 구간 목록 (시작 초, 샘플). */
    fun vadChunks(samples: FloatArray): List<Pair<Double, FloatArray>> {
        val p = config.vad
        val silero = SileroVadModelConfig(
            model = config.vadModel.need(), threshold = p.threshold, minSilenceDuration = p.minSilenceSec,
            minSpeechDuration = p.minSpeechSec, maxSpeechDuration = p.maxSpeechSec,
        )
        val vad = Vad(null, VadModelConfig(sileroVadModelConfig = silero, sampleRate = AudioDecoder.SAMPLE_RATE))
        val out = mutableListOf<Pair<Double, FloatArray>>()
        fun drain() {
            while (!vad.empty()) {
                val seg = vad.front()
                out += seg.start.toDouble() / AudioDecoder.SAMPLE_RATE to seg.samples
                vad.pop()
            }
        }
        try {
            val window = silero.windowSize
            var i = 0
            while (i < samples.size) {
                vad.acceptWaveform(samples.copyOfRange(i, minOf(i + window, samples.size)))
                drain()
                i += window
            }
            vad.flush()
            drain()
        } finally {
            vad.release()
        }
        return out
    }

    fun transcribe(samples: FloatArray): List<Segment> = transcribeChunks(vadChunks(samples))

    /** 이미 나눈 구간 (시작 초, 샘플) 마다 인식. VAD 대신 화자 분리 구간을 넣을 때 (diar-vad). */
    fun transcribeChunks(chunks: List<Pair<Double, FloatArray>>): List<Segment> = chunks.map { (start, chunk) ->
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(chunk, AudioDecoder.SAMPLE_RATE)
            recognizer.decode(stream)
            val r = recognizer.getResult(stream)
            val tokens = if (config.stt.hasTokenTimes && r.tokens.size == r.timestamps.size) {
                r.tokens.indices.map { Token(start + r.timestamps[it], r.tokens[it]) }
            } else emptyList()
            // Zipformer 는 result.text 에 띄어쓰기가 빠져 토큰을 이어 붙인다 (PC 와 같음)
            val raw = if (config.stt == SttModel.ZIPFORMER_KO && tokens.isNotEmpty()) tokens.joinToString("") { it.piece } else r.text
            Segment(start, start + chunk.size.toDouble() / AudioDecoder.SAMPLE_RATE, Merge.join(listOf(raw)), tokens = tokens)
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()
}

/** 화자 임베딩. 간호사 음성 등록과 클러스터 대표값에 같은 모델을 쓴다. */
class EmbeddingEngine(config: SpeechConfig) : AutoCloseable {
    val model = config.embedding
    private val extractor = SpeakerEmbeddingExtractor(
        null, SpeakerEmbeddingExtractorConfig(model = config.embeddingModel.need(), numThreads = 2),
    )

    /** 너무 짧으면 null. */
    fun embed(samples: FloatArray): FloatArray? {
        val s = extractor.createStream()
        try {
            s.acceptWaveform(samples, AudioDecoder.SAMPLE_RATE)
            s.inputFinished()
            return if (extractor.isReady(s)) extractor.compute(s) else null
        } finally {
            s.release()
        }
    }

    /** 클러스터 구간 오디오를 긴 것부터 최대 [MAX_CENTROID_SEC] 이어 붙여 임베딩 하나 (PC cluster_embeddings 와 같음). */
    fun clusterEmbeddings(samples: FloatArray, diar: List<Segment>): Map<Int, FloatArray> {
        val out = linkedMapOf<Int, FloatArray>()
        for (c in diar.map { it.cluster!! }.distinct()) {
            val parts = mutableListOf<FloatArray>()
            var total = 0.0
            for (s in diar.filter { it.cluster == c }.sortedBy { it.start - it.end }) {
                if (total >= MAX_CENTROID_SEC) break
                val a = (s.start * AudioDecoder.SAMPLE_RATE).toInt().coerceIn(0, samples.size)
                val b = (s.end * AudioDecoder.SAMPLE_RATE).toInt().coerceIn(a, samples.size)
                parts += samples.copyOfRange(a, b)
                total += s.end - s.start
            }
            val joined = FloatArray(parts.sumOf { it.size })
            var pos = 0
            for (p in parts) {
                p.copyInto(joined, pos)
                pos += p.size
            }
            embed(joined)?.let { out[c] = it } // 너무 짧은 클러스터는 등록 비교에서 빠진다
        }
        return out
    }

    override fun close() = extractor.release()

    companion object {
        const val MAX_CENTROID_SEC = 30.0
    }
}

/** pyannote segmentation + 화자 임베딩 + 임계값 군집. 화자 수를 모르므로 numClusters = -1. */
class DiarizationEngine(config: SpeechConfig) : AutoCloseable {
    private val sd = OfflineSpeakerDiarization(
        null,
        OfflineSpeakerDiarizationConfig(
            // 스레드 수를 주지 않으면 1개로 돈다 (Fold5 71초 녹음에 35초). STT 와 같은 수를 쓴다
            segmentation = OfflineSpeakerSegmentationModelConfig(
                pyannote = OfflineSpeakerSegmentationPyannoteModelConfig(
                    model = config.segmentationModel.need(), windowShiftRatio = config.diarizationWindowShift,
                ),
                numThreads = config.numThreads,
            ),
            embedding = SpeakerEmbeddingExtractorConfig(model = config.embeddingModel.need(), numThreads = config.numThreads),
            clustering = FastClusteringConfig(numClusters = -1, threshold = config.clusterThreshold),
            minDurationOn = 0.3f,
            minDurationOff = 0.5f,
        ),
    )

    fun diarize(samples: FloatArray): List<Segment> =
        sd.process(samples).sortedBy { it.start }.map { Segment(it.start.toDouble(), it.end.toDouble(), "", it.speaker) }

    override fun close() = sd.release()
}
