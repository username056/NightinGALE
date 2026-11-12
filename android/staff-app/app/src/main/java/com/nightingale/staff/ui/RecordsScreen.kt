package com.nightingale.staff.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nightingale.speech.Speaker
import com.nightingale.staff.AppContainer
import com.nightingale.staff.data.Draft
import com.nightingale.staff.record.CaptureStatus
import com.nightingale.staff.record.VisitCapture
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.BlueLight
import com.nightingale.staff.ui.theme.Gray100
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.Green
import com.nightingale.staff.ui.theme.GreenLight
import com.nightingale.staff.ui.theme.Orange
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight

/**
 * 지금 근접 방문·녹음 상태와 방문 녹음의 음성 처리·접수 상태. 대화 기록 탭 맨 위에 붙는다.
 * (예전 "기록" 탭의 방문·기록 목록은 뺐다. 기록은 대화 기록 탭, 경보 내역은 경보 탭에서 본다)
 */
@Composable
fun VisitStatusCards(c: AppContainer, onOpenDraft: (String) -> Unit = {}) {
    val st by c.store.state.collectAsState()
    val prox by c.proximity.state.collectAsState()
    val rec by c.recorder.state.collectAsState()
    val captures by c.captures.state.collectAsState()
    val curVisit = prox.visit

    Column {
        AppCard(color = if (curVisit != null) GreenLight else if (prox.running) BlueLight else Gray100) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            curVisit != null -> "방문 중 · ${st.patient(curVisit.emrPatientId)?.name ?: curVisit.emrPatientId}"
                            prox.running -> "근접 감시 중"
                            else -> "근접 감시 꺼짐"
                        },
                        style = MaterialTheme.typography.titleMedium, color = if (curVisit != null) Green else if (prox.running) Blue else Gray700,
                    )
                    Text(
                        when {
                            curVisit != null -> "시작 ${curVisit.startedAt.toTime()} · ${prox.message}"
                            prox.running -> prox.message + (prox.distanceM?.let { " · %.2f m".format(it) } ?: "")
                            else -> "설정 탭에서 시작하면 30 cm 안 10초에 방문이 자동 기록되고 녹음이 켜집니다"
                        },
                        style = MaterialTheme.typography.bodySmall, color = Gray700,
                    )
                }
                if (rec.recording) {
                    val sec = rec.startedAtMs?.let { (System.currentTimeMillis() - it) / 1000 } ?: 0
                    Pill("● 녹음 %d:%02d".format(sec / 60, sec % 60), RedLight, Red)
                }
            }
            if (!rec.recording && rec.message.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(rec.message, style = MaterialTheme.typography.bodySmall, color = Gray500)
            }
        }
        if (captures.isNotEmpty()) {
            SectionTitle("음성 처리 ${captures.size}건")
            captures.forEach { v ->
                val draft = v.draftId?.let { st.drafts[it] }
                val name = st.patient(v.emrPatientId)?.name ?: st.patient(draft?.emrPatientId)?.name ?: v.emrPatientId.ifBlank { "환자 미정" }
                CaptureCard(v, name, draft, onOpen = { draft?.let { onOpenDraft(it.id) } }) { c.captures.resend(v.id) }
            }
        }
    }
}

/** 방문 녹음 한 건: 폰 STT 대화 내용 + 서버가 정리한 기록(Focus DAR)을 한 카드에 */
@Composable
private fun CaptureCard(v: VisitCapture, patientName: String, draft: Draft?, onOpen: () -> Unit, onResend: () -> Unit) {
    RecordCard(
        title = "$patientName · ${v.startedAt.toTime()}",
        pill = {
            when (v.status) {
                CaptureStatus.DONE, CaptureStatus.SENT -> Pill(v.status.label, GreenLight, Green)
                CaptureStatus.WAITING, CaptureStatus.PROCESSING, CaptureStatus.SENDING -> Pill(v.status.label, BlueLight, Blue)
                CaptureStatus.CANCELLED, CaptureStatus.NO_SPEECH -> Pill(v.status.label, Gray100, Gray700)
                CaptureStatus.MODEL_MISSING, CaptureStatus.FAILED, CaptureStatus.SEND_FAILED -> Pill(v.status.label, RedLight, Red)
            }
        },
        lines = v.utterances.map { speakerLabel(it.speaker) to it.text },
        draft = draft, showCharting = v.status == CaptureStatus.SENT,   // 서버가 정리한 기록은 같은 접수에서 만들어진 것
        onOpen = if (draft != null) onOpen else null,
    ) {
        if (v.message.isNotBlank()) Text(v.message, style = MaterialTheme.typography.bodySmall, color = Gray500)
        if (v.status == CaptureStatus.SEND_FAILED) TextButton(onClick = onResend) { Text("다시 보내기", color = Blue) }
        if (v.lowConfidence) Text("간호사 음성이 등록되지 않아 화자를 추정했습니다", style = MaterialTheme.typography.bodySmall, color = Orange)
    }
}

