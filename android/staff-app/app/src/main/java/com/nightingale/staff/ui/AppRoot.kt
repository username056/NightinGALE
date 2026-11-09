package com.nightingale.staff.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.R
import com.nightingale.staff.data.SafetyEvent
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.BlueLight
import com.nightingale.staff.ui.theme.Gray200
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight
import com.nightingale.staff.ui.theme.White

enum class Tab(val label: String, val icon: Int) {
    MAP("지도", R.drawable.ic_map),
    ALERTS("경보", R.drawable.ic_bell),
    DRAFTS("대화 기록", R.drawable.ic_list),
    SETTINGS("설정", R.drawable.ic_settings),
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
        containerColor = White,
        bottomBar = {
            Column {
                HorizontalDivider(color = Gray200)
                NavigationBar(containerColor = White, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        val count = when (t) {
                            Tab.ALERTS -> state.openEvents.size
                            else -> 0
                        }
                        NavigationBarItem(
                            selected = tab == t, onClick = { tab = t; openAlertId = null; openDraftId = null },   // 하단 탭을 누르면 경보 상세를 닫고 그 탭의 첫 화면으로
                            icon = {
                                if (count > 0) BadgedBox(badge = { Badge(containerColor = Red, contentColor = White) { Text("$count") } }) { Icon(painterResource(t.icon), t.label) }
                                else Icon(painterResource(t.icon), t.label)
                            },
                            label = { Text(t.label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Blue, selectedTextColor = Blue, indicatorColor = BlueLight,
                                unselectedIconColor = Gray500, unselectedTextColor = Gray500,
                            ),
                        )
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
