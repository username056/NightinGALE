package com.nightingale.staff.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Velocity
import androidx.compose.material3.IconButton
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.activity.compose.BackHandler
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.R
import com.nightingale.staff.data.SafetyEvent
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.Gray100
import com.nightingale.staff.ui.theme.Gray200
import com.nightingale.staff.ui.theme.Gray300
import com.nightingale.staff.ui.theme.Navy
import com.nightingale.staff.ui.theme.Yellow
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight
import com.nightingale.staff.ui.theme.YellowLight
import com.nightingale.staff.ui.theme.SectionBackground
import com.nightingale.staff.ui.theme.White

/** 경보 목록 위 탭. 읽음 = 이 폰에서 상세를 한 번이라도 열어 본 경보(Settings.readAlertIds) */
/** 알림 목록 위 탭. 미확인 = 현장 확인 전(열린 알림), 확인 = 현장 확인 후(알림 내역). 읽었는지와는 상관없다 */
private enum class AlertFilter(val label: String) { ALL("전체"), UNCHECKED("미확인"), CHECKED("확인") }

/** 열린 경보 목록 → 상세. 도착은 UWB 근접 방문이 시작될 때 서버가 기록한다 */
@Composable
fun AlertsScreen(c: AppContainer, readIds: Set<String>, onOpen: (String?) -> Unit) {
    val st by c.store.state.collectAsState()
    // 탭 하나가 한 페이지. 위 탭을 누르거나 목록을 좌우로 쓸어넘기면 전체·미확인·확인이 바뀐다(순서 그대로, 끝에서 더 넘기지 않는다)
    val pager = rememberPagerState { AlertFilter.entries.size }
    val pagerScope = rememberCoroutineScope()
    val openIds = st.openEvents.mapTo(HashSet()) { it.id }
    Column(Modifier.fillMaxSize()) {
        // 제목 아래에 탭 줄을 둔다(바탕은 화면과 같은 연회색). 첫 카드는 홈 지도 상자보다 아래에 온다
        Text("알림", style = MaterialTheme.typography.headlineMedium, color = Gray900, modifier = Modifier.padding(start = PagePadding, top = 18.dp, bottom = 12.dp))
        AlertFilterTabs(AlertFilter.entries[pager.targetPage]) { f -> pagerScope.launch { pager.animateScrollToPage(f.ordinal) } }
        Spacer(Modifier.height(9.dp))   // 탭 줄과 첫 카드 사이 14dp(카드 자체 위 여백 5dp 포함), 홈 상자 사이 간격과 같다
        HorizontalPager(pager, Modifier.fillMaxSize(), verticalAlignment = Alignment.Top) { page ->
            val filter = AlertFilter.entries[page]
            // 미확인 탭은 열린 알림만, 확인 탭은 알림 내역만, 전체는 둘을 나누지 않고 발생 시각 순으로 한 목록에 섞는다
            val alerts = when (filter) {
                AlertFilter.ALL -> st.openEvents + st.history
                AlertFilter.UNCHECKED -> st.openEvents
                AlertFilter.CHECKED -> st.history
            }.distinctBy { it.id }.sortedByDescending { it.occurredAt }
            // 빈 페이지도 화면 전체에서 쓸어넘길 수 있게 페이지를 꽉 채운다
            Column(Modifier.fillMaxSize()) {
                if (alerts.isEmpty()) EmptyState(
                    when (filter) {
                        AlertFilter.ALL -> "알림이 오면 소리·진동과 함께 여기에 표시됩니다"
                        AlertFilter.UNCHECKED -> "현장 확인 전인 알림이 없어요"
                        AlertFilter.CHECKED -> "현장 확인한 알림이 없어요"
                    },
                )
                LazyColumn(Modifier.fillMaxSize()) {
                    items(alerts, key = { it.id }) { e ->
                        val p = st.patient(e.emrPatientId)
                        // 카드는 종류와 상관없이 테두리 없는 흰 상자. 현장 확인 전이면 종류 아이콘, 확인했으면 체크 아이콘
                        // 높이 75dp: 내용(아이콘·두 줄 글자) 약 44dp + 위아래 여백 15.5dp씩
                        // 현장 확인을 마친 알림은 비활성처럼: 카드 바탕을 흰색보다 살짝 회색(화면 바탕보다는 밝아 구분된다)으로, 내용은 반쯤 흐리게.
                        // 눌러서 상세를 여는 것은 그대로다
                        val done = e.id !in openIds
                        AppCard(onClick = { onOpen(e.id) }, color = if (done) DoneCardColor else White, bordered = false, verticalPadding = 15.5.dp) {
                            Row(Modifier.alpha(if (done) 0.45f else 1f), verticalAlignment = Alignment.CenterVertically) {
                                if (e.id in openIds) {
                                    AlertKindIcon(e.kind)
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(eventKindLabel(e.kind), style = MaterialTheme.typography.titleMedium, color = Gray900)
                                        Text("${p?.name ?: e.emrPatientId} · ${e.roomLabel ?: c.zoneLabel(st, e.zoneId) ?: "위치 미상"} ${e.bedLabel ?: ""}", style = MaterialTheme.typography.bodyMedium, color = Gray700)
                                    }
                                    // 오른쪽: 읽음 여부(작은 글자, 바탕 없이. 안 읽음은 빨강, 읽음은 회색) 아래 발생 시각
                                    val read = e.id in readIds
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(if (read) "읽음" else "안 읽음", style = MaterialTheme.typography.labelMedium, color = if (read) Gray500 else Red)
                                        Spacer(Modifier.height(2.dp))
                                        Text(e.occurredAt.toTime(), style = MaterialTheme.typography.titleSmall, color = Gray900)
                                    }
                                } else {
                                    // 현장 확인을 마친 알림: 확인 버튼 색(Blue) 원 안에 흰 체크(다른 카드 아이콘 원과 같은 44dp, 알림 상세의 확인 표시와 같은 모양),
                                    // 종류 이름·환자 이름 두 줄, 오른쪽에 현장 확인 날짜·시각(모르면 종료 시각).
                                    // 낙상 맞음은 웹에서 초안을 확정할 때까지 종료 시각이 없어, 종료 시각만 보면 비어 보였다
                                    IconCircle(R.drawable.ic_check, Blue, White)
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(eventKindLabel(e.kind), style = MaterialTheme.typography.titleMedium, color = Gray900)
                                        Text(p?.name ?: e.emrPatientId, style = MaterialTheme.typography.bodyMedium, color = Gray700)
                                    }
                                    (e.confirmedAt ?: e.closedAt)?.let { Text(it.toDateTime(), style = MaterialTheme.typography.bodyMedium, color = Gray700) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 전체·미확인·확인 탭. 연회색 화면 바탕 위에 둥근 버튼 세 개를 20dp씩 띄워 둔다.
 * 고른 탭은 남색(로고 글자 색)으로 채우고 흰 굵은 글자, 나머지는 흰 바탕·회색 테두리·회색 글자. 글자는 환자 이름과 같은 17sp
 */
@Composable
private fun AlertFilterTabs(selected: AlertFilter, onSelect: (AlertFilter) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PagePadding, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        AlertFilter.entries.forEach { f ->
            val on = f == selected
            Text(
                f.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                color = if (on) White else Gray700,
                modifier = Modifier.clip(PillShape).background(if (on) Navy else White)
                    .border(1.dp, if (on) Navy else Gray300, PillShape)
                    .clickable { onSelect(f) }.padding(horizontal = 16.dp, vertical = 5.dp),
            )
        }
    }
}

/**
 * 알림 종류별 왼쪽 아이콘 원. 낙상은 빨간 원에 넘어지는 사람, 위험 구역 접근은 노란 원에 경고 삼각형(노랑 위라 아이콘은 진한 색).
 * 알림 목록 카드와 새 알림 배너(AppRoot)가 같이 쓴다
 */
@Composable
fun AlertKindIcon(kind: String) {
    when (kind) {
        "exit_approach" -> IconCircle(R.drawable.ic_exit_approach, Yellow, Gray900)
        "fall", "fall_suspected" -> IconCircle(R.drawable.ic_fall, Red, White)
        else -> IconCircle(R.drawable.ic_bell, Gray500, White)   // 예전 패턴 변화 경보 등
    }
}

/** 알림 상세 맨 위 띠 색. 낙상 의심은 연분홍, 위험 구역 접근은 연노랑(새 알림 팝업 바탕과 같다). 그 밖의 예전 종류는 띠 없이 회색 바탕 */
private fun alertBandColor(kind: String?): Color = when (kind) {
    "exit_approach" -> YellowLight
    "fall", "fall_suspected" -> RedLight
    else -> SectionBackground
}

@Composable
private fun AlertDetail(
    c: AppContainer, e: SafetyEvent, showClose: () -> Boolean, onClose: () -> Unit,
    onPeekMeasured: (Int) -> Unit, topInsetPx: () -> Int, sheetScroll: NestedScrollConnection, contentScroll: ScrollState,
) {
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
        if (busy) return   // 보내는 중 두 번 누름 막기(버튼은 회색으로 바꾸지 않는다)
        busy = true
        scope.launch {
            confirmMsg = try {
                val r = c.store.api.confirmAlert(e.id, result)
                // 종료 시점과 무관하게 같은 대상의 진행 중 녹음과 이미 묶인 후속 대기를 함께 지운다.
                if (result == "NOT_FALL" && e.kind.lowercase().startsWith("fall")) {
                    c.cancelRecordingFor(e, "낙상 아님")
                    c.captures.cancelFollowup(e.id)
                }
                // 실시간 갱신이 응답보다 먼저 올 수 있어, 누른 시점의 e 가 아니라 지금 store 값 위에 응답을 얹는다
                val latest = c.store.state.value.let { s -> (s.openEvents + s.history).firstOrNull { it.id == e.id } } ?: e
                c.store.putEvent(latest.copy(status = r.status.lowercase(), result = r.result ?: result, closedAt = r.closedAt ?: latest.closedAt, confirmedAt = r.confirmedAt ?: latest.confirmedAt))
                null   // 성공하면 따로 문구 없이 카드 오른쪽 '확인됨'으로 보인다
            } catch (ex: Exception) { "실패: ${ex.message}" }
            busy = false
        }
    }
    // 라벨 묶음 폭 = 가장 긴 라벨('발생 시각'·'도착 시간') 폭. 묶음을 프로필 원 가운데에 두고 짧은 라벨도 같은 왼쪽 선에서 시작한다.
    // 환자 정보 카드와 대응 카드가 같은 폭을 써서 두 카드의 라벨·값이 같은 세로선에 온다
    val labelStyle = MaterialTheme.typography.bodyLarge
    val measurer = rememberTextMeasurer()
    val labelWidth = with(LocalDensity.current) {
        listOf("발생 시각", "발생 위치", "사유", "도착 시간", "간호사").maxOf { measurer.measure(it, labelStyle).size.width }.toDp() + 1.dp   // 1dp: px→dp 반올림으로 줄이 넘어가지 않게
    }
    // 위는 알림 종류 색 띠 위 흰 카드(환자·발생 정보), 아래는 연한 회색 바탕 위 흰 카드(현장 확인·대응·기록 초안).
    // 시트 높이는 늘 화면 높이(AlertDetailSheet). 끌기는 [sheetScroll]이 먼저 받아 시트 위치를 옮기고, 남는 움직임만 내용을 스크롤한다
    Column(Modifier.fillMaxSize().background(SectionBackground).nestedScroll(sheetScroll).verticalScroll(contentScroll)) {
        // 색 띠가 흰 카드 전체를 감싼다. 카드 아래 띠 여백은 카드 바깥 여백 5dp + 15dp = 20dp(좌우 여백과 같다)
        Column(Modifier.background(alertBandColor(e.kind)).padding(bottom = 15.dp)) {
            // 시트 윗변이 상태 표시줄 아래로 올라올수록 그만큼 내용을 내려, 전체 화면에서 손잡이가 시계·배터리 아이콘에 가리지 않게 한다.
            // 시트 위치는 매 프레임 바뀌므로 화면 구성이 아니라 배치 단계에서만 읽는다(상세 전체를 다시 그리지 않게)
            Spacer(
                Modifier.fillMaxWidth().layout { m, cs ->
                    val h = topInsetPx()
                    val pl = m.measure(cs.copy(minHeight = h, maxHeight = h))
                    layout(pl.width, h) { pl.place(0, 0) }
                },
            )
            // 가운데 시트 손잡이(40×4dp, 끌어올리고 내릴 수 있다는 표시), 오른쪽 끝 X 닫기 버튼(누르는 칸 48dp, 손잡이와 같은 연한 회색).
            // X는 전체 화면으로 펼쳤을 때만 보인다(처음 접힌 높이에서는 없다). 줄 높이는 X가 없어도 48dp 그대로
            Box(Modifier.fillMaxWidth().height(48.dp)) {
                Box(Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(width = 40.dp, height = 4.dp).background(Gray300, PillShape))
                if (showClose()) IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_close), "닫기", tint = Gray300)
                }
            }
            // 흰 카드 하나: 위는 환자(왼쪽 얼굴 - 사진 데이터가 없어 회색 원 안 사람 모양, 오른쪽에 이름·병실·침상·특이사항을 한 줄씩),
            // 회색 구분선 아래는 발생 시각·위치·사유(서버 evidence). 알림 수신(받은 폰 수)은 실제 서버가 보내지 않아(앱 수신 확인 없음) 웹처럼 빼 둔다
            AppCard(bordered = false) {
                // 아래 InfoRow 와 같은 0.9 : 1.6 비율로 나눠, 환자 정보 글자가 '11월 13일…' 값 글자와 같은 세로선에서 시작한다
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(0.9f)) {
                        Box(Modifier.size(80.dp).background(Gray100, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_person), null, Modifier.size(46.dp), tint = Gray500)
                        }
                    }
                    Column(Modifier.weight(1.6f)) {
                        Text(p?.name ?: e.emrPatientId, style = MaterialTheme.typography.headlineSmall, color = Gray900)
                        Spacer(Modifier.height(4.dp))
                        Text("${e.roomLabel ?: p?.roomLabel ?: "-"} · ${e.bedLabel ?: p?.bedLabel ?: "-"}", style = MaterialTheme.typography.bodyLarge, color = Gray700)
                        if (p?.fallHighRisk == true) {
                            Spacer(Modifier.height(6.dp))   // 병실·침상 줄과 특이사항 줄 사이
                            Text("낙상 고위험", style = MaterialTheme.typography.bodyLarge, color = Red)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 16.dp), color = Gray200)
                InfoRow("발생 시각", e.occurredAt.toDateTime(), labelWidth)
                InfoRow("발생 위치", c.zoneLabel(st, e.zoneId) ?: e.zoneId ?: "위치 미상", labelWidth)
                // 위험 구역 접근 사유("관계자 외 출입 금지 출입문 2.1 m 접근", 서버 ApproachAlertWriter 문구)는 거리 앞에서 줄을 바꿔
                // '…출입문' / '2.1 m 접근' 두 줄로 보인다. 다른 사유는 그대로.
                // 사유가 비면 줄을 숨긴다(진짜 서버는 낙상 경보 사유를 보내지 않고, 경보 목록으로 받은 경보에도 사유가 없다)
                if (e.evidence.isNotBlank()) InfoRow("사유", e.evidence.replace(Regex("""\s+(?=\d+(\.\d+)?\s*m 접근$)"""), "\n"), labelWidth)
            }
        }
        Spacer(Modifier.height(10.dp))
        // 아래 카드(현장 확인·대응·기록 초안)도 위 환자 카드처럼 테두리 없는 흰 상자. 현장 확인을 맨 위에 두고,
        // 이 카드 아래 끝까지를 시트 접힌 높이로 써서 처음 열었을 때 확인 버튼이 보인다
        // 맨 위 상태 표시줄 여백(시트 위치에 따라 바뀜)은 빼고 잰다. 안 빼면 시트가 움직일 때마다 접힌 자리가 바뀌어 시트가 끌려가지 않는다
        AppCard(Modifier.onGloballyPositioned { onPeekMeasured(it.boundsInParent().bottom.toInt() - topInsetPx()) }, bordered = false) {
            // 확인 전후로 제목 줄(28dp, 체크 원 높이)은 같은 자리에 두고, 확인되면 버튼은 접히며 흐려지고 오른쪽에 체크 원이 커지며 나타난다.
            // 처음 열 때 이미 확인된 알림이면 움직임 없이 체크만 보인다(AnimatedVisibility 는 처음 값으로는 움직이지 않는다).
            // 시트 접힌 높이는 처음 잰 값으로 고정이라(AlertDetailSheet) 카드가 줄어도 시트는 그대로다
            val done = e.result != null || e.closedAt != null
            Row(Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("현장 확인", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Gray900)
                // 확인 버튼과 같은 색(Blue) 원 안 흰 체크(글자 없이). 앱 확인·웹에서 낙상으로 확정해 닫힌 것 모두 같다
                AnimatedVisibility(done, enter = fadeIn(tween(220, delayMillis = 120)) + scaleIn(tween(260, delayMillis = 120), initialScale = 0.5f)) {
                    IconCircle(R.drawable.ic_check, Blue, White, size = 28)
                }
            }
            AnimatedVisibility(!done, exit = fadeOut(tween(150)) + shrinkVertically(tween(280), shrinkTowards = Alignment.Top)) {
                // 제목 줄 28dp + 8dp = 예전 제목(24dp) + 아래 여백 12dp 와 같은 자리에서 버튼이 시작한다.
                // 높이 40dp(공통 버튼 52dp보다 낮게): 시트가 절반 높이일 때 화면 아래 끝에 덜 붙도록.
                // 보내는 동안에도 버튼을 회색(비활성)으로 바꾸지 않는다(응답이 빠르면 회색이 깜빡였다 접혀 보인다). 두 번 누름은 confirm 이 막는다
                Column(Modifier.padding(top = 8.dp)) {
                    if (approach) {
                        // 위험 구역 접근은 낙상 판정이 없어 "확인" 하나(CHECKED: 바로 종료)
                        PrimaryButton("확인", Modifier.fillMaxWidth().height(40.dp)) { confirm("CHECKED") }
                    } else {
                        // 낙상 계열은 두 칸. 왼쪽 낙상 아님(NOT_FALL: 바로 종료, 그 방문 녹음·후속 초안 삭제, 회색),
                        // 오른쪽 낙상 맞음(FALL: 확인됨으로 바뀌고 녹음·구술은 후속 기록으로 이어져 웹에서 초안을 확정하면 닫힌다, 파란색)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton("낙상 아님", Modifier.weight(1f).height(40.dp)) { confirm("NOT_FALL") }
                            PrimaryButton("낙상 맞음", Modifier.weight(1f).height(40.dp)) { confirm("FALL") }
                        }
                    }
                }
            }
            confirmMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("실패")) Red else Gray500, modifier = Modifier.padding(top = 8.dp)) }
        }
        AppCard(bordered = false) {
            CardHeading("대응")
            if (e.arrivedAt == null) {
                Text("아직 도착 전", style = MaterialTheme.typography.titleMedium, color = Red)
                Text("환자 태그에 1 m 안으로 가면 자동으로 기록됩니다", style = MaterialTheme.typography.bodySmall, color = Gray700)
            } else {
                // 도착 뒤: '도착 시간 03:04' / '간호사 홍길동' 두 줄. 환자 정보 카드의 발생 시각·위치·사유 줄과 같은 InfoRow(글자·색·간격·위치 같음)
                InfoRow("도착 시간", e.arrivedAt.toTime(), labelWidth)
                // 서버는 간호사 EMR staffId(N-001)를 보낸다. 내 staffId면 로그인 때 받은 내 이름으로, 다른 간호사는 이름을 알 수 없어 받은 값 그대로
                InfoRow("간호사", e.arrivedBy?.let { if (it == c.settings.staffId) c.settings.staffName else it } ?: "-", labelWidth)
            }
        }
        if (!approach) AppCard(bordered = false) {
            CardHeading("기록 초안")
            Text(
                if (e.result == "NOT_FALL") "후처리 초안 없이 종료됩니다"
                else draft?.let { "${draftStatusLabel(it.status)} · 웹 대시보드에서 확인" } ?: "방문 뒤 구술하면 초안이 만들어집니다",   // 대화 기록 탭을 없애 초안은 웹에서 본다
                style = MaterialTheme.typography.bodyMedium, color = Gray700,
            )
        }
        Text(
            if (e.result == null && e.closedAt == null) {
                if (approach) "확인을 누르면 알림이 종료됩니다."
                else "낙상 아님은 바로 종료되고, 낙상 맞음은 기록 초안을 확정하면 종료됩니다."
            }
            else if (approach || e.result == "NOT_FALL") "확인되어 알림이 종료되었습니다."
            else if (e.status == "closed") "낙상 후처리 기록이 확정되어 알림이 종료되었습니다."
            else "낙상 후처리 기록 초안을 확정하면 이 알림이 닫힙니다.",
            // 맨 아래 안내 문구는 가운데 정렬
            style = MaterialTheme.typography.bodySmall, color = Gray500, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(PagePadding),
        )
        // 시트는 아래 내비게이션 바 뒤까지 깔리므로, 스크롤 끝에 그 높이만큼 비워 내용이 바에 가리지 않게 한다
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

