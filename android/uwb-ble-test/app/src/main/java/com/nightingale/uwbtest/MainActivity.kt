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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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

/*
 * ============================================================================
 * MainActivity.kt — 화면(UI). Jetpack Compose로 그린다
 * ============================================================================
 *
 * [Compose 기본 개념]
 *   - @Composable 함수 = 화면 조각. 함수를 부르면 UI가 그려진다.
 *   - 상태(state)가 바뀌면 그 상태를 읽는 @Composable만 다시 실행된다 = 리컴포지션(recomposition).
 *     그래서 "값을 바꾸면 화면이 알아서 바뀐다". 직접 setText 같은 걸 부르지 않는다.
 *   - remember { }:        리컴포지션이 일어나도 값을 잃지 않게 기억한다.
 *   - mutableStateOf:      바뀌면 리컴포지션을 일으키는 상태 상자.
 *   - collectAsState():    StateFlow(AppController·Ranger 등의 상태)를 Compose 상태로 바꿔 구독한다.
 *   - by 키워드:            상자(.value) 없이 바로 값처럼 읽고 쓰게 해 주는 위임 문법.
 *
 * [화면 구성]
 *   상단 TabRow (기능 확인 / A 보드 역할 / B 폰 역할 / 스텔라 / 지도)
 *   가운데 선택된 탭 내용 (스크롤 가능)
 *   하단 로그 패널 (높이 240dp 고정)
 *
 * 이 파일은 "보여 주기"만 하고 실제 일은 AppController와 각 클래스가 한다.
 * 버튼을 누르면 ctrl.phone.startScan() 같은 함수를 부르고, 결과는 StateFlow로 다시 화면에 돌아온다.
 */

/**
 * 앱의 유일한 Activity. ComponentActivity = Compose를 쓰는 Activity의 기본 부모 클래스.
 * onCreate는 화면이 처음 만들어질 때(그리고 회전 등으로 재생성될 때) 불린다.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 싱글턴이라 Activity가 다시 만들어져도 같은 컨트롤러(같은 측거 상태)를 받는다.
        val ctrl = AppController.get(this)
        // setContent { } = 이 Activity의 화면을 Compose로 그린다. XML 레이아웃 대신 쓴다.
        setContent {
            MaterialTheme { App(ctrl) }
        }
    }
}

private val TABS = listOf("기능 확인", "A 보드 역할", "B 폰 역할", "스텔라", "지도")

/** 최상위 화면. 탭 + 탭 내용 + 로그 패널 */
@Composable
fun App(ctrl: AppController) {
    // 지금 선택된 탭 번호. remember로 기억해야 리컴포지션 때 0으로 돌아가지 않는다.
    var tab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current   // Compose 안에서 Context를 얻는 방법
    /*
     * 권한 요청 런처.
     * Activity Result API: "다른 화면(여기선 권한 팝업)을 띄우고 결과를 받는" 표준 방식.
     * RequestMultiplePermissions = 여러 권한을 한 번에 묻는다. 결과는 Map<권한, 허용여부>.
     * 결과가 오면 기능 확인을 다시 돌려 표를 갱신한다.
     */
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        AppLog.i("권한", result.entries.joinToString { "${it.key.substringAfterLast('.')}=${if (it.value) "허용" else "거부"}" })
        ctrl.refreshCapabilities()
    }
    /*
     * LaunchedEffect(Unit) = 이 Composable이 처음 화면에 나타날 때 "한 번만" 실행되는 블록.
     * (key가 Unit이라 바뀔 일이 없으므로 다시 실행되지 않는다)
     * 권한이 다 있으면 바로 기능 확인, 없으면 권한 팝업부터 띄운다.
     */
    LaunchedEffect(Unit) {
        if (Capabilities.allGranted(context)) ctrl.refreshCapabilities()
        else permLauncher.launch(Capabilities.PERMISSIONS)
    }

    // Scaffold = 머티리얼 화면 뼈대. pad는 상태바·내비게이션바에 가리지 않도록 줄 여백.
    Scaffold { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                TABS.forEachIndexed { i, t ->
                    // 탭을 누르면 tab 값이 바뀌고 → 리컴포지션 → 아래 when이 다른 탭을 그린다.
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
                }
            }
            /*
             * Modifier = 크기·여백·스크롤·배경 등 "꾸밈"을 체인으로 붙이는 도구. 순서가 의미를 가진다.
             *   weight(1f): Column 안에서 남는 세로 공간을 모두 차지 (로그 패널을 뺀 나머지)
             *   verticalScroll: 내용이 길면 스크롤
             */
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                when (tab) {
                    0 -> CapabilityTab(ctrl) { permLauncher.launch(Capabilities.PERMISSIONS) }
                    1 -> BoardTab(ctrl)
                    2 -> PhoneTab(ctrl)
                    3 -> StellaTab(ctrl)
                    else -> MapTab(ctrl)
                }
            }
            HorizontalDivider()
            LogPanel(Modifier.height(240.dp))
        }
    }
}

