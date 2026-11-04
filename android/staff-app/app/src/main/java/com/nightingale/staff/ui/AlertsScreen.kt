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
    val selected = st.openEvents.firstOrNull { it.id == openId }
    if (selected != null) {
        BackHandler { onOpen(null) }
        AlertDetail(c, selected) { onOpen(null) }
        return
    }
    val events = st.openEvents.sortedByDescending { it.occurredAt }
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
        }
    }
}

@Composable
private fun AlertDetail(c: AppContainer, e: SafetyEvent, onBack: () -> Unit) {
    val st by c.store.state.collectAsState()
    val p = st.patient(e.emrPatientId)
    val draft = e.draftId?.let { st.drafts[it] }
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
        AppCard(color = BlueLight) {
            Text("기록 초안", style = MaterialTheme.typography.titleSmall, color = Blue)
            Text(draft?.let { "${draftStatusLabel(it.status)} · 초안 탭에서 확인" } ?: "방문 뒤 구술하면 초안이 만들어집니다", style = MaterialTheme.typography.bodyMedium, color = Gray700, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(Modifier.padding(horizontal = PagePadding), color = Gray100)
        Text("기록 초안을 확정하면 이 경보가 닫힙니다.", style = MaterialTheme.typography.bodySmall, color = Gray500, modifier = Modifier.padding(PagePadding))
    }
}
