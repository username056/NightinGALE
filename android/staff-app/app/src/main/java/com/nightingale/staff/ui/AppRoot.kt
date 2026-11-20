package com.nightingale.staff.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import com.nightingale.staff.ui.theme.Gray300
import com.nightingale.staff.ui.theme.Gray500
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.R
import com.nightingale.staff.data.SafetyEvent
import com.nightingale.staff.ui.theme.Gray200
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight
import com.nightingale.staff.ui.theme.YellowLight
import com.nightingale.staff.ui.theme.SectionBackground
import com.nightingale.staff.ui.theme.TabIcon
import com.nightingale.staff.ui.theme.TabLabel
import com.nightingale.staff.ui.theme.TabSelected
import com.nightingale.staff.ui.theme.White
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** icon은 선택됐을 때(꽉 찬 모양), outlineIcon은 선택 안 됐을 때(비어 있는 모양) */
enum class Tab(val label: String, val icon: Int, val outlineIcon: Int) {
    MAP("홈", R.drawable.ic_house, R.drawable.ic_house_outline),   // 첫 화면(지도·환자 목록). 탭 이름은 홈
    ALERTS("알림", R.drawable.ic_bell, R.drawable.ic_bell_outline),
    SETTINGS("설정", R.drawable.ic_settings, R.drawable.ic_settings_outline),
}

/** 최상위 화면: 하단 탭 + 새 경보 배너 */
@Composable
fun AppRoot(c: AppContainer) {
    var tab by rememberSaveable { mutableStateOf(Tab.MAP) }
    val state by c.store.state.collectAsState()
    // 새 알림 배너 대기열. 새 알림을 맨 앞에 넣어 가장 나중에 온 것을 배너로 띄운다. 닫거나 눌러 열면 빼고, 그 전에 온 것을 띄운다
    val bannerQueue = remember { mutableStateListOf<SafetyEvent>() }
    var openAlertId by remember { mutableStateOf<String?>(null) }
    var openAlertFull by remember { mutableStateOf(false) }   // 새 알림 팝업을 눌러 연 상세는 처음부터 전체 화면
    val rec by c.recorder.state.collectAsState()   // 방문 녹음 중인지(홈·알림 화면 오른쪽 아래 표시)
    // 읽은 알림 = 이 폰에서 상세를 한 번이라도 연 알림(Settings.readAlertIds 에 저장). 알림 목록의 읽음 표시와 하단 탭 숫자가 같이 쓴다
    var readAlertIds by remember { mutableStateOf(c.settings.readAlertIds) }
    // 상세를 열면(목록 카드·새 알림 팝업 모두) 읽음으로 남긴다
    LaunchedEffect(openAlertId) {
        val id = openAlertId ?: return@LaunchedEffect
        if (id !in readAlertIds) { readAlertIds = readAlertIds + id; c.settings.readAlertIds = readAlertIds }
    }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { c.autoStart() }
    LaunchedEffect(Unit) {
        val list = mutableListOf(Manifest.permission.UWB_RANGING, Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 36) list += "android.permission.RANGING"
        perms.launch(list.toTypedArray())
        c.reconnect()
    }
    LaunchedEffect(Unit) { c.store.newEvents.collect { e -> if (bannerQueue.none { it.id == e.id }) bannerQueue.add(0, e) } }
    val scope = rememberCoroutineScope()   // 배너 쓸어 올리기 움직임
    // 배너의 'N분 전'이 흘러가도록 30초마다 지금 시각을 새로 읽는다(홈 환자 목록과 같은 주기)
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(30_000); value = System.currentTimeMillis() }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            // 모든 탭이 연한 회색 바탕 위에 흰 상자를 얹는다. 위 상태 표시줄 뒤도 같은 회색으로 맞춘다
            containerColor = SectionBackground,
            bottomBar = {
                Column {
                    HorizontalDivider(color = Gray200)
                    NavigationBar(containerColor = White, tonalElevation = 0.dp) {
                        Tab.entries.forEach { t ->
                            val count = when (t) {
                                Tab.ALERTS -> state.openEvents.count { it.id !in readAlertIds }   // 현장 확인 전 알림 중 아직 안 읽은 것
                                else -> 0
                            }
                            TabItem(t, selected = tab == t, count = count) { tab = t; openAlertId = null }   // 하단 탭을 누르면 경보 상세를 닫고 그 탭의 첫 화면으로
                        }
                    }
                }
            },
        ) { pad ->
            // 화면 위에 새 알림 배너를 겹쳐 띄운다(팝업). 배너가 떠도 아래 화면 내용은 밀리지 않는다
            Box(Modifier.fillMaxSize().padding(pad)) {
                when (tab) {
                    Tab.MAP -> MapScreen(c)
                    Tab.ALERTS -> AlertsScreen(c, readAlertIds) { openAlertId = it; openAlertFull = false }
                    Tab.SETTINGS -> SettingsScreen(c)
                }
                // 홈·알림 화면 오른쪽 아래: 지금 방문 녹음 중인지 보여 준다
                if (tab == Tab.MAP || tab == Tab.ALERTS) {
                    RecordingIndicator(rec.recording, Modifier.align(Alignment.BottomEnd).padding(PagePadding))
                }
                bannerQueue.firstOrNull()?.let { e ->
                    // 위로 쓸어 올린 거리(px, 0 이하). 일정 거리(48dp)를 넘기고 놓으면 위로 밀어내며 배너를 닫고, 덜 올리면 제자리로 돌아온다
                    val dragY = remember(e.id) { Animatable(0f) }
                    val dismissPx = with(LocalDensity.current) { 48.dp.toPx() }
                    // 테두리 없는 둥근 상자. 바탕은 위험 구역 접근 연노랑, 낙상 의심 연분홍. 누르면 바로 알림 상세로 간다
                    val bannerBg = when (e.kind) {
                        "exit_approach" -> YellowLight
                        "fall", "fall_suspected" -> RedLight
                        else -> White
                    }
                    Surface(
                        onClick = { openAlertId = e.id; openAlertFull = true; tab = Tab.ALERTS; bannerQueue.remove(e) },
                        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = PagePadding, vertical = 8.dp)
                            .graphicsLayer { translationY = dragY.value; alpha = (1f + dragY.value / (dismissPx * 3)).coerceIn(0f, 1f) }
                            .pointerInput(e.id) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        scope.launch {
                                            if (dragY.value < -dismissPx) { dragY.animateTo(-dismissPx * 4, tween(150)); bannerQueue.remove(e) }
                                            else dragY.animateTo(0f)
                                        }
                                    },
                                    onDragCancel = { scope.launch { dragY.animateTo(0f) } },
                                ) { change, dy ->
                                    change.consume()
                                    scope.launch { dragY.snapTo((dragY.value + dy).coerceAtMost(0f)) }   // 아래로는 끌리지 않는다
                                }
                            },
                        shape = CardShape, color = bannerBg,   // 알림 목록 카드와 같은 16dp 둥근 모서리
                        shadowElevation = 6.dp,   // 화면 위에 떠 있는 것이 보이게 옅은 그림자
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AlertKindIcon(e.kind)   // 종류별 원 안 아이콘(알림 목록 카드와 같다)
                            Spacer(Modifier.width(14.dp))
                            // 왼쪽: 종류 이름(굵게)과 병실 호수(알림에 없으면 환자 명단의 병실)
                            Column(Modifier.weight(1f)) {
                                Text(eventKindLabel(e.kind), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Gray900)
                                (e.roomLabel ?: state.patient(e.emrPatientId)?.roomLabel)?.let {
                                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Gray700)
                                }
                            }
                            // 오른쪽 끝: 발생 시각('지금' / 'N분 전')
                            agoText(e.occurredAt, now, justNow = "지금")?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Gray700) }
                        }
                    }
                }
            }
        }
        // 알림 상세 시트는 하단 탭·새 알림 팝업까지 덮도록 Scaffold 바깥(화면 전체)에 얹는다
        if (tab == Tab.ALERTS) (state.openEvents + state.history).firstOrNull { it.id == openAlertId }?.let { e ->
            AlertDetailSheet(c, e, openAlertFull) { openAlertId = null; openAlertFull = false }
        }
    }
}