/**
 * 음성 카드가 없는 서버 기록(앱 데이터가 지워졌거나 다른 폰에서 녹음한 것)도 녹음 직후와 같은 모양으로 보여 준다.
 * 대화 줄은 서버 발화 원문(상세 응답)에서 가져온다
 */
@Composable
fun ServerRecordCard(d: Draft, patientName: String, onOpen: () -> Unit) {
    val lines = d.dictation.lines().filter { it.isNotBlank() }.map { l -> l.substringBefore(": ") to l.substringAfter(": ", l) }
    RecordCard(
        title = patientName + (d.capturedAt?.let { " · ${it.toTime()}" } ?: ""),
        pill = { Pill(CaptureStatus.SENT.label, GreenLight, Green) },
        lines = lines, draft = d, showCharting = true, onOpen = onOpen,
    ) {
        if (lines.isEmpty()) Text("대화 원문을 서버에서 불러오는 중", style = MaterialTheme.typography.bodySmall, color = Gray500)
    }
}

/** 카드 본체: 제목·상태 → 덧붙임(메시지·버튼) → 대화 줄(화자 · 말) → 서버 차팅 */
@Composable
private fun RecordCard(
    title: String, pill: @Composable () -> Unit, lines: List<Pair<String, String>>, draft: Draft?, showCharting: Boolean,
    onOpen: (() -> Unit)?, extra: @Composable ColumnScope.() -> Unit,
) {
    AppCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Gray900, modifier = Modifier.weight(1f))
            pill()
        }
        extra()
        if (lines.isNotEmpty()) Spacer(Modifier.height(8.dp))
        lines.forEach { (who, text) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(who, style = MaterialTheme.typography.labelMedium, color = Blue, modifier = Modifier.padding(end = 10.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = Gray700)
            }
        }
        if (showCharting) ServerChartingSection(draft)
    }
}

/** 서버가 정리한 기록(Focus DAR) 부분. 아직 없으면 정리 대기, AI가 못 채웠으면 그 이유 */
@Composable
private fun ServerChartingSection(draft: Draft?) {
    Column {
        Spacer(Modifier.height(10.dp))
        val filled = draft != null && listOf(draft.focus, draft.data, draft.action, draft.response).any { it.isNotBlank() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("서버 차팅", style = MaterialTheme.typography.titleSmall, color = Gray900, modifier = Modifier.weight(1f))
            when {
                draft == null -> Pill("정리 대기", Gray100, Gray700)
                draft.generationState == "WAITING_PATIENT" -> Pill("환자 지정 필요 (웹)", RedLight, Red)
                draft.generationState == "FAILED" -> Pill("AI 정리 실패", RedLight, Red)
                !filled && draft.generationState == "READY" -> Pill("정리할 항목 없음", Gray100, Gray700)   // AI가 끝났는데 뽑은 항목이 없음(인사만 한 대화 등)
                !filled -> Pill("AI 정리 중", Gray100, Gray700)
                draft.status == "draft" -> Pill("AI 참고본 · 검토 대기 (웹)", GreenLight, Green)
                else -> Pill(draftStatusLabel(draft.status), GreenLight, Green)
            }
        }
        if (filled) {
            Spacer(Modifier.height(4.dp))
            listOf("F" to draft!!.focus, "D" to draft.data, "A" to draft.action, "R" to draft.response).forEach { (k, value) ->
                if (value.isNotBlank()) Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                    Text(k, style = MaterialTheme.typography.labelMedium, color = Blue, modifier = Modifier.padding(end = 10.dp))
                    Text(value, style = MaterialTheme.typography.bodyMedium, color = Gray700)
                }
            }
        } else if (draft != null) {
            Text(
                when (draft.generationState) {
                    "WAITING_PATIENT" -> "태그에 연결된 환자가 없어 정리를 미룹니다. 웹에서 환자를 지정하면 AI가 정리합니다"
                    "FAILED" -> "서버 AI 정리가 실패했어요. 웹에서 다시 생성할 수 있어요"
                    "READY" -> "서버 AI가 대화에서 간호 항목을 찾지 못했어요. 증상·조치를 말하면 채워집니다"
                    else -> "서버 AI가 대화에서 간호 항목을 정리하는 중이에요"
                },
                style = MaterialTheme.typography.bodySmall, color = Gray500,
            )
        }
        if (draft != null && draft.emrPatientId.isBlank()) Text("환자 미정 · 태그에 연결된 환자가 서버에 없음", style = MaterialTheme.typography.bodySmall, color = Orange)
    }
}

private fun speakerLabel(s: Speaker): String = when (s) {
    Speaker.NURSE -> "간호사"; Speaker.PATIENT -> "환자"; Speaker.OTHER -> "기타"; Speaker.UNKNOWN -> "미상"
}