/** 확인을 마친 알림 카드 바탕. 흰색(FFFFFF)과 화면 바탕(F2F3F5) 사이라 비활성처럼 보이되 바탕과는 구분된다 */
private val DoneCardColor = Color(0xFFF8F9FA)

/** 상세 시트가 멈출 수 있는 세 자리 */
private enum class SheetSpot { Hidden, Peek, Full }

/**
 * 알림 상세 시트. 목록·새 알림 팝업·하단 탭까지 덮고 화면 아래에서 올라온다(위 모서리만 둥글게, 뒤는 어둡게).
 * 기본 시트(ModalBottomSheet)는 중간 높이가 화면 절반으로 고정이라 시트를 직접 만든다.
 * 시트 높이는 늘 화면 높이로 두고, 위치만 세 자리 사이에서 손가락을 따라 움직인다:
 *  - Peek: 현장 확인 카드 아래 끝 + 12dp(+ 내비게이션 바)까지 보이는 자리. 목록에서 열면 여기로
 *  - Full: 전체 화면. 새 알림 팝업을 눌러 열면(openFull) 처음부터 여기로. X 닫기는 이때만 보인다
 *  - Hidden: 화면 아래. 어느 자리에서든 아래로 끌어내리면(조금 이상 또는 빠르게) 여기로 가며 닫힌다
 * 높이가 바뀌지 않아 끌 때 상세 화면을 다시 재거나 다시 그리지 않고 위치만 옮긴다
 */