/**
 * 녹음 표시(56dp 동그라미). 녹음 중이면 빨간 바탕에 흰 마이크, 아니면 흰 바탕·회색 테두리에 사선 그은 회색 마이크.
 * 녹음 중에는 뒤에서 빨간 고리가 1.4초마다 퍼지며 옅어진다(녹음이 이어지고 있다는 표시).
 * 누르는 기능은 없고 상태만 보여 준다(녹음은 근접 방문이 시작·끝날 때 자동으로 켜고 끈다)
 */
@Composable
private fun RecordingIndicator(recording: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.size(56.dp), contentAlignment = Alignment.Center) {
        if (recording) {
            val pulse by rememberInfiniteTransition(label = "recording").animateFloat(
                initialValue = 0f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1400, easing = LinearOutSlowInEasing)), label = "recording-pulse",
            )
            // 동그라미 크기에서 1.7배까지 커지며 투명해진다. 값은 그리기 단계에서만 읽어 화면을 다시 만들지 않는다
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { val s = 1f + 0.7f * pulse; scaleX = s; scaleY = s; alpha = 0.45f * (1f - pulse) }
                    .background(Red, CircleShape),
            )
        }
        RecordingCircle(recording)
    }
}

@Composable
private fun RecordingCircle(recording: Boolean) {
    Surface(
        modifier = Modifier.size(56.dp),
        shape = CircleShape,
        color = if (recording) Red else White,
        border = if (recording) null else BorderStroke(1.5.dp, Gray300),
        shadowElevation = 4.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(if (recording) R.drawable.ic_mic else R.drawable.ic_mic_off),
                if (recording) "녹음 중" else "녹음 안 함",
                tint = if (recording) White else Gray500,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

// 누르는 동안 아이콘·글자를 함께 감싸는 회색 둥근 배경. 흰 바탕에서 #E0E0E0으로 보이도록 맞춘 값
@OptIn(ExperimentalMaterial3Api::class)
private val TabPressRipple = RippleConfiguration(color = Color.Black, rippleAlpha = RippleAlpha(0.14f, 0.14f, 0.14f, 0.14f))

/** 하단 탭 한 칸. 눌림 효과가 아이콘만이 아니라 아이콘+글자 전체에 생기도록 NavigationBarItem 대신 직접 만든다 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowScope.TabItem(t: Tab, selected: Boolean, count: Int, onClick: () -> Unit) {
    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalRippleConfiguration provides TabPressRipple) {
            Column(
                Modifier.clip(RoundedCornerShape(20.dp))
                    .selectable(selected, interactionSource = remember { MutableInteractionSource() }, indication = ripple(), role = Role.Tab, onClick = onClick)
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val res = if (selected) t.icon else t.outlineIcon
                val icon = @Composable { Icon(painterResource(res), t.label, Modifier.size(30.dp), tint = if (selected) TabSelected else TabIcon) }   // 기본 24dp보다 크게
                if (count > 0) BadgedBox(badge = { Badge(containerColor = Red, contentColor = White) { Text("$count") } }) { icon() } else icon()
                Spacer(Modifier.height(4.dp))
                Text(t.label, style = MaterialTheme.typography.labelSmall, color = if (selected) TabSelected else TabLabel)
            }
        }
    }
}