// ---------------- 탭 1: 기능 확인 ----------------

/**
 * 권한 요청 버튼 + 다시 확인 버튼 + 결과 표.
 * requestPermissions처럼 "할 일"을 함수로 받는 방식 = 상태 끌어올리기(state hoisting).
 * 이 Composable은 권한을 어떻게 요청하는지 몰라도 되고, 버튼만 그린다.
 */
@Composable
private fun CapabilityTab(ctrl: AppController, requestPermissions: () -> Unit) {
    // StateFlow → Compose 상태. 값이 바뀌면 이 함수가 다시 실행된다.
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

/** 기능 확인 결과 표. SelectionContainer로 감싸서 길게 눌러 값을 복사할 수 있다 (주소 복사 등). */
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

/**
 * "항목 : 값" 한 줄. 화면 곳곳에서 재사용하는 작은 부품.
 * weight(1f) : weight(1.3f) = 가로를 1 : 1.3 비율로 나눠 왼쪽은 이름, 오른쪽은 값.
 */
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

/**
 * UWB 측거 카드. A·B 탭이 같이 쓴다. UwbRanger의 RangingUi를 그대로 보여 준다.
 * 이 함수는 상태를 받기만 하고(ui), 직접 바꾸지 않는다 → 미리보기(@Preview)로 쉽게 확인할 수 있다.
 */
@Composable
private fun RangingPanel(ui: RangingUi) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("UWB 측거 (${ui.role})", style = MaterialTheme.typography.titleSmall)
            // 거리를 크게. distance가 null(아직 결과 없음)이면 "-- m". "%.2f" = 소수점 둘째 자리까지.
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

/**
 * 폰 A 화면. 시작 버튼 하나로 GATT 서버 + 광고가 켜지고, 이후는 폰 B가 연결해 오기를 기다린다.
 * 두 상태를 구독한다: board.ui(BLE 쪽 상태), rangerA.ui(UWB 측거 상태).
 */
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

/**
 * 폰 B 화면 = 간호사 폰. 스캔 → 목록에서 연결 → 이후 단계는 자동으로 진행되고 "단계" 줄에 표시된다.
 * 입력칸(채널·프리앰블)은 값이 바뀔 때마다 ctrl.phone.setChannel()로 PhoneClient 상태에 저장된다.
 */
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
    // 전체 발견 수와 화면에 보이는 수가 다르면 "상위 n개만 표시 중"이라고 알려 준다.
    Text(
        if (ui.totalFound > ui.devices.size) "발견된 기기 (${ui.totalFound}개 중 가까운 ${ui.devices.size}개 표시)"
        else "발견된 기기 (${ui.devices.size})",
        style = MaterialTheme.typography.titleSmall,
    )
    if (ui.devices.isEmpty()) Text("아직 발견된 기기가 없습니다.", style = MaterialTheme.typography.bodySmall)
    // 이미 연결되어 있으면 다른 기기의 "연결" 버튼은 비활성화한다.
    // 목록이 짧아서 LazyColumn 대신 forEach를 썼다 (바깥 Column이 이미 스크롤되므로 중첩 스크롤을 피함).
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

/** 스캔 목록의 기기 한 줄: 이름·신호 세기·주소 + 연결 버튼. "· NUS"가 붙으면 우리 보드일 가능성이 높다. */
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

/**
 * 수동 모드 카드. BLE 교환을 사람이 대신한다.
 * 입력값(sessionId, peer 등)은 이 카드 안에서만 쓰는 화면 상태라 remember로 여기서 직접 들고 있다.
 * (앱 전체가 알아야 하는 상태는 StateFlow로, 화면 하나에서만 쓰는 입력값은 remember로 — 이렇게 나눈다)
 * onStart의 타입 (String, String, String, String) -> Unit = 문자열 4개를 받는 함수.
 */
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

// ---------------- 탭 4: 스텔라 (내 주소 고정) ----------------

/**
 * 간호사 폰이 Arduino Stella 태그와 바로 측거하는 탭.
 * Jetpack UWB와 달리 내 주소를 직접 정한다(FixedRanger.kt). 기본값은 폰 테스트용 스텔라 스케치와 같다:
 *   스텔라 devAddr 33:33 = 여기의 상대 주소,  스텔라 peerAddr 44:44 = 여기의 내 주소.
 * 입력값은 FixedParams 하나로 묶어 remember로 들고 있고, copy()로 한 칸씩 바꾼다.
 */
@Composable
private fun StellaTab(ctrl: AppController) {
    val ui by ctrl.fixed.ui.collectAsState()
    var p by remember { mutableStateOf(FixedParams()) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("스텔라 직접 측거 (내 주소 고정)", style = MaterialTheme.typography.titleSmall)
            Text(
                "스텔라 스케치의 peerAddr = 내 주소, devAddr = 상대 주소. 폰은 채널 9만 됩니다(한국 규제). " +
                    "Android 16 이상, RANGING 권한 필요.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (!ctrl.fixed.supported) {
                Text("이 폰은 Android 16 미만이라 쓸 수 없습니다", color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = p.myAddress, onValueChange = { p = p.copy(myAddress = it) },
                    modifier = Modifier.weight(1f), label = { Text("내 주소") }, singleLine = true,
                )
                OutlinedTextField(
                    value = p.peerAddress, onValueChange = { p = p.copy(peerAddress = it) },
                    modifier = Modifier.weight(1f), label = { Text("상대 주소") }, singleLine = true,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = p.sessionId, onValueChange = { p = p.copy(sessionId = it) },
                    modifier = Modifier.weight(1.4f), label = { Text("세션 ID") }, singleLine = true,
                )
                OutlinedTextField(
                    value = p.channel, onValueChange = { p = p.copy(channel = it) },
                    modifier = Modifier.weight(0.8f), label = { Text("채널") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = p.preamble, onValueChange = { p = p.copy(preamble = it) },
                    modifier = Modifier.weight(1f), label = { Text("프리앰블") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            // 역할: 스텔라가 컨트롤리라 폰은 컨트롤러. 스텔라를 컨트롤러로 바꿔 시험할 때만 컨트롤리를 고른다.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("역할", Modifier.width(56.dp), style = MaterialTheme.typography.bodySmall)
                RadioButton(selected = p.initiator, onClick = { p = p.copy(initiator = true) })
                Text("컨트롤러")
                RadioButton(selected = !p.initiator, onClick = { p = p.copy(initiator = false) })
                Text("컨트롤리")
            }
            // 갱신 속도: RawRangingDevice.UPDATE_RATE_NORMAL(1) / FREQUENT(3) / INFREQUENT(2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("속도", Modifier.width(56.dp), style = MaterialTheme.typography.bodySmall)
                listOf(1 to "보통", 3 to "빠르게", 2 to "느리게").forEach { (v, label) ->
                    RadioButton(selected = p.updateRate == v, onClick = { p = p.copy(updateRate = v) })
                    Text(label)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { ctrl.fixed.start(p) }, enabled = ctrl.fixed.supported) { Text("측거 시작") }
                OutlinedButton(onClick = { ctrl.fixed.stop() }) { Text("중지") }
                TextButton(onClick = { p = FixedParams() }) { Text("기본값") }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    RangingPanel(ui)
}

// ---------------- 탭 5: 지도 ----------------

/**
 * 층 지도 탭. assets/map_2f.json을 읽어 FloorMapView로 그린다.
 *
 * [스텔라 위치 계산 — 1단계(폰 한 대)]
 *   폰 한 대로는 삼각측량이 안 된다. 대신 스텔라 탭의 측거 결과(거리 + 방위각)를 쓴다.
 *   폰 위치는 사람이 정한다(기본 221 가운데, 지도를 길게 누르면 옮김). 폰 뒷면이 지도 위쪽을 향한다고 가정하고,
 *   스텔라 = 폰 위치 + 거리 × (sin 방위각, -cos 방위각). 방위각 +는 폰 기준 오른쪽.
 *   앵커 3개로 폰 위치를 구하는 2단계가 되면 phonePos를 그 결과로 바꾸면 된다.
 * remember(context) = 지도 파일은 한 번만 읽는다(리컴포지션마다 다시 읽지 않는다).
 */
@Composable
private fun MapTab(ctrl: AppController) {
    val context = LocalContext.current
    val map = remember(context) { FloorMapLoader.load(context) }
    val ui by ctrl.fixed.ui.collectAsState()
    // 폰 위치(지도 단위). 기본값은 대강의실-1(221) 가운데
    var phonePos by remember { mutableStateOf(Offset(1670f, 190f)) }

    val stellaPos = ui.distance?.let { d ->
        val az = Math.toRadians((ui.azimuth ?: 0f).toDouble())
        val u = d / map.metersPerUnit                      // m → 지도 단위
        Offset(phonePos.x + (u * sin(az)).toFloat(), phonePos.y - (u * cos(az)).toFloat())
    }
    val markers = buildList {
        add(MapMarker(phonePos.x, phonePos.y, "내 폰", Color(0xFF1E88E5)))
        stellaPos?.let {
            add(MapMarker(it.x, it.y, "스텔라 %.2fm".format(ui.distance), Color(0xFFE53935), link = phonePos))
        }
    }

    Text(map.name, style = MaterialTheme.typography.titleSmall)
    Text(
        "핀치 확대·축소, 드래그 이동, 두 번 탭 전체 보기, 길게 누르면 내 폰 위치 이동. " +
            "스텔라 탭에서 측거를 시작하면 거리·방위각으로 위치를 찍는다(폰 뒷면 = 지도 위쪽 가정).",
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        "측거: ${ui.status}  거리 ${ui.distance?.let { "%.2f m".format(it) } ?: "-"}  " +
            "방위각 ${ui.azimuth?.let { "%.0f°".format(it) } ?: "-"}  (${ui.count}회)",
        style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(6.dp))
    FloorMapView(
        map = map,
        markers = markers,
        modifier = Modifier.fillMaxWidth().height(520.dp),
        onLongPress = { phonePos = it },
    )
}

// ---------------- 하단 로그 ----------------
/**
 * 화면 아래 로그 창. AppLog.lines를 구독해서 새 줄이 생기면 자동으로 맨 아래로 스크롤한다.
 * LazyColumn = 화면에 보이는 줄만 그리는 목록 (줄이 300개여도 가볍다). RecyclerView의 Compose 버전.
 */
@Composable
private fun LogPanel(modifier: Modifier) {
    val lines by AppLog.lines.collectAsState()
    val state = rememberLazyListState()   // 스크롤 위치를 들고 있는 상태
    // key가 lines.size → 줄 수가 바뀔 때마다 이 블록이 다시 실행되어 마지막 줄로 이동한다.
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
// @Preview가 붙은 함수는 폰에 설치하지 않아도 Android Studio 오른쪽 Design/Split 탭에서 바로 그려진다.
// 그래서 RangingPanel처럼 "상태를 인자로 받는" Composable로 나눠 두면 가짜 값을 넣어 모양을 빠르게 확인할 수 있다.
// (AppController를 직접 받는 BoardTab·PhoneTab은 실제 블루투스가 필요해서 미리보기를 만들지 않았다)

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
