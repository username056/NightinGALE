package com.nightingale.speech.nemotron

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nightingale.speech.AudioDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// 화자 번호별 글자색 (처음 말한 순서)
private val SPEAKER_COLORS = listOf(Color(0xFF1565C0), Color(0xFFC62828), Color(0xFF2E7D32), Color(0xFF6A1B9A))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val modelsDir = getExternalFilesDir("models")!!
        val recordingsDir = getExternalFilesDir("recordings")!!
        val wavsDir = getExternalFilesDir("wavs")!!
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    DemoScreen(modelsDir, recordingsDir, wavsDir)
                }
            }
        }
    }
}

@Composable
private fun DemoScreen(modelsDir: File, recordingsDir: File, wavsDir: File) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val pipeline = remember { DemoPipeline(modelsDir) }
    val recorder = remember { Recorder() }
    DisposableEffect(Unit) { onDispose { pipeline.close() } }

    var recording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("녹음 버튼을 누르세요. 멈추면 바로 화자 분리 + STT 를 돌립니다") }
    var result by remember { mutableStateOf<DemoResult?>(null) }
    var fileName by remember { mutableStateOf("") }

    fun run(name: String, load: () -> FloatArray) {
        busy = true
        result = null
        fileName = name
        status = "처리 중: $name (처음 한 번은 모델 로딩 포함)"
        scope.launch {
            try {
                val r = withContext(Dispatchers.Default) { pipeline.process(load()) }
                result = r
                status = "완료: $name"
            } catch (e: Throwable) {
                status = "실패: ${e.javaClass.simpleName} ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun startRecording() {
        try {
            recorder.start()
            recording = true
            result = null
            status = "녹음 중… 멈추면 바로 처리합니다"
        } catch (e: Throwable) {
            status = "녹음 실패: ${e.message}"
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startRecording() else status = "마이크 권한이 필요합니다"
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Nemotron 화자 분리 + SenseVoice (swap · diar-vad 비교)", style = MaterialTheme.typography.titleMedium)

        Button(
            onClick = {
                if (recording) {
                    recording = false
                    val f = File(recordingsDir, "rec_${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))}.wav")
                    run(f.name) { recorder.stop(f) }
                } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startRecording()
                } else {
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            colors = if (recording) ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)) else ButtonDefaults.buttonColors(),
        ) { Text(if (recording) "■ 정지하고 처리" else "● 녹음") }

        Text(status, style = MaterialTheme.typography.bodySmall)

        result?.let { r ->
            Text("$fileName · ${"%.1f".format(r.audioSec)}초 · 화자 ${r.speakers}명", fontWeight = FontWeight.Bold)
            Text(
                "Nemotron 화자 분리 ${r.diarizationMs}ms (두 방식 공통)" +
                    r.loadMs.entries.joinToString("", prefix = " · 로딩 ") { "${it.key} ${it.value}ms " },
                style = MaterialTheme.typography.bodySmall,
            )
            for ((method, m) in r.byMethod) {
                Text(
                    "${method.label} · STT ${m.sttMs}ms · 구간 ${m.turns.size}개",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                for (t in m.turns) {
                    Text(
                        "[${"%.1f".format(t.start)}–${"%.1f".format(t.end)}] 화자 ${t.speaker}: ${t.text}",
                        color = SPEAKER_COLORS[(t.speaker - 1) % SPEAKER_COLORS.size],
                    )
                }
            }
        }

        val files: List<File> = (recordingsDir.listFiles().orEmpty().toList() + wavsDir.listFiles().orEmpty().toList())
            .filter { f -> f.extension == "wav" }.sortedByDescending { f -> f.lastModified() }
        if (files.isNotEmpty()) {
            Text("저장된 파일 다시 처리", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            for (f in files.take(10)) {
                OutlinedButton(onClick = { run(f.name) { AudioDecoder.decode(f) } }, enabled = !busy && !recording, modifier = Modifier.fillMaxWidth()) {
                    Text(f.name)
                }
            }
        }
    }
}
