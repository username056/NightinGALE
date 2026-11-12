package com.nightingale.staff.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.key
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import com.nightingale.staff.ui.theme.Gray300
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import java.time.Instant
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.R
import com.nightingale.staff.data.Patient
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.CardBorder
import com.nightingale.staff.ui.theme.White
import com.nightingale.staff.ui.theme.Gray100
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.Green
import com.nightingale.staff.ui.theme.Red

private val MapCardShape = RoundedCornerShape(16.dp)

/**
 * 병동 지도. 환자·간호사 위치는 서버(position.updated)가 계산한 m 좌표를 받아 찍는다.
 * 열린 경보가 있는 환자는 빨간색, 위치 상태가 valid가 아니면 회색.
 */
@Composable
fun MapScreen(c: AppContainer) {
    val st by c.store.state.collectAsState()
    val map = c.map
    val alerted = st.openEvents.map { it.emrPatientId }.toSet()
    val markers = st.positions.values.mapNotNull { pos ->
        val x = pos.x ?: return@mapNotNull null
        val y = pos.y ?: return@mapNotNull null
        val u = map.fromMeters(x, y)
        when (pos.targetKind) {
            "nurse_phone" -> MapMarker(u.x, u.y, "간호사", Blue, id = pos.targetId)
            else -> {
                val p = st.patient(pos.emrPatientId)
                val name = p?.name ?: pos.targetId
                val color = when {
                    pos.emrPatientId in alerted -> Red
                    pos.state != "valid" -> Gray500
                    else -> Green
                }
                MapMarker(u.x, u.y, name, color, id = pos.targetId)   // 점 위에는 이름만(침상은 아래 환자 위치 목록에)
            }
        }
    }
    // 위치는 0.5초마다 오므로 마커를 0.5초 동안 직선으로 옮겨 끊기지 않게 보인다(서버_위치계산_설계 5절, 웹과 같은 시간)
    val animated = markers.map { m ->
        key(m.id) {
            val o by animateOffsetAsState(Offset(m.x, m.y), tween(500, easing = LinearEasing), label = "marker-${m.id}")
            m.copy(x = o.x, y = o.y)
        }
    }
    // 'N분 전'이 위치가 안 와도 흘러가도록 30초마다 지금 시각을 새로 읽는다
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(30_000); value = System.currentTimeMillis() }
    }
    // 환자 위치 목록: 경보 중인 환자를 맨 위로. 점 색은 지도 점과 같다
    val patientPositions = st.positions.values.filter { it.targetKind != "nurse_phone" && it.emrPatientId != null }.associateBy { it.emrPatientId }
    val locationRows = st.patients
        .sortedWith(compareByDescending<Patient> { it.emrPatientId in alerted }.thenBy { it.name })
        .map { p ->
            val pos = patientPositions[p.emrPatientId]
            // 지금 구역 · 마지막으로 위치를 받은 때(예: 305호 · 방금 전)
            val where = if (pos?.x == null) "-" else
                listOfNotNull(pos.zoneId?.let { st.zoneLabel(it) ?: it } ?: "-", agoText(pos.measuredAt, now)).joinToString(" · ")
            val color = when {
                p.emrPatientId in alerted -> Red
                pos == null || pos.state != "valid" -> Gray500
                else -> Green
            }
            PatientLocationRow(p.name, "${p.roomLabel} ${p.bedLabel}".trim(), where, color)
        }
    var ward by rememberSaveable { mutableStateOf("2병동") }
    // 환자·위치는 2병동(공통 도면) 것이다. 위치 점과 환자 목록은 2병동에서만 보이고, 1·3병동은 시연용 도면이라 비어 있다
    val wardMap = c.wardMaps.getValue(ward)
    val isPatientWard = wardMap === map
    val wardMarkers = if (isPatientWard) animated else emptyList()
    val wardRows = if (isPatientWard) locationRows else emptyList()
    // 연한 회색 바탕(AppRoot 가 깐다) 위에 지도·환자 위치를 흰 상자로 얹는다. 환자가 많으면 화면을 내려 본다
    Column(Modifier.fillMaxSize()) {
        // 왼쪽: 십자·심전도 선이 붙은 'NightinGALE' 로고, 오른쪽: 병동 고르기. 여백은 다른 화면 제목(ScreenHeader)과 같다
        Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo_full), "NightinGALE")
            Spacer(Modifier.weight(1f))
            WardPicker(ward) { ward = it }
        }
        st.error?.let { Text(it, color = Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = PagePadding, vertical = 4.dp)) }
        Column(Modifier.padding(top = 14.dp).whiteCard()) {
            // 상자 제목: 환자 목록 제목과 같은 크기(아이콘 26dp, titleLarge)
            CardTitle(R.drawable.ic_map, "지도", Modifier.padding(horizontal = 18.dp, vertical = 14.dp))
            // 상자 높이를 도면 비율에 맞춰 빈 공간 없이 감싼다. 병동을 바꾸면 확대·이동 상태를 버리고 새 지도 전체 보기로 시작한다
            key(ward) {
                FloorMapView(
                    map = wardMap, markers = wardMarkers,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).fillMaxWidth().aspectRatio(wardMap.width / wardMap.height),
                )
            }
        }
        // 남은 높이까지만 차지하고, 넘치는 환자는 상자 안에서 스크롤한다
        PatientLocationCard(wardRows, Modifier.weight(1f, fill = false))
        Spacer(Modifier.height(PagePadding))
    }
}

