package com.nightingale.uwbtest

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctrl = AppController.get(this)
        setContent {
            MaterialTheme { App(ctrl) }
        }
    }
}

private val TABS = listOf("기능 확인", "A 보드 역할", "B 폰 역할")

@Composable
fun App(ctrl: AppController) {
    var tab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        AppLog.i("권한", result.entries.joinToString { "${it.key.substringAfterLast('.')}=${if (it.value) "허용" else "거부"}" })
        ctrl.refreshCapabilities()
    }
    LaunchedEffect(Unit) {
        if (Capabilities.allGranted(context)) ctrl.refreshCapabilities()
        else permLauncher.launch(Capabilities.PERMISSIONS)
    }

    Scaffold { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            TabRow(selectedTabIndex = tab) {
                TABS.forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                when (tab) {
                    0 -> CapabilityTab(ctrl) { permLauncher.launch(Capabilities.PERMISSIONS) }
                    1 -> BoardTab(ctrl)
                    else -> PhoneTab(ctrl)
                }
            }
            HorizontalDivider()
            LogPanel(Modifier.height(240.dp))
        }
    }
}

// ---------------- 탭 1: 기능 확인 ----------------

@Composable
private fun CapabilityTab(ctrl: AppController, requestPermissions: () -> Unit) {
    val caps by ctrl.caps.collectAsState()
    val busy by ctrl.capsBusy.collectAsState()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = requestPermissions) { Text("권한 요청") }
        Button(onClick = { ctrl.refreshCapabilities() }, enabled = !busy) { Text(if (busy) "확인 중…" else "다시 확인") }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "UWB가 '예'로 나오려면 설정 > 연결에서 UWB를 켜고 권한을 모두 허용해야 합니다. 에뮬레이터에는 UWB가 없습니다.",
        style = MaterialTheme.typography.bodySmall,
    )
    Spacer(Modifier.height(8.dp))
    CapabilityList(caps)
}

@Composable
private fun CapabilityList(caps: List<Pair<String, String>>) {
    SelectionContainer {
        Column {
            if (caps.isEmpty()) Text("아직 확인 전입니다. '다시 확인'을 누르세요.", style = MaterialTheme.typography.bodySmall)
            caps.forEach { (k, v) ->
                KV(k, v, highlight = k.startsWith("UWB") || k.startsWith("feature"))
            }
        }
    }
}