@Composable
fun AlertDetailSheet(c: AppContainer, e: SafetyEvent, openFull: Boolean, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val state = remember(e.id) { AnchoredDraggableState(SheetSpot.Hidden) }
    var cardBottomPx by remember(e.id) { mutableStateOf<Int?>(null) }
    var shown by remember(e.id) { mutableStateOf(false) }
    var closing by remember(e.id) { mutableStateOf(false) }
    val contentScroll = rememberScrollState()
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    val navBarPx = WindowInsets.navigationBars.getBottom(density)
    val gapPx = with(density) { 12.dp.roundToPx() }
    val movePx = with(density) { 56.dp.toPx() }       // 손을 뗄 때 이만큼 넘게 움직였으면 그쪽 자리로
    val flingPx = with(density) { 400.dp.toPx() }     // 초당 이보다 빠르게 쳐 올리거나 내리면 거리와 상관없이 그쪽으로

    fun close() {
        if (closing) return
        closing = true
        scope.launch { state.animateTo(SheetSpot.Hidden); onDismiss() }
    }
    // 손을 뗀 뒤 갈 자리: 아래로 움직였으면 어디서든 닫고, 위로 움직였으면 전체 화면, 조금만 움직였으면 제자리
    suspend fun settle(velocity: Float) {
        val from = state.settledValue
        val moved = state.requireOffset() - state.anchors.positionOf(from)   // +면 아래로
        when {
            velocity > flingPx || moved > movePx -> close()
            velocity < -flingPx || moved < -movePx -> state.animateTo(SheetSpot.Full)
            else -> state.animateTo(from)
        }
    }
    // 시트 안 끌기 처리. 내용(세로 스크롤)보다 먼저 받아 시트를 옮기고, 시트가 맨 위(Full)일 때만 내용이 스크롤된다
    val sheetScroll = remember(state) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || state.offset.isNaN() || closing) return Offset.Zero
                val y = available.y
                return when {
                    y < 0 -> Offset(0f, state.dispatchRawDelta(y))   // 위로: 시트를 먼저 맨 위까지 올린다
                    // 아래로: 시트가 맨 위가 아니거나, 내용이 맨 위까지 올라가 있으면 시트를 내린다(아니면 내용부터 스크롤)
                    y > 0 && (state.requireOffset() > state.anchors.minPosition() || contentScroll.value == 0) -> Offset(0f, state.dispatchRawDelta(y))
                    else -> Offset.Zero
                }
            }
            // 손을 뗄 때 시트가 자리 사이에 있으면(시트를 끌던 중) 그 속도로 자리를 정하고, 내용 스크롤 관성으로 넘기지 않는다
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.offset.isNaN() || closing) return Velocity.Zero
                val atSpot = abs(state.anchors.positionOf(state.settledValue) - state.requireOffset()) < 1f
                return if (!atSpot) { settle(available.y); available } else Velocity.Zero
            }
        }
    }
    BackHandler { close() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullPx = constraints.maxHeight.toFloat()
        val peekOffset = cardBottomPx?.let { (fullPx - (it + gapPx + navBarPx)).coerceAtLeast(0f) }
        // 현장 확인 카드 위치를 처음 잰 뒤 자리를 정한다(그 뒤로는 고정). 시트 높이는 그대로라 위치만 바뀐다.
        // 가던 자리(targetValue)는 그대로 둔다. 기본값(지금 위치에서 가장 가까운 자리)을 쓰면 팝업으로 열어 Full 로 올라가는 중에
        // 카드 위치가 잡힐 때 아래쪽(Hidden)으로 방향이 바뀌어 시트가 다시 내려가 버린다
        LaunchedEffect(fullPx, peekOffset) {
            state.updateAnchors(
                DraggableAnchors {
                    SheetSpot.Hidden at fullPx
                    if (peekOffset != null) SheetSpot.Peek at peekOffset
                    SheetSpot.Full at 0f
                },
                newTarget = state.targetValue.takeIf { it != SheetSpot.Peek || peekOffset != null } ?: SheetSpot.Full,
            )
        }
        // 어떤 길로든 시트가 화면 아래(Hidden)에 멈추면 닫는다. 보이지 않는 시트가 남아 목록 누르기를 막지 않게.
        // 처음 값(올라오기 전의 Hidden)은 건너뛴다. 팝업으로 열면 이 감시가 시작되기 전에 이미 올라가기 시작하기 때문
        LaunchedEffect(state) {
            snapshotFlow { state.settledValue }.drop(1).collect { if (it == SheetSpot.Hidden) onDismiss() }
        }
        // 처음 한 번 올라온다. 목록에서 열면 Peek(카드 위치를 잰 뒤), 팝업으로 열면 바로 Full.
        // 움직임은 이 효과가 아니라 시트 scope 에서 돌린다. 팝업으로 열면 올라가는 중에 카드 위치가 잡혀 이 효과가 다시 시작되는데,
        // 효과 안에서 돌리면 그때 움직임이 취소되어 시트가 화면 아래에 남는다
        LaunchedEffect(peekOffset != null) {
            if (!shown && (openFull || peekOffset != null)) {
                shown = true
                scope.launch { state.animateTo(if (openFull) SheetSpot.Full else SheetSpot.Peek) }
            }
        }
        // 뒤 어둡게: 시트가 처음 멈추는 자리까지 올라오면 다 어두워진다. 누르면 닫힌다
        val firstSpot = if (openFull) 0f else (peekOffset ?: 0f)
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val off = state.offset
                    alpha = if (off.isNaN()) 0f else ((fullPx - off) / (fullPx - firstSpot).coerceAtLeast(1f)).coerceIn(0f, 1f)
                }
                .background(Color.Black.copy(alpha = 0.32f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
        )
        Box(
            Modifier.fillMaxWidth().height(with(density) { fullPx.toDp() })
                .offset { IntOffset(0, (state.offset.takeUnless { it.isNaN() } ?: fullPx).roundToInt()) }
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(SectionBackground),
        ) {
            AlertDetail(
                c, e,
                showClose = { state.targetValue == SheetSpot.Full },
                onClose = ::close,
                // 접힌 자리는 처음 잰 값(확인 버튼이 있는 현장 확인 카드)으로 고정한다. 확인을 눌러 카드가 줄어도 시트가 따라 내려가 흔들리지 않게
                onPeekMeasured = { if (cardBottomPx == null) cardBottomPx = it },
                topInsetPx = { (statusBarPx - (state.offset.takeUnless { it.isNaN() } ?: fullPx).roundToInt()).coerceIn(0, statusBarPx) },
                sheetScroll = sheetScroll,
                contentScroll = contentScroll,
            )
        }
    }
}
