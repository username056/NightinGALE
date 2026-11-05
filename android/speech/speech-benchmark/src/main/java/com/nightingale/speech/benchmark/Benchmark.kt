package com.nightingale.speech.benchmark

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import com.nightingale.speech.CaptureOutcome
import com.nightingale.speech.Mode
import com.nightingale.speech.NurseVoiceStore
import com.nightingale.speech.SpeechConfig
import com.nightingale.speech.SpeechProcessor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

/**
 * Fold5 벤치마크 (기획서 Phase B). 같은 wav 를 [repeats] 번 연속 처리해 시간·메모리·발열·배터리를 기록한다.
 *
 * - 결과: getExternalFilesDir("results")/<시각>-<모델>-<wav>.json. adb pull 로 PC 에 옮겨
 *   ai/stt-eval/compare_device.py 로 PC 결과와 텍스트를 맞춰 본다
 * - 원본 wav 는 지우지 않는다 (deleteAudio = false)
 */
class Benchmark(private val context: Context) {
    val modelsDir: File = context.getExternalFilesDir("models")!!
    val wavsDir: File = context.getExternalFilesDir("wavs")!!
    val resultsDir: File = context.getExternalFilesDir("results")!!
    val store = NurseVoiceStore(context)

    data class Run(
        val index: Int,
        val totalMs: Long,
        val timingMs: Map<String, Long>,
        val peakPssKb: Long,
        val thermalStatus: Int,
        val thermalHeadroom: Float,
        val outcome: CaptureOutcome,
    )

    /** 처리 중 PSS 를 200ms 마다 재서 최대값을 남긴다. Debug.getPss 는 수 ms 걸려 더 자주 재지 않는다. */
    private class PssSampler : AutoCloseable {
        @Volatile var peakKb = Debug.getPss()
        @Volatile private var running = true
        private val t = thread(name = "pss-sampler", isDaemon = true) {
            while (running) {
                peakKb = maxOf(peakKb, Debug.getPss())
                Thread.sleep(200)
            }
        }

        override fun close() {
            running = false
            t.join(500)
            peakKb = maxOf(peakKb, Debug.getPss())
        }
    }

    private val power = context.getSystemService(PowerManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)

    fun runSeries(
        config: SpeechConfig,
        wav: File,
        mode: Mode,
        repeats: Int,
        nurseId: String?,
        onProgress: (String) -> Unit,
    ): File {
        val chargeBefore = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val levelBefore = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val pssBefore = Debug.getPss()
        val runs = mutableListOf<Run>()
        var modelBytes = 0L
        val processor = SpeechProcessor(config, store)
        val seriesStart = SystemClock.elapsedRealtime()
        try {
            onProgress("모델 로딩")
            processor.warmUp(mode)
            modelBytes = processor.sttModelBytes ?: 0 // close() 뒤에는 엔진이 없어 여기서 읽는다
            for (i in 1..repeats) {
                onProgress("$i / $repeats 처리 중")
                val sampler = PssSampler()
                val t = SystemClock.elapsedRealtime()
                val outcome = processor.process(wav, mode, Instant.now(), nurseId, deleteAudio = false)
                val total = SystemClock.elapsedRealtime() - t
                sampler.close()
                runs += Run(i, total, outcome.trace.timingMs, sampler.peakKb, power.currentThermalStatus,
                    power.getThermalHeadroom(0), outcome)
                if (outcome is CaptureOutcome.Failed) break
            }
        } finally {
            processor.close()
        }
        val chargeAfter = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)

        val first = runs.firstOrNull()?.outcome
        val json = JSONObject()
            .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("soc", Build.SOC_MODEL)
            .put("sdk", Build.VERSION.SDK_INT)
            .put("wav", wav.name)
            .put("mode", mode.name)
            .put("stt", config.stt.name)
            .put("embedding", config.embedding.name)
            .put("clusterThreshold", config.clusterThreshold.toDouble())
            .put("windowShift", config.diarizationWindowShift.toDouble())
            .put("numThreads", config.numThreads)
            .put("hotwords", config.hotwordsFile != null)
            .put("audioSec", first?.trace?.audioSec ?: 0.0)
            .put("loadMs", JSONObject(processor.loadMs as Map<*, *>))
            .put("sttModelBytes", modelBytes)
            .put("pssBeforeKb", pssBefore)
            .put("seriesMs", SystemClock.elapsedRealtime() - seriesStart)
            .put("batteryLevelBefore", levelBefore)
            .put("batteryLevelAfter", battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
            // 충전 중이거나 기기가 지원하지 않으면 의미 없는 값(음수, Integer.MIN_VALUE)이 나온다
            .put("chargeUsedMicroAh", chargeBefore - chargeAfter)
            .put("runs", JSONArray(runs.map { r ->
                JSONObject()
                    .put("index", r.index)
                    .put("totalMs", r.totalMs)
                    .put("timingMs", JSONObject(r.timingMs as Map<*, *>))
                    .put("peakPssKb", r.peakPssKb)
                    .put("thermalStatus", r.thermalStatus)
                    .put("thermalHeadroom", r.thermalHeadroom.toDouble())
                    .put("outcome", r.outcome::class.simpleName)
                    .put("error", (r.outcome as? CaptureOutcome.Failed)?.error?.toString())
            }))
        if (first is CaptureOutcome.Success) {
            json.put("capture", first.result.toJson())
                .put("lowConfidenceSpeakerIndexes", JSONArray(first.result.lowConfidenceSpeakerIndexes))
                .put("method", first.trace.method?.name)
                .put("clusters", first.trace.clusters)
                .put("diarizer", first.trace.diarizer?.name)
        }

        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val out = File(resultsDir, "$stamp-${config.stt.name}-${wav.nameWithoutExtension}.json")
        out.writeText(json.toString(1))
        return out
    }

    /** wavs/ 의 파일 하나를 등록 음성으로 쓴다. 벤치마크라 원본은 복사본으로 넘겨 지워지지 않게 한다. */
    fun enroll(config: SpeechConfig, nurseId: String, wav: File): Boolean {
        val copy = File(context.cacheDir, "enroll-${wav.name}")
        wav.copyTo(copy, overwrite = true)
        return SpeechProcessor(config, store).use { it.enrollNurse(nurseId, copy) }
    }
}