@Composable
private fun KV(k: String, v: String, highlight: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            k, Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            v, Modifier.weight(1.3f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

// ---------------- 공용: 측거 결과 ----------------

@Composable
private fun RangingPanel(ui: RangingUi) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("UWB 측거 (${ui.role})", style = MaterialTheme.typography.titleSmall)
            Text(
                ui.distance?.let { "%.2f m".format(it) } ?: "-- m",
                fontSize = 40.sp, fontWeight = FontWeight.Bold,
            )
            KV("상태", ui.status, highlight = true)
            KV("내 주소", ui.localAddress)
            KV("상대 주소", ui.peerAddress)
            KV("세션 ID", if (ui.sessionId == 0) "-" else "0x" + Integer.toHexString(ui.sessionId))
            KV("채널 / 프리앰블", "${ui.channel} / ${ui.preamble}")
            KV("수신 횟수 / 속도", "${ui.count} / ${"%.1f".format(ui.rateHz)} Hz")
            KV(
                "방위각 / 고도각",
                "${ui.azimuth?.let { "%.1f°".format(it) } ?: "-"} / ${ui.elevation?.let { "%.1f°".format(it) } ?: "-"}",
            )
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

// ---------------- 탭 2: A 보드 역할 ----------------

@Composable
private fun BoardTab(ctrl: AppController) {
    val ui by ctrl.board.ui.collectAsState()
    val r by ctrl.rangerA.ui.collectAsState()
    Text(
        "폰 A는 보드(TS_DCU040) 역할입니다. NUS GATT 서버를 열고 서비스 UUID를 광고하며, 폰 B가 붙으면 컨트롤러로 측거합니다.",
        style = MaterialTheme.typography.bodySmall,
    )
    Spacer(Modifier.height(8.dp))
    Button(onClick = { if (ui.running) ctrl.board.stop() else ctrl.board.start() }) {
        Text(if (ui.running) "보드 역할 중지" else "보드 역할 시작 (광고 + GATT 서버)")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = ui.useRequestedChannel, onCheckedChange = { ctrl.board.setUseRequestedChannel(it) })
        Spacer(Modifier.width(8.dp))
        Text("폰 B가 보낸 채널/프리앰블 사용 (끄면 이 폰의 기본값)", style = MaterialTheme.typography.bodySmall)
    }
    KV("광고", ui.advertising)
    KV("연결된 폰", ui.connected ?: "-")
    KV("알림 구독", if (ui.subscribed) "켜짐" else "꺼짐")
    KV("마지막 수신", ui.lastRx)
    KV("받은 PhoneCfg", ui.phoneCfg)
    ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Spacer(Modifier.height(8.dp))
    RangingPanel(r)
    Spacer(Modifier.height(8.dp))
    ManualPanel(
        controller = true,
        localAddress = r.localAddress,
        onPrepare = { ctrl.manualPrepare(true) },
        onStart = { s, p, c, pre -> ctrl.manualStart(true, s, p, c, pre) },
        onStop = { ctrl.rangerA.stop() },
    )
}

// ---------------- 탭 3: B 폰 역할 ----------------

@Composable
private fun PhoneTab(ctrl: AppController) {
    val ui by ctrl.phone.ui.collectAsState()
    val r by ctrl.rangerB.ui.collectAsState()
    Text(
        "폰 B는 간호사 폰 역할입니다. 실제 앱에 들어갈 흐름(스캔 → 연결 → 0xA5 → 0x0B → 측거)과 같습니다.",
        style = MaterialTheme.typography.bodySmall,
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { if (ui.scanning) ctrl.phone.stopScan() else ctrl.phone.startScan() }) {
            Text(if (ui.scanning) "스캔 중지" else "스캔 시작")
        }
        Button(onClick = { ctrl.phone.stopAndDisconnect() }, enabled = ui.connected != null) {
            Text("중지(0x0C) + 끊기")
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = ui.scanAll, onCheckedChange = { ctrl.phone.setScanAll(it) })
        Spacer(Modifier.width(8.dp))
        Text("필터 없이 모든 BLE 기기 보기", style = MaterialTheme.typography.bodySmall)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = ui.channel, onValueChange = { ctrl.phone.setChannel(it) },
            modifier = Modifier.weight(1f), label = { Text("채널") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        OutlinedTextField(
            value = ui.preamble, onValueChange = { ctrl.phone.setPreamble(it) },
            modifier = Modifier.weight(1f), label = { Text("프리앰블") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = ui.reversePeerAddress, onCheckedChange = { ctrl.phone.setReversePeerAddress(it) })
        Spacer(Modifier.width(8.dp))
        Text("상대 주소 바이트 뒤집기 (Android 13 이하 호환 실험)", style = MaterialTheme.typography.bodySmall)
    }
    KV("단계", ui.step, highlight = true)
    KV("연결", ui.connected ?: "-")
    KV("받은 DevCfg", ui.devCfg)
    ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Spacer(Modifier.height(8.dp))
    Text("발견된 기기 (${ui.devices.size})", style = MaterialTheme.typography.titleSmall)
    if (ui.devices.isEmpty()) Text("아직 발견된 기기가 없습니다.", style = MaterialTheme.typography.bodySmall)
    ui.devices.forEach { d ->
        DeviceRow(d, enabled = ui.connected == null) { ctrl.phone.connect(d.address) }
    }
    Spacer(Modifier.height(8.dp))
    RangingPanel(r)
    Spacer(Modifier.height(8.dp))
    ManualPanel(
        controller = false,
        localAddress = r.localAddress,
        onPrepare = { ctrl.manualPrepare(false) },
        onStart = { s, p, c, pre -> ctrl.manualStart(false, s, p, c, pre) },
        onStop = { ctrl.rangerB.stop() },
    )
}

@Composable
private fun DeviceRow(d: FoundDevice, enabled: Boolean, onConnect: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${d.name ?: "(이름 없음)"}  ${d.rssi} dBm", style = MaterialTheme.typography.bodyMedium)
            Text(d.address + if (d.nus) "  · NUS" else "", style = MaterialTheme.typography.bodySmall)
        }
        Button(onClick = onConnect, enabled = enabled) { Text("연결") }
    }
}

// ---------------- 공용: 수동 모드 (BLE 없이 UWB만) ----------------

