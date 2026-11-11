package com.nightingale.staff.record

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.nightingale.staff.data.Visit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant

/** m4a(AAC) 16 kHz 모노 64 kbps 로 prepare 까지 한 녹음기. 서버 업로드 허용 형식이라 WAV 대신 쓴다. 실패하면 예외 */
internal fun prepareRecorder(context: Context, file: File): MediaRecorder {
    val r = MediaRecorder(context)
    try {
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(16_000)
        r.setAudioEncodingBitRate(64_000)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        return r
    } catch (e: Exception) {
        runCatching { r.release() }
        throw e
    }
}

/** 녹음 상태. 기록 탭·설정 탭에 그대로 보여 준다 */
data class RecordingState(
    val recording: Boolean = false,
    val visitId: String? = null,
    val emrPatientId: String? = null,
    val startedAtMs: Long? = null,
    val file: String? = null,          // 지금 녹음 중인 파일
    val last: RecordingResult? = null, // 마지막으로 끝난 녹음
    val message: String = "",
)

/** 끝난 녹음 하나. CaptureQueue 가 이 값을 받아서 처리한다 */
data class RecordingResult(
    val visitId: String,
    val emrPatientId: String,
    val file: File,
    val startedAt: String,
    val endedAt: String,
    val durationSec: Long,
    val reason: String,                // out_of_range / timeout / manual / replaced
)

/**
 * 근접 방문 녹음기. ProximityMonitor가 방문을 시작하면 start(), 끝내면 stop()을 부른다.
 *   위치: noBackupFilesDir/recordings/visit-<방문ID>-<시각>.m4a (음성이 기기 백업에 들어가지 않는다)
 *   onRecordingFinished: 녹음이 끝났을 때 호출. CaptureQueue 가 처리하고 원본을 지운다.
 * 아직 안 한 것: 화면이 꺼진 채 오래 녹음하려면 microphone 타입 포그라운드 서비스가 필요하다(2차).
 */
class VisitRecorder(private val context: Context) {
    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()
    var onRecordingFinished: ((RecordingResult) -> Unit)? = null

    private var recorder: MediaRecorder? = null
    private var current: File? = null
    private var startedAt: Instant? = null
    private var visit: Visit? = null
    private val dir = File(context.noBackupFilesDir, "recordings")

    init {
        // 처리 전에 앱이 꺼져 남은 음성. 어느 방문 것인지 알 수 없어 지운다
        dir.listFiles()?.forEach { it.delete() }
    }

    val hasPermission: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** 방문이 시작되면 호출. 이미 녹음 중이면(다른 환자로 바뀜) 먼저 끝낸다 */
    @Synchronized
    fun start(v: Visit): Boolean {
        if (recorder != null) stop("replaced")
        if (!hasPermission) {
            _state.update { it.copy(message = "마이크 권한이 없어 녹음을 못 했습니다") }
            Log.w(TAG, "RECORD_AUDIO not granted"); return false
        }
        dir.mkdirs()
        val now = Instant.now()
        val safeId = v.id.filter { it.isLetterOrDigit() || it == '-' }.removePrefix("visit-")
        val f = File(dir, "visit-$safeId-${now.toEpochMilli()}.m4a")
        val r = try {
            prepareRecorder(context, f).also { it.start() }
        } catch (e: Exception) {
            Log.w(TAG, "start failed", e)
            f.delete()
            _state.update { it.copy(message = "녹음 시작 실패: ${e.message}") }
            return false
        }
        recorder = r; current = f; startedAt = now; visit = v
        _state.update {
            it.copy(recording = true, visitId = v.id, emrPatientId = v.emrPatientId, startedAtMs = now.toEpochMilli(), file = f.name, message = "녹음 중")
        }
        Log.i(TAG, "recording started ${f.name}")
        return true
    }

    /** 방문이 끝나면(멀어짐·시간 초과·수동 중지) 호출. 끝난 녹음을 돌려주고 onRecordingFinished에도 넘긴다 */
    @Synchronized
    fun stop(reason: String = "visit_end"): RecordingResult? {
        val r = recorder ?: return null
        val f = current!!; val v = visit!!; val began = startedAt!!
        recorder = null; current = null; visit = null; startedAt = null
        val ended = Instant.now()
        var ok = true
        try { r.stop() } catch (e: RuntimeException) {
            // 1초도 안 돼 끝나면 stop()이 던진다. 파일은 쓸모없으니 지운다
            Log.w(TAG, "stop: no data", e); ok = false
        } finally { runCatching { r.release() } }
        if (!ok || !f.exists() || f.length() == 0L) {
            f.delete()
            _state.update { it.copy(recording = false, visitId = null, emrPatientId = null, startedAtMs = null, file = null, message = "녹음이 너무 짧아 버림") }
            return null
        }
        val result = RecordingResult(
            visitId = v.id, emrPatientId = v.emrPatientId, file = f,
            startedAt = began.toString(), endedAt = ended.toString(),
            durationSec = (ended.toEpochMilli() - began.toEpochMilli()) / 1000, reason = reason,
        )
        _state.update {
            it.copy(recording = false, visitId = null, emrPatientId = null, startedAtMs = null, file = null, last = result,
                message = "녹음 종료 ${result.durationSec}초 ($reason)")
        }
        Log.i(TAG, "recording stopped ${f.name} ${result.durationSec}s $reason size=${f.length()}")
        onRecordingFinished?.invoke(result)
        return result
    }

    /**
     * 오경보 확인. 현재 녹음을 접수 콜백 없이 끝내고 파일까지 즉시 지운다.
     * match: 지금 녹음이 그 경보 대상일 때만 지운다. 확인과 취소 사이에 다른 환자 녹음으로 바뀌지 않게 같은 잠금 안에서 본다
     */
    @Synchronized
    fun cancel(reason: String = "cancelled", match: (RecordingState) -> Boolean = { true }): Boolean {
        val active = recorder ?: return false
        if (!match(_state.value)) return false
        val file = current
        recorder = null; current = null; visit = null; startedAt = null
        try { active.stop() } catch (_: RuntimeException) {
            // 짧은 녹음은 stop 실패가 정상이다. 아래에서 파일을 지운다.
        } finally { runCatching { active.release() } }
        file?.delete()
        _state.update {
            it.copy(
                recording = false, visitId = null, emrPatientId = null,
                startedAtMs = null, file = null, message = "$reason · 녹음 삭제",
            )
        }
        Log.i(TAG, "recording cancelled ${file?.name} $reason")
        return true
    }

    companion object { private const val TAG = "VisitRecorder" }
}