private val Wards = listOf("1병동", "2병동", "3병동")

/** 병동 고르기(1~3병동). 서버와는 연결하지 않고, 고른 병동의 지도(AppContainer.wardMaps)로 바꿔 보여 준다 */
@Composable
private fun WardPicker(ward: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(PillShape).background(White).border(1.dp, Gray300, PillShape)
                .clickable { open = true }.padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(ward, style = MaterialTheme.typography.titleSmall, color = Gray900)
            Spacer(Modifier.width(4.dp))
            Icon(painterResource(R.drawable.ic_expand_more), "병동 고르기", tint = Gray700, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = White) {
            Wards.forEach { w ->
                DropdownMenuItem(
                    text = { Text(w, style = MaterialTheme.typography.bodyMedium, color = if (w == ward) Gray900 else Gray700) },
                    onClick = { onPick(w); open = false },
                )
            }
        }
    }
}

/** ISO 시각 → '방금 전' / 'N분 전' / 'N시간 전'. 읽을 수 없으면 null */
private fun agoText(iso: String, now: Long): String? = try {
    val min = (now - Instant.parse(iso).toEpochMilli()) / 60_000
    when {
        min < 1 -> "방금 전"
        min < 60 -> "${min}분 전"
        else -> "${min / 60}시간 전"
    }
} catch (_: Exception) { null }

/** 둥근 흰 상자(지도·환자 위치 공통) */
private fun Modifier.whiteCard() = padding(horizontal = PagePadding).fillMaxWidth()
    .clip(MapCardShape).background(White).border(1.5.dp, CardBorder, MapCardShape)

/** 흰 상자 제목(지도·환자 목록 공통): 아이콘 26dp + titleLarge 글자 */
@Composable
private fun CardTitle(icon: Int, text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = Gray900, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.titleLarge, color = Gray900)
    }
}

private data class PatientLocationRow(val name: String, val bed: String, val where: String, val dot: Color)

/**
 * 지도 아래 환자 목록(제목 옆에 인원). 이름·배정 침상과 지금 있는 구역.
 * 제목 줄을 누르면 접고 펼친다. 펼친 목록이 상자보다 길면 상자 안에서 스크롤하고 오른쪽에 스크롤바를 그린다
 */
@Composable
private fun PatientLocationCard(rows: List<PatientLocationRow>, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, label = "patient-list-arrow")
    Column(modifier.padding(top = 12.dp).whiteCard()) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CardTitle(R.drawable.ic_person, "환자 목록")
            Spacer(Modifier.width(6.dp))
            Text("${rows.size}명", style = MaterialTheme.typography.titleMedium, color = Gray500)   // 제목(20sp)보다 한 단계 작게(17sp)
            Spacer(Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_expand_more), if (expanded) "접기" else "펼치기", tint = Gray500, modifier = Modifier.size(28.dp).rotate(arrow))
        }
        AnimatedVisibility(expanded) {
            val scroll = rememberScrollState()
            // scrollbar 를 verticalScroll 앞에 두어 보이는 영역 기준으로 그린다
            Column(Modifier.scrollbar(scroll).verticalScroll(scroll).padding(start = 18.dp, end = 18.dp, bottom = 6.dp)) {
                if (rows.isEmpty()) {
                    Text("환자 목록이 없어요", style = MaterialTheme.typography.bodyMedium, color = Gray500, modifier = Modifier.padding(vertical = 10.dp))
                }
                rows.forEachIndexed { i, r ->
                    if (i > 0) HorizontalDivider(color = Gray100)
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PatientAvatar(r.dot)
                        Spacer(Modifier.width(12.dp))
                        // 이름을 크게(17sp), 배정 침상은 그 아래 보통 크기(15sp) 회색
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = MaterialTheme.typography.titleMedium, color = Gray900)
                            if (r.bed.isNotEmpty()) Text(r.bed, style = MaterialTheme.typography.bodyMedium, color = Gray500)
                        }
                        Text(r.where, style = MaterialTheme.typography.bodyMedium, color = Gray700)
                    }
                }
            }
        }
    }
}

/**
 * 환자 프로필: 회색 원 안에 사람 모양(환자 사진은 데이터에 없다).
 * 오른쪽 아래 작은 점이 상태 색(초록 정상 · 빨강 경보 · 회색 신호 없음, 지도 핀과 같다)
 */
@Composable
private fun PatientAvatar(dot: Color) {
    Box(Modifier.size(44.dp)) {
        Box(Modifier.fillMaxSize().background(Gray100, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_person), null, tint = Gray500, modifier = Modifier.size(26.dp))
        }
        Box(Modifier.align(Alignment.BottomEnd).size(14.dp).background(White, CircleShape).padding(2.dp).background(dot, CircleShape))
    }
}

/** 세로 스크롤 영역 오른쪽에 얇은 스크롤바. 내용이 넘칠 때만 보인다 */
private fun Modifier.scrollbar(state: ScrollState) = drawWithContent {
    drawContent()
    val max = state.maxValue
    if (max <= 0 || max == Int.MAX_VALUE) return@drawWithContent
    val viewport = size.height
    val thumbH = (viewport * viewport / (viewport + max)).coerceAtLeast(24.dp.toPx())
    val y = (viewport - thumbH) * state.value / max
    val w = 4.dp.toPx()
    drawRoundRect(Gray300, topLeft = Offset(size.width - w - 6.dp.toPx(), y), size = Size(w, thumbH), cornerRadius = CornerRadius(w / 2))
}
