package com.nightingale.staff.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.R
import com.nightingale.staff.data.SafetyEvent
import com.nightingale.staff.ui.theme.PageBackground
import com.nightingale.staff.ui.theme.Gray200
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight
import com.nightingale.staff.ui.theme.SectionBackground
import com.nightingale.staff.ui.theme.TabIcon
import com.nightingale.staff.ui.theme.TabLabel
import com.nightingale.staff.ui.theme.TabSelected
import com.nightingale.staff.ui.theme.White

/** icon은 선택됐을 때(꽉 찬 모양), outlineIcon은 선택 안 됐을 때(비어 있는 모양) */
enum class Tab(val label: String, val icon: Int, val outlineIcon: Int) {
    MAP("홈", R.drawable.ic_house, R.drawable.ic_house_outline),   // 첫 화면(지도·환자 목록). 탭 이름은 홈
    ALERTS("경보", R.drawable.ic_bell, R.drawable.ic_bell_outline),
    DRAFTS("대화 기록", R.drawable.ic_list, R.drawable.ic_list_outline),
    SETTINGS("설정", R.drawable.ic_settings, R.drawable.ic_settings_outline),
}

/** 최상위 화면: 하단 탭 + 새 경보 배너 */
@Composable
fun AppRoot(c: AppContainer) {
    var tab by rememberSaveable { mutableStateOf(Tab.MAP) }
    val state by c.store.state.collectAsState()
    var banner by remember { mutableStateOf<SafetyEvent?>(null) }
    var openAlertId by remember { mutableStateOf<String?>(null) }
    var openDraftId by remember { mutableStateOf<String?>(null) }   // 대화 기록 상세. 하단 탭을 누르면 닫는다

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { c.autoStart() }
    LaunchedEffect(Unit) {
        val list = mutableListOf(Manifest.permission.UWB_RANGING, Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 36) list += "android.permission.RANGING"
        perms.launch(list.toTypedArray())
        c.reconnect()
    }
    LaunchedEffect(Unit) { c.store.newEvents.collect { banner = it } }

    Scaffold(
        // 홈 탭은 연한 회색 바탕. 위 상태 표시줄 뒤도 같은 회색으로 맞춘다
        containerColor = if (tab == Tab.MAP) SectionBackground else PageBackground,
        bottomBar = {
            Column {
                HorizontalDivider(color = Gray200)
                NavigationBar(containerColor = White, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        val count = when (t) {
                            Tab.ALERTS -> state.openEvents.size
                            else -> 0
                        }
                        TabItem(t, selected = tab == t, count = count) { tab = t; openAlertId = null; openDraftId = null }   // 하단 탭을 누르면 경보 상세를 닫고 그 탭의 첫 화면으로
                    }
                }
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            banner?.let { e ->
                Surface(Modifier.fillMaxWidth().padding(horizontal = PagePadding, vertical = 8.dp), shape = CardShape, color = RedLight) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconCircle(R.drawable.ic_bell, Red, White, 40)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("새 경보 · ${eventKindLabel(e.kind)}", style = MaterialTheme.typography.titleSmall, color = Red)
                            val p = state.patient(e.emrPatientId)
                            Text("${p?.name ?: e.emrPatientId} · ${e.roomLabel ?: ""} ${e.bedLabel ?: ""} · ${e.occurredAt.toTime()}", style = MaterialTheme.typography.bodySmall, color = Gray700)
                        }
                        TextButton(onClick = { openAlertId = e.id; tab = Tab.ALERTS; banner = null }) { Text("보기", color = Red) }
                        TextButton(onClick = { banner = null }) { Text("닫기", color = Gray500) }
                    }
                }
            }
            when (tab) {
                Tab.MAP -> MapScreen(c)
                Tab.ALERTS -> AlertsScreen(c, openAlertId) { openAlertId = it }
                Tab.DRAFTS -> DraftsScreen(c, openDraftId) { openDraftId = it }
                Tab.SETTINGS -> SettingsScreen(c)
            }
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
