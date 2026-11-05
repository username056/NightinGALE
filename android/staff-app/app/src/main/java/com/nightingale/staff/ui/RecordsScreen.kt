package com.nightingale.staff.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nightingale.speech.Speaker
import com.nightingale.staff.AppContainer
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
import com.nightingale.staff.ui.theme.OrangeLight
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight
import com.nightingale.staff.ui.theme.White
import kotlinx.coroutines.launch

/** 오늘 기록(읽기 전용) + 지금 근접 방문 상태 */
@Composable
fun RecordsScreen(c: AppContainer) {
    val st by c.store.state.collectAsState()
    val prox by c.proximity.state.collectAsState()
    val rec by c.recorder.state.collectAsState()
    val captures by c.captures.state.collectAsState()
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    val pid = selected ?: st.patients.firstOrNull()?.emrPatientId
    val curVisit = prox.visit
    val visits = st.visits.filter { it.emrPatientId == pid && it.startedAt.isToday() }.sortedByDescending { it.startedAt }
    val drafts = st.drafts.values.filter { it.emrPatientId == pid }.sortedByDescending { it.confirmedAt ?: "" }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("오늘 기록")
        // 근접 방문 상태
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
                Text(rec.message + (rec.last?.let { " · ${it.file.name}" } ?: ""), style = MaterialTheme.typography.bodySmall, color = Gray500)
            }
        }
        if (captures.isNotEmpty()) {
            SectionTitle("음성 처리 ${captures.size}건")
            captures.forEach { CaptureCard(it, st.patient(it.emrPatientId)?.name ?: it.emrPatientId) }
        }
        SectionTitle("환자")
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            st.patients.forEach { p ->
                FilterChip(
                    selected = p.emrPatientId == pid, onClick = { selected = p.emrPatientId },
                    label = { Text("${p.name} · ${p.roomLabel}") }, border = null,
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Gray900, selectedLabelColor = White, containerColor = Gray100, labelColor = Gray700),
                )
            }
        }
        SectionTitle("방문 ${visits.size}건") {
            TextButton(onClick = {
                val id = pid ?: return@TextButton
                scope.launch {
                    try {
                        val vs = c.store.api.todayVisits(id); val ds = c.store.api.todayDrafts(id)
                        ds.forEach { c.store.putDraft(it) }
                        msg = "서버 조회: 방문 ${vs.size}건, 초안 ${ds.size}건"
                    } catch (e: Exception) { msg = "서버 조회 실패: ${e.message}" }
                }
            }) { Text("서버 조회", color = Blue) }
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Gray500, modifier = Modifier.padding(horizontal = PagePadding)) }
        if (visits.isEmpty()) EmptyState("오늘 방문이 없어요")
        visits.forEach { v ->
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${v.startedAt.toTime()} – ${v.endedAt?.toTime() ?: "진행 중"}", style = MaterialTheme.typography.titleSmall, color = Gray900)
                        Text("${v.nurseName} 간호사", style = MaterialTheme.typography.bodySmall, color = Gray700)
                    }
                    Pill(if (v.method == "uwb") "UWB 자동" else v.method, if (v.endedAt == null) GreenLight else Gray100, if (v.endedAt == null) Green else Gray700)
                }
            }
        }
        SectionTitle("기록 ${drafts.size}건")
        if (drafts.isEmpty()) EmptyState("기록이 없어요")
        drafts.forEach { d ->
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.focus, style = MaterialTheme.typography.titleSmall, color = Gray900, modifier = Modifier.weight(1f))
                    if (d.status == "draft") Pill("검토 대기", OrangeLight, Orange) else Pill(draftStatusLabel(d.status) + " " + d.confirmedAt.toTime(), GreenLight, Green)
                }
                Spacer(Modifier.height(8.dp))
                DarLine("D", d.data); DarLine("A", d.action); DarLine("R", d.response)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 방문 녹음 한 건의 처리 상태와 발화 목록 */
@Composable
private fun CaptureCard(v: VisitCapture, patientName: String) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$patientName · ${v.startedAt.toTime()}", style = MaterialTheme.typography.titleSmall, color = Gray900, modifier = Modifier.weight(1f))
            when (v.status) {
                CaptureStatus.DONE -> Pill(v.status.label, GreenLight, Green)
                CaptureStatus.WAITING, CaptureStatus.PROCESSING -> Pill(v.status.label, BlueLight, Blue)
                CaptureStatus.NO_SPEECH -> Pill(v.status.label, Gray100, Gray700)
                CaptureStatus.MODEL_MISSING, CaptureStatus.FAILED -> Pill(v.status.label, RedLight, Red)
            }
        }
        if (v.message.isNotBlank()) Text(v.message, style = MaterialTheme.typography.bodySmall, color = Gray500)
        if (v.lowConfidence) Text("간호사 음성이 등록되지 않아 화자를 추정했습니다", style = MaterialTheme.typography.bodySmall, color = Orange)
        if (v.utterances.isNotEmpty()) Spacer(Modifier.height(8.dp))
        v.utterances.forEach { u ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(speakerLabel(u.speaker), style = MaterialTheme.typography.labelMedium, color = Blue, modifier = Modifier.padding(end = 10.dp))
                Text(u.text, style = MaterialTheme.typography.bodyMedium, color = Gray700)
            }
        }
    }
}

private fun speakerLabel(s: Speaker): String = when (s) {
    Speaker.NURSE -> "간호사"; Speaker.PATIENT -> "환자"; Speaker.OTHER -> "기타"; Speaker.UNKNOWN -> "미상"
}

@Composable
private fun DarLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, style = MaterialTheme.typography.labelMedium, color = Blue, modifier = Modifier.padding(end = 10.dp))
        Text(v, style = MaterialTheme.typography.bodyMedium, color = Gray700)
    }
}
