package com.nightingale.staff.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.R
import com.nightingale.staff.data.SafetyEvent
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.BlueLight
import com.nightingale.staff.ui.theme.Gray100
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.Green
import com.nightingale.staff.ui.theme.GreenLight
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight

/** 열린 경보 목록 → 상세. 도착은 UWB 근접 방문이 시작될 때 서버가 기록한다 */
@Composable
fun AlertsScreen(c: AppContainer, openId: String?, onOpen: (String?) -> Unit) {
    val st by c.store.state.collectAsState()
    val selected = (st.openEvents + st.history).firstOrNull { it.id == openId }
    if (selected != null) {
        BackHandler { onOpen(null) }
        AlertDetail(c, selected) { onOpen(null) }
        return
    }
    val events = st.openEvents.sortedByDescending { it.occurredAt }
    val history = st.history.sortedByDescending { it.occurredAt }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("경보", subtitle = if (events.isEmpty()) "지금 열린 경보가 없어요" else "열린 경보 ${events.size}건")
        if (events.isEmpty()) EmptyState("경보가 오면 소리·진동과 함께 여기에 표시됩니다")
        LazyColumn {
            items(events, key = { it.id }) { e ->
                val p = st.patient(e.emrPatientId)
                val arrived = e.arrivedAt != null
                AppCard(onClick = { onOpen(e.id) }, color = if (arrived) Gray100 else RedLight) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconCircle(R.drawable.ic_bell, if (arrived) Gray500 else Red, androidx.compose.ui.graphics.Color.White)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(eventKindLabel(e.kind), style = MaterialTheme.typography.titleMedium, color = Gray900)
                            Text("${p?.name ?: e.emrPatientId} · ${e.roomLabel ?: st.zoneLabel(e.zoneId) ?: "위치 미상"} ${e.bedLabel ?: ""}", style = MaterialTheme.typography.bodyMedium, color = Gray700)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(e.occurredAt.toTime(), style = MaterialTheme.typography.titleSmall, color = Gray900)
                            Spacer(Modifier.height(4.dp))
                            if (arrived) Pill("도착 ${e.arrivedAt.toTime()}", GreenLight, Green) else Pill("도착 전", RedLight, Red)
                        }
                    }
                }
            }
            if (history.isNotEmpty()) {
                item { SectionTitle("경보 내역 ${history.size}건") }
                items(history, key = { "h-" + it.id }) { e ->
                    val p = st.patient(e.emrPatientId)
                    AppCard(onClick = { onOpen(e.id) }, color = Gray100) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${eventKindLabel(e.kind)} · ${p?.name ?: e.emrPatientId}", style = MaterialTheme.typography.titleSmall, color = Gray900)
                                Text(
                                    e.occurredAt.toDateTime() + (e.result?.let { " · " + if (e.kind == "exit_approach") "확인됨" else if (it == "FALL") "낙상 맞음" else "낙상 아님" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall, color = Gray700,
                                )
                            }
                            Pill(if (e.closedAt != null || e.status == "closed") "종료" else "확인됨", GreenLight, Green)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertDetail(c: AppContainer, e: SafetyEvent, onBack: () -> Unit) {
    val st by c.store.state.collectAsState()
    val p = st.patient(e.emrPatientId)
    val draft = e.draftId?.let { st.drafts[it] }
    // 위험 구역 접근(exit_approach)은 낙상 판정이 없다. 버튼은 "확인" 하나, 서버에는 CHECKED(열림 → 종료, 후처리 초안 없음)로 보낸다
    val approach = e.kind == "exit_approach"
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmMsg by remember { mutableStateOf<String?>(null) }
    // ALM-04 현장 확인. FALL은 CONFIRMED, NOT_FALL·CHECKED는 같은 요청에서 CLOSED까지 처리한다
    fun confirm(result: String) {
        busy = true
        scope.launch {
            confirmMsg = try {
                val r = c.store.api.confirmAlert(e.id, result)
                // 녹음은 낙상 경보의 "낙상 아님"(NOT_FALL)에서만 지운다. 위험 구역 접근 "확인"(CHECKED)은 녹음과 상관없다
                if (result == "NOT_FALL" && e.kind.lowercase().startsWith("fall")) {
                    // 녹음기는 앱에 하나뿐이다. 이 경보 환자(태그) 곁의 녹음일 때만 지운다
                    c.cancelRecordingFor(e, "낙상 아님")
                    c.captures.cancelFollowup(e.id)
                }
                // 실시간 갱신이 응답보다 먼저 올 수 있어, 누른 시점의 e 가 아니라 지금 store 값 위에 응답을 얹는다
                val latest = c.store.state.value.let { s -> (s.openEvents + s.history).firstOrNull { it.id == e.id } } ?: e
                c.store.putEvent(latest.copy(status = r.status.lowercase(), result = r.result ?: result, closedAt = r.closedAt ?: latest.closedAt))
                "현장 확인 결과를 보냈습니다"
            } catch (ex: Exception) { "실패: ${ex.message}" }
            busy = false
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { TextButton(onClick = onBack) { Text("‹ 경보 목록", color = Blue) } }
        Column(Modifier.padding(horizontal = PagePadding)) {
            Pill(eventKindLabel(e.kind), RedLight, Red)
            Spacer(Modifier.height(10.dp))
            Text(p?.name ?: e.emrPatientId, style = MaterialTheme.typography.headlineMedium, color = Gray900)
            Text("${e.roomLabel ?: p?.roomLabel ?: "-"} · ${e.bedLabel ?: p?.bedLabel ?: "-"}" + if (p?.fallHighRisk == true) " · 낙상 고위험" else "", style = MaterialTheme.typography.bodyLarge, color = Gray700)
        }
        Spacer(Modifier.height(10.dp))
        AppCard {
            InfoRow("발생 시각", e.occurredAt.toDateTime())
            InfoRow("발생 위치", st.zoneLabel(e.zoneId) ?: e.zoneId ?: "위치 미상")
            InfoRow("근거", e.evidence)
            InfoRow("알림 수신", "${e.receivedCount}대" + if (e.deliveryFailed) " · 전달 실패" else "", valueColor = if (e.deliveryFailed) Red else Gray900)
        }
        SectionTitle("대응")
        AppCard(color = if (e.arrivedAt == null) RedLight else GreenLight) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (e.arrivedAt == null) "아직 도착 전" else "도착 ${e.arrivedAt.toTime()}", style = MaterialTheme.typography.titleMedium, color = if (e.arrivedAt == null) Red else Green)
                    Text(if (e.arrivedAt == null) "환자 태그에 30 cm 안으로 가면 자동으로 기록됩니다" else "${e.arrivedBy} 간호사", style = MaterialTheme.typography.bodySmall, color = Gray700)
                }
            }
        }
        SectionTitle("현장 확인")
        if (e.result == null && e.closedAt == null) {
            if (approach) {
                Row(Modifier.padding(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("확인", Modifier.weight(1f), enabled = !busy) { confirm("CHECKED") }
                }
            } else {
                // 낙상 맞음 버튼 없음: 녹음이 끝나면 구술이 이 경보의 후속 기록으로 붙고, 대시보드 확정 때 FALL 로 닫힌다
                AppCard(color = BlueLight) {
                    Text("낙상 기록은 녹음 종료 시 이 경보에 자동 연결됩니다.", style = MaterialTheme.typography.bodyMedium, color = Gray700)
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("낙상 아님 · 녹음 삭제", Modifier.fillMaxWidth(), enabled = !busy) { confirm("NOT_FALL") }
                }
            }
        } else {
            AppCard(color = GreenLight) {
                Text(if (approach) "확인됨" else if (e.result == "FALL") "낙상 맞음으로 확인됨" else if (e.result == "NOT_FALL") "낙상 아님으로 확인됨" else "확인됨", style = MaterialTheme.typography.titleSmall, color = Green)
            }
        }
        confirmMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("실패")) Red else Gray500, modifier = Modifier.padding(horizontal = PagePadding, vertical = 4.dp)) }
        if (!approach) AppCard(color = BlueLight) {
            Text("기록 초안", style = MaterialTheme.typography.titleSmall, color = Blue)
            Text(
                if (e.result == "NOT_FALL") "오경보는 후처리 초안 없이 종료됩니다"
                else draft?.let { "${draftStatusLabel(it.status)} · 초안 탭에서 확인" } ?: "방문 뒤 구술하면 초안이 만들어집니다",
                style = MaterialTheme.typography.bodyMedium, color = Gray700, modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(Modifier.padding(horizontal = PagePadding), color = Gray100)
        Text(
            if (approach) (if (e.result != null || e.closedAt != null) "확인되어 경보가 종료되었습니다." else "확인을 누르면 경보가 종료됩니다.")
            else if (e.result == "NOT_FALL") "오경보로 확인되어 경보가 종료되었습니다."
            else if (e.status == "closed") "낙상 후처리 기록이 확정되어 경보가 종료되었습니다."
            else "낙상 후처리 기록 초안을 확정하면 이 경보가 닫힙니다.",
            style = MaterialTheme.typography.bodySmall, color = Gray500, modifier = Modifier.padding(PagePadding),
        )
    }
}
