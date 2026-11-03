package com.nightingale.speech.benchmark

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightingale.speech.EmbeddingModel
import com.nightingale.speech.Mode
import com.nightingale.speech.SpeechConfig
import com.nightingale.speech.SttModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private const val NURSE_ID = "bench"

/**
 * adb 로 측정을 바로 시작할 때의 설정 (ai/stt-eval/run_device.py). 예:
 * adb shell am start -S -n com.nightingale.speech.benchmark/.MainActivity --es stt SENSE_VOICE --es wav case01.wav
 *   --es mode DIALOGUE --es embedding RESNET34 --ef cluster 0.5 --ef shift 0.25 --ei repeats 3 --ei threads 4
 * 끝나면 results/last_status.txt 에 "ok <결과 파일>" 또는 "fail <오류>" 를 쓴다.
 */
data class AutoRun(
    val stt: SttModel, val wav: String, val mode: Mode, val embedding: EmbeddingModel,
    val cluster: Float, val shift: Float, val repeats: Int, val threads: Int, val hotwords: Boolean,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bench = Benchmark(this)
        val auto = intent.getStringExtra("stt")?.let {
            AutoRun(
                stt = SttModel.valueOf(it),
                wav = intent.getStringExtra("wav") ?: "",
                mode = Mode.valueOf(intent.getStringExtra("mode") ?: "DIALOGUE"),
                embedding = EmbeddingModel.valueOf(intent.getStringExtra("embedding") ?: "CAMPPLUS"),
                cluster = intent.getFloatExtra("cluster", 0.5f),
                shift = intent.getFloatExtra("shift", 0.25f),
                repeats = intent.getIntExtra("repeats", 3),
                threads = intent.getIntExtra("threads", 4),
                hotwords = intent.getBooleanExtra("hotwords", false),
            )
        }
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) { Screen(bench, auto) }
            }
        }
    }
}

@Composable
private fun <T> Choice(title: String, options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) }) }
    }
}

