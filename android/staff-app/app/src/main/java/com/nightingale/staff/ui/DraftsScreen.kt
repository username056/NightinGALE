package com.nightingale.staff.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.R
import com.nightingale.staff.data.ApiException
import com.nightingale.staff.data.Draft
import com.nightingale.staff.data.DraftConfirm
import com.nightingale.staff.data.DraftUpdate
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
import com.nightingale.staff.ui.theme.White
import kotlinx.coroutines.launch

/** 초안 목록(검토 대기 먼저) → 수정·확정 */
@Composable
fun DraftsScreen(c: AppContainer, openId: String?, onOpen: (String?) -> Unit) {
    val st by c.store.state.collectAsState()
    val selected = openId?.let { st.drafts[it] }
    if (selected != null) {
        BackHandler { onOpen(null) }
        DraftEdit(c, selected) { onOpen(null) }
        return
    }
    val captures by c.captures.state.collectAsState()
    // 미처리 중 차팅 관련만(환자 지정 필요·검토 대기·EMR 복사 전). 미확인 경보는 경보 탭에 있다
    val chartingPending = st.pending.filter { it.kind != "unconfirmed_event" }
    val linked = captures.mapNotNull { it.draftId }.toSet()   // 위 음성 카드에 같이 보여 주는 기록
    val drafts = st.drafts.values.filter { it.id !in linked }.sortedWith(compareBy<Draft> { it.status != "draft" }.thenByDescending { it.confirmedAt ?: it.id })
    val waiting = drafts.count { it.status == "draft" }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("대화 기록", subtitle = (if (drafts.isEmpty()) "방문 녹음이 끝나면 여기에 쌓입니다" else "서버에 정리된 기록 ${drafts.size}건") + if (chartingPending.isNotEmpty()) " · 미처리 ${chartingPending.size}건" else "")
        LazyColumn {
            item { VisitStatusCards(c) { onOpen(it) } }
            if (chartingPending.isNotEmpty()) item { PendingSection(chartingPending, st) { onOpen(it) } }
            if (drafts.isEmpty()) item { EmptyState("녹음이 끝나면 STT 대화 내용이 위 카드에, 서버가 정리한 기록이 여기에 나옵니다") }
            items(drafts, key = { it.id }) { d ->
                val p = st.patient(d.emrPatientId)
                val pending = d.status == "draft"
                AppCard(onClick = { onOpen(d.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconCircle(R.drawable.ic_edit, if (pending) OrangeLight else GreenLight, if (pending) Orange else Green)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p?.let { "${it.name} · ${it.roomLabel}" } ?: d.emrPatientId.ifBlank { "환자 미정 (태그에 연결된 환자 없음)" }, style = MaterialTheme.typography.titleMedium, color = Gray900)
                            Text(
                                (if (d.source.kind == "event") "경보 기록" else "방문 기록") + " · " + d.focus.ifBlank { if (pending) "서버가 아직 항목을 못 채움 (대화 원문은 눌러서 확인)" else "항목 없음" },
                                style = MaterialTheme.typography.bodyMedium, color = Gray700,
                            )
                        }
                        if (pending) Pill("검토 대기", OrangeLight, Orange) else Pill(draftStatusLabel(d.status), GreenLight, Green)
                    }
                }
            }
        }
    }
}

/** 병동 미처리 목록(GET /api/wards/{id}/pending, S15P31C101-593). 초안이 있는 항목은 눌러서 연다 */
@Composable
private fun PendingSection(items: List<com.nightingale.staff.data.PendingItem>, st: com.nightingale.staff.data.WardState, onOpen: (String) -> Unit) {
    Column {
        SectionTitle("미처리 ${items.size}건")
        items.forEach { it ->
            val label = when (it.kind) {
                "unconfirmed_event" -> "미확인 경보"
                "binding_needed" -> "환자 지정 필요"
                "draft_review" -> "기록 검토 대기"
                "uncopied_record" -> "EMR 복사 전"
                else -> it.kind
            }
            val who = st.patient(it.emrPatientId)?.name ?: it.emrPatientId ?: it.candidates?.firstOrNull()?.name ?: "환자 미정"
            val time = it.occurredAt ?: it.createdAt ?: it.confirmedAt
            AppCard(onClick = it.draftId?.let { id -> { onOpen(id) } }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("$label · $who", style = MaterialTheme.typography.titleSmall, color = Gray900)
                        Text((time.toTime()) + (it.text?.takeIf { t -> t.isNotBlank() }?.let { t -> " · " + t.take(40) } ?: ""), style = MaterialTheme.typography.bodySmall, color = Gray700)
                    }
                    Pill(if (it.kind == "draft_review" || it.kind == "binding_needed") "웹에서 처리" else "확인", OrangeLight, Orange)
                }
            }
        }
    }
}