@Composable
private fun ManualPanel(
    controller: Boolean,
    localAddress: String,
    onPrepare: () -> Unit,
    onStart: (sessionId: String, peer: String, channel: String, preamble: String) -> Unit,
    onStop: () -> Unit,
) {
    var sessionId by remember { mutableStateOf("0x12345678") }
    var peer by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf("9") }
    var preamble by remember { mutableStateOf("10") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("수동 모드 (BLE 없이 UWB만)", style = MaterialTheme.typography.titleSmall)
            Text(
                "1) 두 폰 모두 '내 주소 만들기'  2) 서로의 주소를 상대 주소에 입력하고 세션 ID·채널·프리앰블을 같게  3) 두 폰 모두 '측거 시작'",
                style = MaterialTheme.typography.bodySmall,
            )
            KV("내 주소", localAddress, highlight = true)
            Button(onClick = onPrepare) { Text("내 주소 만들기") }
            OutlinedTextField(
                value = peer, onValueChange = { peer = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("상대 주소 (예: 1A:2B)") }, singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = sessionId, onValueChange = { sessionId = it },
                    modifier = Modifier.weight(1.4f), label = { Text("세션 ID") }, singleLine = true,
                )
                OutlinedTextField(
                    value = channel, onValueChange = { channel = it },
                    modifier = Modifier.weight(0.8f), label = { Text("채널") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = preamble, onValueChange = { preamble = it },
                    modifier = Modifier.weight(1f), label = { Text("프리앰블") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onStart(sessionId, peer, channel, preamble) }) {
                    Text("측거 시작 (${if (controller) "컨트롤러" else "컨트롤리"})")
                }
                OutlinedButton(onClick = onStop) { Text("중지") }
            }
        }
    }
}

// ---------------- 하단 로그 ----------------
@Composable
private fun LogPanel(modifier: Modifier) {
    val lines by AppLog.lines.collectAsState()
    val state = rememberLazyListState()
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) state.scrollToItem(lines.size - 1)
    }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("로그 (${lines.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = { AppLog.clear() }) { Text("지우기") }
        }
        LazyColumn(
            state = state,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 8.dp),
        ) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp) }
        }
    }
}

// ---------------- 미리보기 (Android Studio Split/Design 탭) ----------------
// 실제 화면은 StateFlow 값이 바뀔 때마다 다시 그려지고, 여기서는 기본값(빈 상태)과 값이 들어온 상태만 보여 준다.

@Preview(showBackground = true, name = "측거 카드 - 빈 상태")
@Composable
private fun RangingPanelEmptyPreview() {
    MaterialTheme { RangingPanel(RangingUi()) }
}

@Preview(showBackground = true, name = "측거 카드 - 측거 중")
@Composable
private fun RangingPanelRunningPreview() {
    MaterialTheme {
        RangingPanel(
            RangingUi(
                status = "측거 중", role = "controlee", localAddress = "A9:DB", peerAddress = "1A:2B",
                sessionId = 0x12345678, channel = 9, preamble = 10,
                count = 37, distance = 1.42f, azimuth = -12.5f, elevation = 3.0f, rateHz = 9.8f,
            ),
        )
    }
}

@Preview(showBackground = true, name = "기능 확인 - 빈 상태")
@Composable
private fun CapabilityListEmptyPreview() {
    MaterialTheme { CapabilityList(emptyList()) }
}

@Preview(showBackground = true, name = "기능 확인 - 값 있음")
@Composable
private fun CapabilityListPreview() {
    MaterialTheme {
        CapabilityList(
            listOf(
                "기기" to "samsung SM-S948N",
                "Android" to "17 (API 37)",
                "권한 UWB_RANGING" to "허용",
                "feature android.hardware.uwb" to "예",
                "UWB isAvailable()" to "예",
                "지원 채널" to "5, 9",
            ),
        )
    }
}

@Preview(showBackground = true, name = "기기 줄")
@Composable
private fun DeviceRowPreview() {
    MaterialTheme {
        Column {
            DeviceRow(FoundDevice("AA:BB:CC:DD:EE:01", "Galaxy S26 Ultra", -48, nus = true), enabled = true) {}
            DeviceRow(FoundDevice("AA:BB:CC:DD:EE:02", null, -71, nus = false), enabled = false) {}
        }
    }
}

@Preview(showBackground = true, name = "수동 모드 - 빈 상태")
@Composable
private fun ManualPanelPreview() {
    MaterialTheme {
        ManualPanel(controller = true, localAddress = "-", onPrepare = {}, onStart = { _, _, _, _ -> }, onStop = {})
    }
}

@Preview(showBackground = true, name = "로그 패널")
@Composable
private fun LogPanelPreview() {
    MaterialTheme { LogPanel(Modifier.height(200.dp)) }
}