@Composable
private fun Screen(bench: Benchmark, auto: AutoRun?) {
    val scope = rememberCoroutineScope()
    val wavs = remember { bench.wavsDir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name } }
    val installed = remember { SttModel.entries.filter { File(bench.modelsDir, it.folder).isDirectory } }

    var stt by remember { mutableStateOf(auto?.stt ?: installed.firstOrNull()) }
    var embedding by remember { mutableStateOf(auto?.embedding ?: EmbeddingModel.CAMPPLUS) }
    var cluster by remember { mutableStateOf(auto?.cluster ?: 0.5f) }
    var shift by remember { mutableStateOf(auto?.shift ?: 0.25f) }
    var mode by remember { mutableStateOf(auto?.mode ?: Mode.DIALOGUE) }
    var wav by remember { mutableStateOf(auto?.let { a -> wavs.firstOrNull { it.name == a.wav } } ?: wavs.firstOrNull()) }
    var repeats by remember { mutableStateOf(auto?.repeats ?: 10) }
    var threads by remember { mutableStateOf(auto?.threads ?: 4) }
    var hotwords by remember { mutableStateOf(auto?.hotwords ?: false) }
    var useNurse by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }

    val hotwordsFile = File(bench.modelsDir, "hotwords.txt")

    fun config() = SpeechConfig(
        modelsDir = bench.modelsDir, stt = stt!!, embedding = embedding, numThreads = threads,
        hotwordsFile = hotwordsFile.takeIf { hotwords && stt == SttModel.ZIPFORMER_KO }, clusterThreshold = cluster,
        diarizationWindowShift = shift,
        keepTraceText = true,
    )

    fun run() {
        busy = true
        scope.launch {
            val (text, marker) = withContext(Dispatchers.Default) {
                runCatching {
                    val file = bench.runSeries(config(), wav!!, mode, repeats, NURSE_ID.takeIf { useNurse }) {
                        scope.launch(Dispatchers.Main) { status = it }
                    }
                    (summarize(JSONObject(file.readText())) + "\n저장: ${file.name}") to "ok ${file.name}"
                }.getOrElse { "실패: $it" to "fail $it" }
            }
            File(bench.resultsDir, "last_status.txt").writeText(marker)
            output = text
            status = ""
            busy = false
        }
    }

    LaunchedEffect(auto) {
        if (auto == null) return@LaunchedEffect
        if (stt == null || wav == null) {
            File(bench.resultsDir, "last_status.txt").writeText("fail 모델 또는 wav(${auto.wav}) 없음")
        } else {
            run()
        }
    }

    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("음성 모델 벤치마크", style = MaterialTheme.typography.headlineSmall)
        Text("모델: ${bench.modelsDir}\nwav: ${bench.wavsDir}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        if (installed.isEmpty() || wavs.isEmpty()) {
            Text("모델 폴더나 wav 가 없다. README 의 adb push 순서를 따른다", color = MaterialTheme.colorScheme.error)
        }

        Choice("STT 모델", installed, stt, { it.name }) { stt = it }
        Choice("모드", Mode.entries, mode, { it.name }) { mode = it }
        Choice("화자 임베딩", EmbeddingModel.entries, embedding, { it.name }) { embedding = it }
        Choice("화자 분리 군집 임계값", listOf(0.4f, 0.5f, 0.6f), cluster, { "$it" }) { cluster = it }
        Choice("화자 분리 창 이동 비율", listOf(0.1f, 0.25f, 0.5f), shift, { "$it" }) { shift = it }
        Choice("테스트 wav", wavs, wav, { it.name }) { wav = it }
        Choice("연속 처리 횟수", listOf(1, 3, 10), repeats, { "${it}회" }) { repeats = it }
        Choice("스레드", listOf(2, 4, 6), threads, { "$it" }) { threads = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(hotwords, { hotwords = it }, enabled = stt == SttModel.ZIPFORMER_KO && hotwordsFile.exists())
            Text("핫워드 (Zipformer, models/hotwords.txt)")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(useNurse, { useNurse = it })
            Text("간호사 등록 음성 사용 (등록: ${if (NURSE_ID in bench.store.enrolledIds()) "있음" else "없음"})")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && stt != null && wav != null, onClick = ::run) { Text("실행") }
            Button(enabled = !busy && stt != null && wav != null, onClick = {
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) { runCatching { bench.enroll(config(), NURSE_ID, wav!!) }.getOrDefault(false) }
                    output = if (ok) "${wav!!.name} 로 간호사 음성 등록 (${embedding.name})" else "등록 실패 (음성이 너무 짧거나 모델 없음)"
                    busy = false
                }
            }) { Text("이 wav 로 간호사 등록") }
        }
        if (status.isNotEmpty()) Text(status)
        Text(output, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}

/** 결과 JSON → 화면 요약: 회차별 시간·메모리·발열, 첫 회 발화. */
private fun summarize(j: JSONObject): String = buildString {
    val audio = j.getDouble("audioSec")
    appendLine("${j.getString("device")} (${j.getString("soc")}) · ${j.getString("stt")} · ${j.getString("mode")}")
    appendLine("오디오 %.1fs · 모델 %.0fMB · 로딩 %s".format(audio, j.getLong("sttModelBytes") / 1e6, j.getJSONObject("loadMs")))
    val runs = j.getJSONArray("runs")
    for (i in 0 until runs.length()) {
        val r = runs.getJSONObject(i)
        val ms = r.getLong("totalMs")
        appendLine("#%d %5dms RTF %.2f PSS %4dMB 발열 %d(%.2f) %s".format(
            r.getInt("index"), ms, ms / 1000.0 / audio, r.getLong("peakPssKb") / 1024, r.getInt("thermalStatus"),
            r.getDouble("thermalHeadroom"), r.getJSONObject("timingMs"),
        ))
        if (!r.isNull("error")) appendLine("   ${r.getString("error")}")
    }
    appendLine("배터리 ${j.getInt("batteryLevelBefore")}% → ${j.getInt("batteryLevelAfter")}%, ${j.getInt("chargeUsedMicroAh")}µAh")
    j.optJSONObject("capture")?.getJSONArray("utterances")?.let { u ->
        appendLine("역할 ${j.optString("method")} · 클러스터 ${j.optInt("clusters")} · 낮은 신뢰 ${j.optJSONArray("lowConfidenceSpeakerIndexes")}")
        for (k in 0 until u.length()) {
            val o = u.getJSONObject(k)
            appendLine("[${o.getLong("startMs") / 1000.0}s] ${o.getString("speaker")}: ${o.getString("text")}")
        }
    }
}