@Composable
private fun DraftEdit(c: AppContainer, d: Draft, onBack: () -> Unit) {
    val st by c.store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val p = st.patient(d.emrPatientId)
    // 앱은 녹음·STT 기록을 서버(capture·utterance)로 보내기만 한다. 초안 수정·확정은 대시보드(웹)가 한다 → 읽기 전용
    val editable = false
    var focus by remember(d.id, d.version) { mutableStateOf(d.focus) }
    var data by remember(d.id, d.version) { mutableStateOf(d.data) }
    var action by remember(d.id, d.version) { mutableStateOf(d.action) }
    var response by remember(d.id, d.version) { mutableStateOf(d.response) }
    var fallResult by remember(d.id, d.version) { mutableStateOf(d.fallCheckResult) }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun run(block: suspend () -> Draft, done: String) {
        busy = true
        scope.launch {
            try { c.store.putDraft(block()); msg = done }
            catch (e: ApiException) {
                msg = if (e.code == 409) "다른 곳에서 먼저 수정됐어요. 최신 내용을 다시 불러왔습니다" else "실패: ${e.message}"
                if (e.code == 409) try { c.store.putDraft(c.store.api.draft(d.id)) } catch (_: Exception) {}
            } catch (e: Exception) { msg = "실패: ${e.message}" }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { TextButton(onClick = onBack) { Text("‹ 초안 목록", color = Blue) } }
        Column(Modifier.padding(horizontal = PagePadding)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (editable) Pill("검토 대기", OrangeLight, Orange) else Pill(draftStatusLabel(d.status), GreenLight, Green)
                Pill(if (d.source.kind == "event") "경보 기록" else "방문 기록", Gray100, Gray700)
                Pill(if (d.generatedBy == "llm") "AI 작성" else "대체 문장", BlueLight, Blue)
            }
            Spacer(Modifier.height(10.dp))
            Text(p?.name ?: d.emrPatientId, style = MaterialTheme.typography.headlineMedium, color = Gray900)
            Text("${p?.roomLabel ?: ""} · ${p?.bedLabel ?: ""}" + (d.confirmedAt?.let { " · 확정 ${it.toDateTime()}" } ?: ""), style = MaterialTheme.typography.bodyLarge, color = Gray700)
        }
        SectionTitle("구술 원문")
        AppCard { Text(d.dictation, style = MaterialTheme.typography.bodyMedium, color = Gray700) }
        SectionTitle("Focus DAR")
        Column(Modifier.padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppTextField(focus, { focus = it }, "Focus · 초점", enabled = editable)
            AppTextField(data, { data = it }, "Data · 관찰", enabled = editable, minLines = 3)
            AppTextField(action, { action = it }, "Action · 수행", enabled = editable, minLines = 3)
            AppTextField(response, { response = it }, "Response · 반응", enabled = editable, minLines = 2)
        }
        if (d.source.kind == "event") {
            SectionTitle("낙상 확인 결과")
            Row(Modifier.padding(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("actual_fall", "sat_down", "false_alarm").forEach { r ->
                    FilterChip(
                        selected = fallResult == r, onClick = { if (editable) fallResult = r }, enabled = editable,
                        label = { Text(fallResultLabel(r)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Blue, selectedLabelColor = White, containerColor = Gray100, labelColor = Gray700),
                        border = null,
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        if (editable) {
            Row(Modifier.padding(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("저장", Modifier.weight(1f), enabled = !busy) {
                    run({ c.store.api.updateDraft(d.id, DraftUpdate(d.version, focus, data, action, response)) }, "저장했어요")
                }
                PrimaryButton("확정", Modifier.weight(1.4f), enabled = !busy && (d.source.kind != "event" || fallResult != null)) {
                    run({
                        val cur = if (focus != d.focus || data != d.data || action != d.action || response != d.response)
                            c.store.api.updateDraft(d.id, DraftUpdate(d.version, focus, data, action, response)) else d
                        c.store.api.confirmDraft(cur.id, DraftConfirm(cur.version, c.settings.staffId, fallResult))
                    }, "확정했어요. 관련 경보는 닫혔습니다")
                }
            }
        } else {
            Text("앱은 녹음·STT 기록을 서버로 보내기만 해요. 초안 수정·확정·EMR 전송은 대시보드(웹)에서 합니다.", style = MaterialTheme.typography.bodySmall, color = Gray500, modifier = Modifier.padding(horizontal = PagePadding))
        }
        msg?.let { Text(it, color = if (it.startsWith("실패") || it.startsWith("다른")) Red else Green, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(PagePadding)) }
        Spacer(Modifier.height(24.dp))
    }
    LaunchedEffect(d.id) { msg = null }
}
